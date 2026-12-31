package com.mozhi.reader.feature.review

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mozhi.reader.core.database.dao.PersonaDao
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.PersonaEntity
import com.mozhi.reader.core.datastore.ReaderSettingsRepository
import com.mozhi.reader.core.datastore.ReviewShareTemplate
import com.mozhi.reader.core.library.AnnotationRepository
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.library.NoteRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class ReadingReviewState(
    val entries: List<ReviewEntry> = emptyList(),
    val books: List<BookEntity> = emptyList(),
    val personas: List<PersonaEntity> = emptyList(),
    val loading: Boolean = true,
    val hiddenCount: Int = 0,
    val error: String? = null
)

/** 一次批量删除的完整快照：划线连同讨论串、笔记，用于撤销。 */
internal data class ReviewDeletion(
    val annotations: List<Pair<com.mozhi.reader.core.database.entity.AnnotationEntity, List<com.mozhi.reader.core.database.entity.AnnotationReplyEntity>>>,
    val notes: List<com.mozhi.reader.core.database.entity.NoteEntity>
) {
    val count: Int get() = annotations.size + notes.size
}

private const val UNDO_WINDOW_MS = 6_000L
private const val CONTENT_CHANGED = "内容已变化，请重新选择"

@HiltViewModel
internal class ReadingReviewViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val annotations: AnnotationRepository,
    private val notes: NoteRepository,
    private val personas: PersonaDao,
    private val settings: ReaderSettingsRepository,
    private val exporter: ReviewExporter
) : ViewModel() {
    val readerSettings = settings.cachedSettings
    val reviewPreferences = settings.settings.map { it.reviewPreferences }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val mutableState = MutableStateFlow(ReadingReviewState())
    val state = mutableState.asStateFlow()
    private val messages = Channel<String>(Channel.BUFFERED)
    val events = messages.receiveAsFlow()
    private val shareIntents = Channel<Intent>(Channel.BUFFERED)
    val shares = shareIntents.receiveAsFlow()
    private val writeMutex = Mutex()
    private val mutableUndo = MutableStateFlow<ReviewDeletion?>(null)
    /** 最近一次批量删除，可在几秒内撤销；新的删除会覆盖上一份快照。 */
    val undo = mutableUndo.asStateFlow()
    private var undoExpiry: Job? = null

    fun setReviewFont(choice: String) = write { settings.setReviewFont(choice) }
    fun setReviewPreferences(value: com.mozhi.reader.core.datastore.ReadingReviewPreferences) =
        write { settings.setReviewPreferences(value) }

    suspend fun saveTemplate(template: ReviewShareTemplate) = writeMutex.withLock { settings.saveReviewShareTemplate(template) }
    suspend fun deleteTemplate(id: String) = writeMutex.withLock { settings.deleteReviewShareTemplate(id) }

    init {
        viewModelScope.launch {
            combine(library.observeBooksIncludingRemoved(), annotations.observeAll(), notes.observeAll(),
                personas.observePersonas(), settings.companionSpoilerProtectionEnabled) { books, highlights, writings, authors, protected ->
                val entries = reviewEntries(books, highlights, writings, authors, protected)
                ReadingReviewState(entries, books, authors, loading = false,
                    hiddenCount = highlights.size + writings.size - entries.size)
            }.flowOn(Dispatchers.Default).catch { error ->
                mutableState.update { it.copy(loading = false, error = error.message ?: "暂时无法读取笔记") }
            }.collect { mutableState.value = it }
        }
    }

    fun edit(entry: ReviewEntry, title: String, body: String) = write {
        if (entry.annotation != null) annotations.updateNote(entry.annotation.id, body)
        else notes.updateContent(requireNotNull(entry.note).id, title, body)
        messages.send("已保存")
    }

    fun style(entry: ReviewEntry, style: com.mozhi.reader.core.database.entity.AnnotationStyle, color: String) = write {
        entry.annotation?.let { annotations.updateStyle(it.id, style, color) }
    }

    fun delete(entry: ReviewEntry) = write {
        if (entry.annotation != null) annotations.delete(entry.annotation.id)
        else notes.delete(requireNotNull(entry.note).id)
        messages.send("已删除这条${entry.kindLabel}")
    }

    /** 多选删除：先取完整快照（含段评讨论），逐条删除后允许撤销。 */
    fun deleteAll(entries: List<ReviewEntry>) = write {
        val visible = state.value.entries.associateBy { it.key }
        val targets = entries.mapNotNull { visible[it.key] }
        require(targets.isNotEmpty()) { CONTENT_CHANGED }
        val snapshot = ReviewDeletion(
            annotations = targets.mapNotNull { it.annotation }.map { it to annotations.getReplies(it.id) },
            notes = targets.mapNotNull { it.note }
        )
        snapshot.annotations.forEach { (annotation, _) -> annotations.delete(annotation.id) }
        snapshot.notes.forEach { notes.delete(it.id) }
        mutableUndo.value = snapshot
        undoExpiry?.cancel()
        undoExpiry = viewModelScope.launch {
            kotlinx.coroutines.delay(UNDO_WINDOW_MS)
            mutableUndo.compareAndSet(snapshot, null)
        }
    }

    fun undoDelete() = write {
        val snapshot = mutableUndo.value ?: return@write
        mutableUndo.value = null
        undoExpiry?.cancel()
        snapshot.annotations.forEach { (annotation, replies) -> annotations.restore(annotation, replies) }
        snapshot.notes.forEach { notes.restore(it) }
    }

    fun dismissUndo() { mutableUndo.value = null; undoExpiry?.cancel() }

    /** 多选改样式：只作用于划线，笔记没有样式。 */
    fun styleAll(entries: List<ReviewEntry>, style: com.mozhi.reader.core.database.entity.AnnotationStyle, color: String) = write {
        entries.mapNotNull { it.annotation }.forEach { annotations.updateStyle(it.id, style, color) }
    }

    private fun write(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { writeMutex.withLock { block() } } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { messages.send(error.message ?: "保存失败，请重试") }
        }
    }

    fun share(entries: List<ReviewEntry>, image: Boolean = false, style: ReviewCardStyle = ReviewCardStyle.PAPER,
        options: ReviewExportOptions = ReviewExportOptions()) {
        viewModelScope.launch {
            try {
                val visible = state.value.entries.map { it.key }.toSet()
                require(entries.isNotEmpty() && entries.all { it.key in visible }) { CONTENT_CHANGED }
                shareIntents.send(if (image) exporter.image(entries.single(), style, options) else exporter.markdown(entries))
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { messages.send(error.message ?: "导出失败，请重试") }
        }
    }

    fun observeReplies(annotationId: Long): Flow<List<com.mozhi.reader.core.database.entity.AnnotationReplyEntity>> =
        annotations.observeReplies(listOf(annotationId))

    fun addReply(annotationId: Long, content: String) = write {
        annotations.addReply(annotationId, null, content)
        messages.send("已保存")
    }
}
