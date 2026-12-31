package com.mozhi.reader.feature.bookshelf

import android.app.Application
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.mozhi.reader.core.database.entity.BookEntity
import com.mozhi.reader.core.database.entity.BookSourceType
import com.mozhi.reader.ui.theme.MoReadTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookshelfCoverActionsTest {
    @get:Rule val compose = createComposeRule()

    private val book = BookEntity(
        id = 1, title = "A sample book", author = "Author", coverPath = null,
        epubPath = "", sourceType = BookSourceType.TXT, importedAt = 0, totalChapters = 10
    )

    private var readerOpens = 0
    private var detailOpens = 0
    private var quickActions = 0

    private fun render(grid: Boolean) {
        readerOpens = 0
        detailOpens = 0
        quickActions = 0
        compose.setContent {
            MoReadTheme {
                val drag = remember { ShelfCollectionDragState() }
                val state = BookshelfUiState(books = listOf(book), allBooks = listOf(book), totalBooks = 1)
                val entry = ShelfEntry.Book(book)
                val onOpen: () -> Unit = { readerOpens++ }
                val onDetail: () -> Unit = { detailOpens++ }
                val onLongPress: (BookEntity, androidx.compose.ui.geometry.Rect) -> Unit = { _, _ -> quickActions++ }
                val common = BookshelfLayoutsArgs(
                    state = state,
                    onOpen = onOpen,
                    onDetail = onDetail,
                    onLongPress = onLongPress,
                    drag = drag
                )
                if (grid) {
                    BookGrid(
                        entries = listOf(entry),
                        bookCount = 1,
                        state = common.state,
                        searchQuery = "",
                        onSearchChange = {},
                        onOpenBook = { common.onOpen() },
                        onBookEntryClick = { common.onOpen() },
                        onBookDetailClick = { common.onDetail() },
                        onCollectionEntryClick = {},
                        onLongPress = common.onLongPress,
                        collectionDragState = common.drag,
                        onShelfDrop = { _, _ -> },
                        onSetLayout = {},
                        onSetGridColumns = {},
                        onSetReadStateFilter = {},
                        onSelectGroup = { _, _ -> },
                        onToggleTagFilter = {},
                        onSetTagMatchMode = {},
                        onSetReadingOrderAffectsShelf = {},
                        onClearFilter = {},
                        onStartSelection = {},
                        onOpenShelfGroups = {},
                        onOpenShelfTags = {},
                        onImport = {}
                    )
                } else {
                    BookList(
                        entries = listOf(entry),
                        bookCount = 1,
                        state = common.state,
                        searchQuery = "",
                        onSearchChange = {},
                        onOpenBook = { common.onOpen() },
                        onBookEntryClick = { common.onOpen() },
                        onBookDetailClick = { common.onDetail() },
                        onCollectionEntryClick = {},
                        onLongPress = common.onLongPress,
                        collectionDragState = common.drag,
                        onShelfDrop = { _, _ -> },
                        onSetLayout = {},
                        onSetGridColumns = {},
                        onSetReadStateFilter = {},
                        onSelectGroup = { _, _ -> },
                        onToggleTagFilter = {},
                        onSetTagMatchMode = {},
                        onSetReadingOrderAffectsShelf = {},
                        onClearFilter = {},
                        onStartSelection = {},
                        onOpenShelfGroups = {},
                        onOpenShelfTags = {},
                        onImport = {}
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private class BookshelfLayoutsArgs(
        val state: BookshelfUiState,
        val onOpen: () -> Unit,
        val onDetail: () -> Unit,
        val onLongPress: (BookEntity, androidx.compose.ui.geometry.Rect) -> Unit,
        val drag: ShelfCollectionDragState
    )

    private fun longPress(tag: String) {
        compose.onNodeWithTag(tag).performTouchInput {
            down(center)
            Thread.sleep(650)
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun gridCoverTapReadsAndLongPressShowsDetail() {
        render(grid = true)
        compose.onNodeWithTag("book-cover").performClick()
        compose.waitForIdle()
        assertEquals(1, readerOpens)
        assertEquals(0, detailOpens)
        longPress("book-cover")
        assertEquals(1, readerOpens)
        assertEquals(1, detailOpens)
        assertEquals(0, quickActions)
    }

    @Test
    fun gridTitleTapShowsDetailAndLongPressKeepsQuickActions() {
        render(grid = true)
        compose.onNodeWithTag("book-title").performClick()
        compose.waitForIdle()
        assertEquals(0, readerOpens)
        assertEquals(1, detailOpens)
        longPress("book-title")
        assertEquals(1, detailOpens)
        assertEquals(1, quickActions)
    }

    @Test
    fun listCoverTapReadsAndLongPressShowsDetail() {
        render(grid = false)
        compose.onNodeWithTag("book-cover").performClick()
        compose.waitForIdle()
        assertEquals(1, readerOpens)
        assertEquals(0, detailOpens)
        longPress("book-cover")
        assertEquals(1, readerOpens)
        assertEquals(1, detailOpens)
        assertEquals(0, quickActions)
    }
}
