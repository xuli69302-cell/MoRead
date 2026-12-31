package com.mozhi.reader.core.datastore

import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.put

/** 排版文件无法识别或解析失败时抛出的可读异常（message 直接展示给用户）。 */
class ReaderTypographyTransferException(message: String) : Exception(message)

/**
 * 一份可导入的排版预设。字段全部可空：导入 JSON 里没写的字段保持 null，应用时不动当前值，
 * 因此既能整套导入，也能安全导入只改字号行距的局部配置。
 */
data class ReaderTypographyPreset(
    val name: String? = null,
    val fontScale: Float? = null,
    val font: ReaderFont? = null,
    val fontNameHint: String? = null,
    val fontWeight: Int? = null,
    val lineHeight: Float? = null,
    val letterSpacingEm: Float? = null,
    val paragraphSpacingEm: Float? = null,
    val firstLineIndentEm: Float? = null,
    val pageMarginLeft: Float? = null,
    val pageMarginRight: Float? = null,
    val pageMarginTop: Float? = null,
    val pageMarginBottom: Float? = null,
    val titleScale: Float? = null,
    val titleTopSpacing: Float? = null,
    val titleBottomSpacing: Float? = null,
    val titleAlignment: ReaderTitleAlignment? = null,
    val titleBold: Boolean? = null,
    val headerMarginTop: Float? = null,
    val footerMarginBottom: Float? = null,
    val textJustification: Boolean? = null,
    val showHeader: Boolean? = null,
    val showFooter: Boolean? = null,
    val publisherStyleMode: PublisherStyleMode? = null,
    val pageMode: PageMode? = null,
    val pageTurnAnimation: PageTurnAnimation? = null
)

data class ReaderTypographyCandidate(
    val name: String,
    val sourceLabel: String,
    val preset: ReaderTypographyPreset,
    val notes: List<String> = emptyList()
)

/**
 * 排版导入导出与跨阅读器字段映射。
 *
 * - MoRead 原生格式：顶层带 `format="moread-typography"` 与完整 `moread` 对象，保证 MoRead 再导入无损。
 * - 顶层同时写一份 Legado 兼容字段（textSize/lineSpacingExtra/paddingLeft/pageAnim 等），
 *   因此 MoRead 导出的 .json 也能直接导入「阅读 Legado」及 legado-with-MD3 等衍生版。
 * - 导入侧支持 Legado 的纯 JSON 单对象、`configList`/JSON 数组、`readConfig.json` 的 ZIP 包，
 *   以及字段命名接近的其他开源阅读器 JSON（未提及的字段一律保留）。
 */
object ReaderTypographyTransfer {
    const val FORMAT_ID = "moread-typography"
    const val DEFAULT_TEXT_SIZE_SP = 17f

    /** Legado 字体原始行高（ascent~descent）相对字号的经验倍数，用来把 Legado 行距/段距换算成倍数。 */
    const val LEGADO_FONT_LINE_FACTOR = 1.25f

    private const val MAX_ZIP_ENTRY_BYTES = 8 * 1024 * 1024
    private const val MAX_CANDIDATES = 50

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val knownKeys = setOf(
        "moread", "textSize", "lineSpacingExtra", "paragraphSpacing", "letterSpacing", "letterSpacingEm",
        "paragraphIndent", "firstLineIndentEm", "paddingLeft", "paddingRight", "paddingTop", "paddingBottom",
        "pageMarginLeft", "pageMarginRight", "pageMarginTop", "pageMarginBottom", "textBold", "fontWeight",
        "fontScale", "lineHeight", "titleSize", "titleScale", "titleTopSpacing", "titleBottomSpacing",
        "titleMode", "titleAlignment", "pageAnim", "pageTurnAnimation", "pageMode", "textFont", "customFontName"
    )
    private val strongKeys = setOf(
        "lineSpacingExtra", "fontScale", "paragraphSpacing", "firstLineIndentEm", "paragraphIndent",
        "pageMarginLeft", "textBold", "fontWeight", "moread"
    )

    // ---------- 导出 ----------

    fun encode(settings: ReaderSettings, name: String = "MoRead 排版"): String {
        val textSizeSp = DEFAULT_TEXT_SIZE_SP * settings.fontScale
        val lineSpacingExtra = (settings.lineHeight / LEGADO_FONT_LINE_FACTOR * 10f).roundToInt()
        val legadoPitchSp = textSizeSp * (lineSpacingExtra / 10f).coerceAtLeast(0.1f) * LEGADO_FONT_LINE_FACTOR
        val paragraphSpacing = (settings.paragraphSpacingEm / LEGADO_FONT_LINE_FACTOR * 10f).roundToInt()
        val indentFull = settings.firstLineIndentEm.toInt().coerceIn(0, 8)
        val indentHalf = settings.firstLineIndentEm.rem(1f) >= 0.4f
        val indentString = "　".repeat(indentFull) + if (indentHalf) " " else ""
        val textBold = when {
            settings.fontWeight >= 600 -> 1
            settings.fontWeight <= 350 -> 2
            else -> 0
        }
        val textFont = when (settings.font) {
            ReaderFont.CUSTOM -> settings.customFontName.orEmpty()
            ReaderFont.SERIF -> "serif"
            ReaderFont.SANS_SERIF -> "sans-serif"
            ReaderFont.MONOSPACE -> "monospace"
            else -> ""
        }
        val pageAnim = when {
            settings.pageMode == PageMode.SCROLL -> 3
            else -> when (settings.pageTurnAnimation) {
                PageTurnAnimation.COVER -> 0
                PageTurnAnimation.SLIDE -> 1
                PageTurnAnimation.SIMULATION, PageTurnAnimation.MODERN_SIMULATION -> 2
                PageTurnAnimation.NONE -> 4
            }
        }
        val titleMode = when (settings.titleStyle.alignment) {
            ReaderTitleAlignment.START -> 0
            ReaderTitleAlignment.CENTER -> 1
            ReaderTitleAlignment.END -> 3
        }

        val moread = buildJsonObject {
            put("fontScale", settings.fontScale)
            put("font", settings.font.name)
            settings.customFontName?.let { put("customFontName", it) }
            put("fontWeight", settings.fontWeight)
            put("lineHeight", settings.lineHeight)
            put("letterSpacingEm", settings.letterSpacingEm)
            put("paragraphSpacingEm", settings.paragraphSpacingEm)
            put("firstLineIndentEm", settings.firstLineIndentEm)
            put("pageMarginLeft", settings.pageMarginLeft)
            put("pageMarginRight", settings.pageMarginRight)
            put("pageMarginTop", settings.pageMarginTop)
            put("pageMarginBottom", settings.pageMarginBottom)
            put("titleScale", settings.titleScale)
            put("titleTopSpacing", settings.titleTopSpacing)
            put("titleBottomSpacing", settings.titleBottomSpacing)
            put("titleAlignment", settings.titleStyle.alignment.name)
            put("titleBold", settings.titleStyle.bold)
            put("headerMarginTop", settings.headerMarginTop)
            put("footerMarginBottom", settings.footerMarginBottom)
            put("textJustification", settings.textJustification)
            put("showHeader", settings.showHeader)
            put("showFooter", settings.showFooter)
            put("publisherStyleMode", settings.publisherStyleMode.name)
            put("pageMode", settings.pageMode.name)
            put("pageTurnAnimation", settings.pageTurnAnimation.name)
        }

        return json.encodeToString(
            JsonObject.serializer(),
            buildJsonObject {
                put("format", FORMAT_ID)
                put("version", 1)
                put("app", "MoRead")
                put("name", name)
                // Legado ReadBookConfig.Config 兼容字段（Gson 忽略多余键，可直接导入阅读）
                put("textSize", textSizeSp.roundToInt())
                put("lineSpacingExtra", lineSpacingExtra)
                put("paragraphSpacing", paragraphSpacing)
                put("letterSpacing", settings.letterSpacingEm)
                put("paragraphIndent", indentString)
                put("paddingLeft", ReaderMarginLimits.horizontal(settings.pageMarginLeft).let { (14f + 10f * it).roundToInt() })
                put("paddingRight", ReaderMarginLimits.horizontal(settings.pageMarginRight).let { (14f + 10f * it).roundToInt() })
                put("paddingTop", (18f * ReaderMarginLimits.vertical(settings.pageMarginTop)).roundToInt())
                put("paddingBottom", (18f * ReaderMarginLimits.vertical(settings.pageMarginBottom)).roundToInt())
                put("textBold", textBold)
                put("titleSize", ((settings.titleScale - 1f) * textSizeSp).roundToInt())
                put("titleTopSpacing", (settings.titleTopSpacing * legadoPitchSp).roundToInt())
                put("titleBottomSpacing", (settings.titleBottomSpacing * legadoPitchSp).roundToInt())
                put("titleMode", titleMode)
                put("pageAnim", pageAnim)
                put("textFont", textFont)
                put("moread", moread)
            }
        )
    }

    // ---------- 解析 ----------

    fun decode(bytes: ByteArray, fileName: String? = null): List<ReaderTypographyCandidate> {
        if (bytes.isEmpty()) throw ReaderTypographyTransferException("所选文件为空")
        return if (isZip(bytes)) {
            decodeZip(bytes)
        } else {
            val text = decodeUtf8(bytes).removePrefix("\uFEFF").trim()
            if (text.isEmpty()) throw ReaderTypographyTransferException("所选文件内容为空")
            val element = try {
                json.parseToJsonElement(text)
            } catch (_: SerializationException) {
                throw ReaderTypographyTransferException("文件不是有效的 JSON，也不是 readConfig.zip 压缩包")
            } catch (_: IllegalArgumentException) {
                throw ReaderTypographyTransferException("文件不是有效的 JSON，也不是 readConfig.zip 压缩包")
            }
            decodeJsonElement(element)
        }
    }

    private fun decodeZip(bytes: ByteArray): List<ReaderTypographyCandidate> {
        val jsonEntries = mutableListOf<Pair<String, String>>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                var totalBytes = 0L
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.lowercase(Locale.ROOT).endsWith(".json")) {
                        val content = readBounded(zip)
                        if (content != null) {
                            totalBytes += content.size
                            if (totalBytes <= MAX_ZIP_ENTRY_BYTES * 2L) {
                                decodeUtf8(content).let { text ->
                                    jsonEntries.add(entry.name to text.removePrefix("\uFEFF"))
                                }
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } catch (_: Exception) {
            throw ReaderTypographyTransferException("压缩包已损坏或不是有效的 ZIP 文件")
        }
        if (jsonEntries.isEmpty()) {
            throw ReaderTypographyTransferException("压缩包里没有找到 .json 排版配置文件")
        }
        // 优先 readConfig.json，其次其它 json 文件。
        val sorted = jsonEntries.sortedBy {
            val base = it.first.substringAfterLast('/').lowercase(Locale.ROOT)
            if (base == "readconfig.json") 0 else 1
        }
        val results = mutableListOf<ReaderTypographyCandidate>()
        for ((entryName, text) in sorted) {
            val element = runCatching { json.parseToJsonElement(text.trim()) }.getOrNull() ?: continue
            runCatching { decodeJsonElement(element) }.getOrNull()?.let { results.addAll(it) }
            if (results.size >= MAX_CANDIDATES) break
        }
        if (results.isEmpty()) {
            throw ReaderTypographyTransferException("压缩包内的 JSON 不是可识别的排版配置")
        }
        return results.take(MAX_CANDIDATES)
    }

    private fun decodeJsonElement(element: JsonElement): List<ReaderTypographyCandidate> {
        val objects: List<JsonObject> = when (element) {
            is JsonObject -> extractObjects(element)
            is JsonArray -> element.mapNotNull { it as? JsonObject }
            else -> throw ReaderTypographyTransferException("文件内容不是排版配置对象或数组")
        }
        val valid = objects.filter(::isTypographyObject).take(MAX_CANDIDATES)
        if (valid.isEmpty()) {
            throw ReaderTypographyTransferException("未在文件中识别到排版参数（字号、行距、边距等），请选择排版配置文件")
        }
        val isMoReadFile = element is JsonObject && (
            element["format"]?.jsonStringOrNull() == FORMAT_ID || element["moread"] is JsonObject
        )
        return valid.mapIndexed { index, obj ->
            val preset = toPreset(obj)
            val name = preset.name?.takeIf { it.isNotBlank() } ?: "排版配置 ${index + 1}"
            ReaderTypographyCandidate(
                name = name,
                sourceLabel = if (isMoReadFile || obj.containsKey("moread") || obj["format"]?.jsonStringOrNull() == FORMAT_ID) {
                    "MoRead 排版"
                } else {
                    "阅读 Legado / 兼容配置"
                },
                preset = preset.copy(name = name)
            )
        }
    }

    private fun extractObjects(obj: JsonObject): List<JsonObject> {
        if (isTypographyObject(obj)) return listOf(obj)
        for (key in listOf("configList", "configs")) {
            (obj[key] as? JsonArray)?.let { arr -> return arr.mapNotNull { it as? JsonObject } }
        }
        for (key in listOf("data", "config")) {
            (obj[key] as? JsonObject)?.let { inner -> if (isTypographyObject(inner)) return listOf(inner) }
            (obj[key] as? JsonArray)?.let { arr -> return arr.mapNotNull { it as? JsonObject } }
        }
        return listOf(obj)
    }

    private fun isTypographyObject(obj: JsonObject): Boolean {
        if (obj["format"]?.jsonStringOrNull() == FORMAT_ID) return true
        if (obj["moread"] is JsonObject) return true
        val matched = obj.keys.count { it in knownKeys }
        if (matched >= 2) return true
        return obj.keys.any { it in strongKeys }
    }

    private fun toPreset(obj: JsonObject): ReaderTypographyPreset {
        val base = parseGenericAndLegado(obj)
        val moreadObj = obj["moread"] as? JsonObject
        val isFlatMoRead = obj["format"]?.jsonStringOrNull() == FORMAT_ID || obj.containsKey("fontScale")
        val native = when {
            moreadObj != null -> parseMoReadNative(moreadObj)
            isFlatMoRead -> parseMoReadNative(obj)
            else -> null
        }
        if (native == null) return base
        return mergePreset(base, native)
    }

    private fun mergePreset(base: ReaderTypographyPreset, overlay: ReaderTypographyPreset): ReaderTypographyPreset =
        base.copy(
            name = overlay.name ?: base.name,
            fontScale = overlay.fontScale ?: base.fontScale,
            font = overlay.font ?: base.font,
            fontNameHint = overlay.fontNameHint ?: base.fontNameHint,
            fontWeight = overlay.fontWeight ?: base.fontWeight,
            lineHeight = overlay.lineHeight ?: base.lineHeight,
            letterSpacingEm = overlay.letterSpacingEm ?: base.letterSpacingEm,
            paragraphSpacingEm = overlay.paragraphSpacingEm ?: base.paragraphSpacingEm,
            firstLineIndentEm = overlay.firstLineIndentEm ?: base.firstLineIndentEm,
            pageMarginLeft = overlay.pageMarginLeft ?: base.pageMarginLeft,
            pageMarginRight = overlay.pageMarginRight ?: base.pageMarginRight,
            pageMarginTop = overlay.pageMarginTop ?: base.pageMarginTop,
            pageMarginBottom = overlay.pageMarginBottom ?: base.pageMarginBottom,
            titleScale = overlay.titleScale ?: base.titleScale,
            titleTopSpacing = overlay.titleTopSpacing ?: base.titleTopSpacing,
            titleBottomSpacing = overlay.titleBottomSpacing ?: base.titleBottomSpacing,
            titleAlignment = overlay.titleAlignment ?: base.titleAlignment,
            titleBold = overlay.titleBold ?: base.titleBold,
            headerMarginTop = overlay.headerMarginTop ?: base.headerMarginTop,
            footerMarginBottom = overlay.footerMarginBottom ?: base.footerMarginBottom,
            textJustification = overlay.textJustification ?: base.textJustification,
            showHeader = overlay.showHeader ?: base.showHeader,
            showFooter = overlay.showFooter ?: base.showFooter,
            publisherStyleMode = overlay.publisherStyleMode ?: base.publisherStyleMode,
            pageMode = overlay.pageMode ?: base.pageMode,
            pageTurnAnimation = overlay.pageTurnAnimation ?: base.pageTurnAnimation
        )

    private fun parseMoReadNative(obj: JsonObject): ReaderTypographyPreset {
        val fontName = obj.str("font") ?: obj.str("fontFamily")
        val fontEnum = parseReaderFont(fontName)
        return ReaderTypographyPreset(
            name = obj.str("name"),
            fontScale = obj.float("fontScale")?.let(::normalizeFontScale)?.coerceIn(0.75f, 2f),
            font = fontEnum,
            fontNameHint = obj.str("customFontName")?.takeIf { it.isNotBlank() },
            fontWeight = obj.int("fontWeight")?.takeIf { it in 100..900 }?.coerceIn(300, 700),
            lineHeight = obj.float("lineHeight")?.coerceIn(1f, 2.2f),
            letterSpacingEm = obj.float("letterSpacingEm")?.coerceIn(-0.05f, 0.2f),
            paragraphSpacingEm = obj.float("paragraphSpacingEm")?.coerceIn(0f, 1.5f),
            firstLineIndentEm = obj.float("firstLineIndentEm")?.coerceIn(0f, 4f),
            pageMarginLeft = obj.float("pageMarginLeft")?.let(ReaderMarginLimits::horizontal),
            pageMarginRight = obj.float("pageMarginRight")?.let(ReaderMarginLimits::horizontal),
            pageMarginTop = obj.float("pageMarginTop")?.let(ReaderMarginLimits::vertical),
            pageMarginBottom = obj.float("pageMarginBottom")?.let(ReaderMarginLimits::vertical),
            titleScale = obj.float("titleScale")?.coerceIn(1f, 2f),
            titleTopSpacing = obj.float("titleTopSpacing")?.coerceIn(0f, 3f),
            titleBottomSpacing = obj.float("titleBottomSpacing")?.coerceIn(0f, 3f),
            titleAlignment = parseTitleAlignment(obj.str("titleAlignment")),
            titleBold = obj.bool("titleBold"),
            headerMarginTop = obj.float("headerMarginTop")?.coerceIn(0f, 2f),
            footerMarginBottom = obj.float("footerMarginBottom")?.coerceIn(0f, 2f),
            textJustification = obj.bool("textJustification"),
            showHeader = obj.bool("showHeader"),
            showFooter = obj.bool("showFooter"),
            publisherStyleMode = obj.str("publisherStyleMode")?.let { parsePublisherStyleMode(it) },
            pageMode = obj.str("pageMode")?.let(::parsePageMode),
            pageTurnAnimation = obj.str("pageTurnAnimation")?.let(::parsePageTurnAnimation)
        )
    }

    private fun parseGenericAndLegado(obj: JsonObject): ReaderTypographyPreset {
        val rawFontScale = obj.float("fontScale")?.let(::normalizeFontScale)
        val textSizeSp = obj.float("textSize")?.takeIf { it > 0f }
        val fontScale = (rawFontScale ?: textSizeSp?.let { it / DEFAULT_TEXT_SIZE_SP })?.coerceIn(0.75f, 2f)

        val rawLineHeight = obj.float("lineHeight")?.let {
            if (it in 40f..400f) it / 100f else it
        }
        val lineSpacingExtra = obj.float("lineSpacingExtra")?.takeIf { it in -5f..40f }
        val lineHeight = when {
            rawLineHeight != null -> rawLineHeight.coerceIn(1f, 2.2f)
            lineSpacingExtra != null -> (lineSpacingExtra / 10f * LEGADO_FONT_LINE_FACTOR).coerceIn(1f, 2.2f)
            else -> null
        }

        val paragraphSpacingEm = obj.float("paragraphSpacingEm")?.coerceIn(0f, 1.5f)
            ?: obj.float("paragraphSpacing")?.let { (LEGADO_FONT_LINE_FACTOR * (it / 10f)).coerceIn(0f, 1.5f) }

        val letterSpacingEm = obj.float("letterSpacingEm")?.coerceIn(-0.05f, 0.2f)
            ?: obj.float("letterSpacing")?.coerceIn(-0.05f, 0.2f)

        val firstLineIndentEm = obj.float("firstLineIndentEm")?.coerceIn(0f, 4f)
            ?: parseIndent(obj["paragraphIndent"])

        val pageMarginLeft = obj.float("pageMarginLeft")?.let(ReaderMarginLimits::horizontal)
            ?: obj.float("paddingLeft")?.let { ReaderMarginLimits.horizontal((it - 14f) / 10f) }
        val pageMarginRight = obj.float("pageMarginRight")?.let(ReaderMarginLimits::horizontal)
            ?: obj.float("paddingRight")?.let { ReaderMarginLimits.horizontal((it - 14f) / 10f) }
        val pageMarginTop = obj.float("pageMarginTop")?.let(ReaderMarginLimits::vertical)
            ?: obj.float("paddingTop")?.let { ReaderMarginLimits.vertical(it / 18f) }
        val pageMarginBottom = obj.float("pageMarginBottom")?.let(ReaderMarginLimits::vertical)
            ?: obj.float("paddingBottom")?.let { ReaderMarginLimits.vertical(it / 18f) }

        val fontWeight = obj.int("fontWeight")?.takeIf { it in 100..900 }?.coerceIn(300, 700)
            ?: obj.int("textBold")?.let { if (it !in 0..2) null else when (it) { 1 -> 700; 2 -> 300; else -> 400 } }

        val textFont = obj.str("textFont")
        val fontFromFamily = parseReaderFont(obj.str("fontFamily"))
        val font = when {
            obj.str("font") != null -> parseReaderFont(obj.str("font"))
            fontFromFamily != null && textFont.isNullOrBlank() -> fontFromFamily
            textFont != null && textFont.isBlank() -> ReaderFont.SYSTEM
            else -> null
        }
        val fontNameHint = obj.str("customFontName")?.takeIf { it.isNotBlank() }
            ?: textFont?.takeIf { it.isNotBlank() }?.let(::fontBaseName)

        val bodySp = textSizeSp?.coerceIn(6f, 60f) ?: (fontScale?.let { it * DEFAULT_TEXT_SIZE_SP } ?: DEFAULT_TEXT_SIZE_SP)
        val titleScale = obj.float("titleScale")?.coerceIn(1f, 2f)
            ?: obj.float("titleSize")?.takeIf { it in -20f..60f }?.let { ((bodySp + it) / bodySp).coerceIn(1f, 2f) }

        val looksLegado = obj.containsKey("lineSpacingExtra") || obj.containsKey("textSize") || obj.containsKey("titleMode")
        val legadoPitchSp = bodySp * ((lineSpacingExtra ?: 12f).coerceIn(1f, 30f) / 10f) * LEGADO_FONT_LINE_FACTOR
        val titleTopSpacing = obj.float("titleTopSpacingEm")?.coerceIn(0f, 3f)
            ?: obj.float("titleTopSpacing")?.let { if (looksLegado) (it / legadoPitchSp).coerceIn(0f, 3f) else it.coerceIn(0f, 3f) }
        val titleBottomSpacing = obj.float("titleBottomSpacingEm")?.coerceIn(0f, 3f)
            ?: obj.float("titleBottomSpacing")?.let { if (looksLegado) (it / legadoPitchSp).coerceIn(0f, 3f) else it.coerceIn(0f, 3f) }

        val titleAlignment = parseTitleAlignment(obj.str("titleAlignment"))
            ?: obj.int("titleMode")?.let { when (it) { 1 -> ReaderTitleAlignment.CENTER; 3 -> ReaderTitleAlignment.END; 0 -> ReaderTitleAlignment.START; else -> null } }

        val pageAnim = obj.int("pageAnim")?.takeIf { it in 0..6 }
        val pageMode = obj.str("pageMode")?.let(::parsePageMode)
            ?: when (pageAnim) { 3 -> PageMode.SCROLL; null -> null; else -> PageMode.PAGINATED }
        val pageTurnAnimation = obj.str("pageTurnAnimation")?.let(::parsePageTurnAnimation)
            ?: when (pageAnim) {
                0 -> PageTurnAnimation.COVER
                1 -> PageTurnAnimation.SLIDE
                2, 5 -> PageTurnAnimation.SIMULATION
                3, 4, 6 -> PageTurnAnimation.NONE
                else -> null
            }

        return ReaderTypographyPreset(
            name = obj.str("name"),
            fontScale = fontScale,
            font = font,
            fontNameHint = fontNameHint,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
            letterSpacingEm = letterSpacingEm,
            paragraphSpacingEm = paragraphSpacingEm,
            firstLineIndentEm = firstLineIndentEm,
            pageMarginLeft = pageMarginLeft,
            pageMarginRight = pageMarginRight,
            pageMarginTop = pageMarginTop,
            pageMarginBottom = pageMarginBottom,
            titleScale = titleScale,
            titleTopSpacing = titleTopSpacing,
            titleBottomSpacing = titleBottomSpacing,
            titleAlignment = titleAlignment,
            titleBold = obj.bool("titleBold"),
            headerMarginTop = obj.float("headerMarginTop")?.coerceIn(0f, 2f),
            footerMarginBottom = obj.float("footerMarginBottom")?.coerceIn(0f, 2f),
            textJustification = obj.bool("textJustification") ?: obj.bool("textFullJustify"),
            showHeader = obj.bool("showHeader"),
            showFooter = obj.bool("showFooter"),
            publisherStyleMode = obj.str("publisherStyleMode")?.let(::parsePublisherStyleMode),
            pageMode = pageMode,
            pageTurnAnimation = pageTurnAnimation
        )
    }

    // ---------- 应用到 MoRead ----------

    fun applyToTheme(
        theme: CustomReaderTheme,
        preset: ReaderTypographyPreset,
        fontLibrary: List<ReaderFontAsset> = emptyList(),
        notes: MutableList<String> = mutableListOf()
    ): CustomReaderTheme {
        var out = theme.copy(
            fontScale = preset.fontScale ?: theme.fontScale,
            fontWeight = preset.fontWeight ?: theme.fontWeight,
            lineHeight = preset.lineHeight ?: theme.lineHeight,
            letterSpacingEm = preset.letterSpacingEm ?: theme.letterSpacingEm,
            paragraphSpacingEm = preset.paragraphSpacingEm ?: theme.paragraphSpacingEm,
            firstLineIndentEm = preset.firstLineIndentEm ?: theme.firstLineIndentEm,
            pageMarginLeft = preset.pageMarginLeft?.let(ReaderMarginLimits::horizontal) ?: theme.pageMarginLeft,
            pageMarginRight = preset.pageMarginRight?.let(ReaderMarginLimits::horizontal) ?: theme.pageMarginRight,
            pageMarginTop = preset.pageMarginTop?.let(ReaderMarginLimits::vertical) ?: theme.pageMarginTop,
            pageMarginBottom = preset.pageMarginBottom?.let(ReaderMarginLimits::vertical) ?: theme.pageMarginBottom,
            titleScale = preset.titleScale ?: theme.titleScale,
            titleTopSpacing = preset.titleTopSpacing ?: theme.titleTopSpacing,
            titleBottomSpacing = preset.titleBottomSpacing ?: theme.titleBottomSpacing,
            headerMarginTop = preset.headerMarginTop ?: theme.headerMarginTop,
            footerMarginBottom = preset.footerMarginBottom ?: theme.footerMarginBottom,
            textJustification = preset.textJustification ?: theme.textJustification,
            showHeader = preset.showHeader ?: theme.showHeader,
            showFooter = preset.showFooter ?: theme.showFooter,
            publisherStyleMode = preset.publisherStyleMode ?: theme.publisherStyleMode
        )
        out = out.withNormalizedMargins()
        if (preset.titleAlignment != null || preset.titleBold != null) {
            out = out.copy(
                titleStyle = out.titleStyle.copy(
                    alignment = preset.titleAlignment ?: out.titleStyle.alignment,
                    bold = preset.titleBold ?: out.titleStyle.bold
                )
            )
        }

        val requestedFont = preset.font
        val hint = preset.fontNameHint?.trim().orEmpty()
        when {
            requestedFont != null && requestedFont != ReaderFont.CUSTOM -> {
                out = out.copy(font = requestedFont)
            }
            hint.isNotBlank() -> {
                val asset = findFontAsset(fontLibrary, hint)
                if (asset != null) {
                    out = out.copy(
                        font = ReaderFont.CUSTOM,
                        customFontId = asset.id,
                        customFontPath = asset.filePath,
                        customFontName = asset.displayName
                    )
                } else if (requestedFont == ReaderFont.CUSTOM && out.font == ReaderFont.CUSTOM && !out.customFontId.isNullOrBlank()) {
                    notes.add("配置中的字体与当前自定义字体不同，已沿用当前已导入字体")
                } else {
                    notes.add("字体「$hint」未在本机字体库中找到，已保留当前字体")
                }
            }
            requestedFont == ReaderFont.CUSTOM -> {
                if (!(out.font == ReaderFont.CUSTOM && !out.customFontId.isNullOrBlank())) {
                    out = out.copy(font = ReaderFont.SYSTEM)
                }
            }
        }
        return out
    }

    private fun findFontAsset(library: List<ReaderFontAsset>, hint: String): ReaderFontAsset? {
        val target = normalizeFontName(hint)
        if (target.isBlank()) return null
        fun exact(a: ReaderFontAsset): Boolean =
            normalizeFontName(a.displayName) == target ||
                normalizeFontName(a.originalFileName) == target ||
                normalizeFontName(fontBaseName(a.filePath)) == target
        library.firstOrNull(::exact)?.let { return it }
        return library.firstOrNull { asset ->
            val names = listOf(asset.displayName, asset.originalFileName, fontBaseName(asset.filePath))
                .map(::normalizeFontName).filter { it.length >= 2 }
            names.any { norm -> norm.contains(target) || (target.length >= 2 && target.contains(norm)) }
        }
    }

    private fun normalizeFontName(value: String): String {
        val base = fontBaseName(value).lowercase(Locale.ROOT)
        return base.filter { it.isLetterOrDigit() || it.code > 0x2E80 }
    }

    private fun fontBaseName(path: String): String {
        val name = path.replace('\\', '/').substringAfterLast('/').trim()
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) else name
    }

    // ---------- 预览摘要 ----------

    fun describePreset(preset: ReaderTypographyPreset): String {
        val parts = mutableListOf<String>()
        preset.fontScale?.let { parts.add("字号 %.1fsp".format(Locale.ROOT, it * DEFAULT_TEXT_SIZE_SP)) }
        preset.lineHeight?.let { parts.add("行距 %.2f".format(Locale.ROOT, it)) }
        preset.paragraphSpacingEm?.let { parts.add("段距 %.2f".format(Locale.ROOT, it)) }
        preset.firstLineIndentEm?.let { parts.add("首行缩进 %.1f字".format(Locale.ROOT, it)) }
        preset.letterSpacingEm?.let { parts.add("字间距 %.2f".format(Locale.ROOT, it)) }
        val left = preset.pageMarginLeft?.let(ReaderMarginLimits::horizontal)
        val right = preset.pageMarginRight?.let(ReaderMarginLimits::horizontal)
        if (left != null || right != null) {
            val l = ((left ?: 1f) * 10f + 14f).roundToInt()
            val r = ((right ?: 1f) * 10f + 14f).roundToInt()
            parts.add("左右边距 $l/$r dp")
        }
        preset.fontWeight?.let {
            parts.add(when { it >= 600 -> "粗体"; it <= 350 -> "细体"; else -> "常规字重" })
        }
        preset.pageMode?.let { parts.add(if (it == PageMode.SCROLL) "滚动阅读" else "分页阅读") }
        preset.pageTurnAnimation?.let {
            parts.add(when (it) {
                PageTurnAnimation.SIMULATION -> "仿真翻页"
                PageTurnAnimation.MODERN_SIMULATION -> "现代仿真"
                PageTurnAnimation.COVER -> "覆盖翻页"
                PageTurnAnimation.SLIDE -> "滑动翻页"
                PageTurnAnimation.NONE -> "无动画翻页"
            })
        }
        return if (parts.isEmpty()) "仅包含配色以外的少量排版字段或未识别的参数" else parts.joinToString(" · ")
    }

    // ---------- 解析小工具 ----------

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString || it.content.isNotBlank() }?.content?.takeIf { it.isNotBlank() || key == "textFont" }

    private fun JsonObject.float(key: String): Float? =
        (this[key] as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() }

    private fun JsonObject.int(key: String): Int? = float(key)?.roundToInt()

    private fun JsonObject.bool(key: String): Boolean? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        primitive.booleanOrNull?.let { return it }
        return primitive.floatOrNull?.let { if (it == 0f) false else true }
    }

    private fun JsonElement.jsonStringOrNull(): String? = (this as? JsonPrimitive)?.content

    private fun normalizeFontScale(value: Float): Float = if (value > 4f) value / 100f else value

    private fun parseIndent(element: JsonElement?): Float? {
        val primitive = element as? JsonPrimitive ?: return null
        primitive.floatOrNull?.let { return it.coerceIn(0f, 4f) }
        val s = primitive.content
        var total = 0f
        for (c in s) {
            total += when {
                c == '　' -> 1f
                c == ' ' || c == '\t' -> 0.5f
                else -> 1f
            }
        }
        return total.coerceIn(0f, 4f)
    }

    private fun parseReaderFont(raw: String?): ReaderFont? {
        if (raw.isNullOrBlank()) return null
        return when (raw.trim().lowercase(Locale.ROOT)) {
            "system", "default", "sans" -> ReaderFont.SYSTEM
            "serif", "sreif" -> ReaderFont.SERIF
            "sans-serif", "sans_serif", "sansserif" -> ReaderFont.SANS_SERIF
            "monospace", "mono", "monospaced" -> ReaderFont.MONOSPACE
            "custom" -> ReaderFont.CUSTOM
            else -> null
        }
    }

    private fun parseTitleAlignment(raw: String?): ReaderTitleAlignment? {
        if (raw.isNullOrBlank()) return null
        return when (raw.trim().uppercase(Locale.ROOT)) {
            "START", "LEFT" -> ReaderTitleAlignment.START
            "CENTER" -> ReaderTitleAlignment.CENTER
            "END", "RIGHT" -> ReaderTitleAlignment.END
            else -> null
        }
    }

    private fun parsePublisherStyleMode(raw: String): PublisherStyleMode? = runCatching {
        PublisherStyleMode.valueOf(raw.trim().uppercase(Locale.ROOT))
    }.getOrNull()

    private fun parsePageMode(raw: String): PageMode? = when (raw.trim().lowercase(Locale.ROOT)) {
        "scroll", "vertical" -> PageMode.SCROLL
        "paginated", "page", "paged", "horizontal" -> PageMode.PAGINATED
        else -> null
    }

    private fun parsePageTurnAnimation(raw: String): PageTurnAnimation? = runCatching {
        PageTurnAnimation.valueOf(raw.trim().uppercase(Locale.ROOT))
    }.getOrNull()

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            (bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte() || bytes[2] == 0x05.toByte() && bytes[3] == 0x06.toByte())

    private fun readBounded(input: ZipInputStream): ByteArray? {
        val buffer = ByteArray(32 * 1024)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > MAX_ZIP_ENTRY_BYTES) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun decodeUtf8(bytes: ByteArray): String = bytes.toString(Charsets.UTF_8)
}
