package com.mozhi.reader.ai.agent

import com.mozhi.reader.ai.client.ToolSpec
import com.mozhi.reader.ai.search.WebSearchService
import com.mozhi.reader.core.library.LibraryRepository
import com.mozhi.reader.core.retrieval.ReadingScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Kept for callers that pass a memory scope to [ReaderToolset.forBook]. */
data class MemoryScope(
    val longTermEnabled: Boolean = true,
    val crossBookChatSearch: Boolean = true,
    val maskId: Long = 0L
)

/**
 * Read-only tools for non-companion agents (audiobook role extraction, character research).
 * No persona state, annotation writes, or companion memory retrieval.
 */
@Singleton
class ReaderToolset @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val webSearchService: WebSearchService
) {
    fun forBook(
        bookId: Long,
        personaId: Long? = null,
        conversationId: Long? = null,
        enabledTools: Collection<String>? = null,
        readingScope: ReadingScope = ReadingScope.WholeBook,
        memoryScope: MemoryScope = MemoryScope(),
        buildMissingIndex: Boolean = true
    ): List<AgentTool> {
        val tools = listOf(
            SimpleSearchBookTool(libraryRepository, bookId, readingScope),
            WebSearchTool(webSearchService),
            WebScrapeTool(webSearchService)
        )
        return enabledTools?.let { allowed -> tools.filter { it.spec.name in allowed } } ?: tools
    }
}

private class SimpleSearchBookTool(
    private val libraryRepository: LibraryRepository,
    private val bookId: Long,
    private val readingScope: ReadingScope
) : AgentTool {
    override val displayName: String = "检索书中原文"

    override val spec: ToolSpec = ToolSpec(
        name = "search_book",
        description = "在允许的阅读范围内按字面检索人物、场景或情节，返回若干上下文片段。",
        parameters = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("query") {
                    put("type", "string")
                    put("description", "要检索的词或短语")
                }
                putJsonObject("top_k") {
                    put("type", "integer")
                    put("description", "返回片段数，1-8，默认 5")
                }
            }
            putJsonArray("required") { add(JsonPrimitive("query")) }
        }
    )

    override suspend fun execute(arguments: JsonObject): ToolResult = withContext(Dispatchers.Default) {
        val query = arguments["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (query.isEmpty()) return@withContext ToolResult.Failure("INVALID_ARGUMENT", "缺少检索词 query")
        val topK = (arguments["top_k"]?.jsonPrimitive?.intOrNull ?: 5).coerceIn(1, 8)
        val book = libraryRepository.getBook(bookId)
            ?: return@withContext ToolResult.Failure("SOURCE_MISSING", "未找到当前书籍")
        val chapters = libraryRepository.getChapters(bookId).sortedBy { it.chapterIndex }
        val hits = StringBuilder()
        var count = 0
        var scanned = 0
        for (chapter in chapters) {
            currentCoroutineContext().ensureActive()
            if (!readingScope.allowsChapter(chapter.chapterIndex)) continue
            if (++scanned > 120) break
            val text = readingScope.readableText(chapter.chapterIndex, libraryRepository.readChapterTextStrict(bookId, chapter))
            var from = 0
            while (count < topK) {
                val at = text.indexOf(query, from, ignoreCase = true)
                if (at < 0) break
                val start = (at - 60).coerceAtLeast(0)
                val end = (at + query.length + 100).coerceAtMost(text.length)
                hits.append("\n[第 ").append(chapter.chapterIndex + 1).append(" 章] ")
                    .append(chapter.title).append("\n")
                    .append(text.substring(start, end).replace('\n', ' ')).append('\n')
                count++
                from = at + query.length
            }
            if (count >= topK) break
        }
        if (count == 0) ToolResult.Success("在允许阅读的范围内没有找到「$query」。")
        else ToolResult.Success("检索「$query」命中 $count 处：\n$hits")
    }
}

internal class WebScrapeTool(
    private val service: WebSearchService
) : AgentTool {
    override val displayName: String = "抓取网页正文"

    override val spec: ToolSpec = ToolSpec(
        name = "web_scrape",
        description = "抓取一个已知网址的网页正文。当搜索结果摘要不足以回答，或用户直接给出网址时使用。",
        parameters = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("url") {
                    put("type", "string")
                    put("description", "要抓取的完整 http/https 网址")
                }
            }
            putJsonArray("required") { add(JsonPrimitive("url")) }
        }
    )

    override suspend fun execute(arguments: JsonObject): ToolResult {
        val url = arguments["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (url.isEmpty()) return ToolResult.Failure("INVALID_ARGUMENT", "缺少网址 url")
        val result = try {
            service.scrape(url)
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return ToolResult.Failure("WEB_SCRAPE_FAILED", error.message ?: "网页抓取失败", error)
        }
        return ToolResult.Success(buildString {
            append("网页正文（回答中用到时，在该句末写〔来源 完整网址〕标注）：\n")
            append("标题：").append(result.title).append('\n')
            append("来源：").append(result.url).append("\n\n")
            append(result.content)
        })
    }
}

internal class WebSearchTool(
    private val service: WebSearchService
) : AgentTool {
    override val displayName: String = "搜索互联网"

    override val spec: ToolSpec = ToolSpec(
        name = "web_search",
        description = "搜索互联网以获取书外知识、近期事实和可引用来源。",
        parameters = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("query") {
                    put("type", "string")
                    put("description", "简洁、独立且适合搜索引擎的查询词")
                }
                putJsonObject("limit") {
                    put("type", "integer")
                    put("description", "返回结果数量，1-8，默认 5")
                }
            }
            putJsonArray("required") { add(JsonPrimitive("query")) }
        }
    )

    override suspend fun execute(arguments: JsonObject): ToolResult {
        val query = arguments["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (query.isEmpty()) return ToolResult.Failure("INVALID_ARGUMENT", "缺少搜索词 query")
        val limit = (arguments["limit"]?.jsonPrimitive?.intOrNull ?: 5).coerceIn(1, 8)
        val results = try {
            service.search(query, limit)
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return ToolResult.Failure("WEB_SEARCH_FAILED", error.message ?: "网络搜索失败", error)
        }
        if (results.isEmpty()) return ToolResult.Success("没有找到与「$query」相关的网页结果。")
        return ToolResult.Success(buildString {
            append("互联网搜索结果（回答中用到某条结果时，在该句末写〔来源 完整网址〕标注，不要另列网址）：\n")
            results.forEachIndexed { index, result ->
                append("\n[").append(index + 1).append("] ").append(result.title)
                append("\n").append(result.url)
                if (result.snippet.isNotBlank()) append("\n").append(result.snippet)
                append('\n')
            }
        })
    }
}
