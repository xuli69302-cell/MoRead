package com.mozhi.reader.core.datastore

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTypographyTransferTest {

    private fun zipOf(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (path, content) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val legadoJson = """
        {
          "name": "简洁看书",
          "bgStr": "#EEEEEE",
          "textColor": "#3E3D3B",
          "textSize": 22,
          "lineSpacingExtra": 14,
          "paragraphSpacing": 3,
          "letterSpacing": 0.12,
          "paragraphIndent": "　　",
          "paddingLeft": 20,
          "paddingRight": 18,
          "paddingTop": 12,
          "paddingBottom": 8,
          "textBold": 1,
          "titleSize": 4,
          "titleTopSpacing": 24,
          "titleBottomSpacing": 12,
          "titleMode": 1,
          "pageAnim": 0,
          "textFont": "/storage/emulated/0/fonts/霞鹜文楷.ttf"
        }
    """.trimIndent()

    @Test
    fun `解析 Legado 单对象排版 JSON`() {
        val candidates = ReaderTypographyTransfer.decode(legadoJson.toByteArray(Charsets.UTF_8), "readConfig.json")
        assertEquals(1, candidates.size)
        val candidate = candidates.first()
        assertEquals("简洁看书", candidate.name)
        val p = candidate.preset
        assertEquals(22f / 17f, p.fontScale!!, 0.001f)
        assertEquals(14 / 10f * 1.25f, p.lineHeight!!, 0.001f)
        assertEquals(1.25f * 0.3f, p.paragraphSpacingEm!!, 0.001f)
        assertEquals(0.12f, p.letterSpacingEm!!, 0.001f)
        assertEquals(2f, p.firstLineIndentEm!!, 0.01f)
        assertEquals((20f - 14f) / 10f, p.pageMarginLeft!!, 0.001f)
        assertEquals((18f - 14f) / 10f, p.pageMarginRight!!, 0.001f)
        assertEquals(12f / 18f, p.pageMarginTop!!, 0.001f)
        assertEquals(8f / 18f, p.pageMarginBottom!!, 0.001f)
        assertEquals(700, p.fontWeight)
        assertEquals(26f / 22f, p.titleScale!!, 0.01f)
        assertEquals(ReaderTitleAlignment.CENTER, p.titleAlignment)
        assertEquals(PageTurnAnimation.COVER, p.pageTurnAnimation)
        assertEquals(PageMode.PAGINATED, p.pageMode)
        assertTrue(p.fontNameHint!!.contains("霞鹜文楷"))
        assertTrue(p.titleTopSpacing!! > 0f)
        assertTrue(p.titleBottomSpacing!! > p.titleTopSpacing!! * 0.3f)
    }

    @Test
    fun `解析 Legado ZIP 配置包（含子目录与字体文件）`() {
        val zip = zipOf(
            mapOf(
                "backup/fonts/lxgw.ttf" to "binary-font-placeholder",
                "backup/readConfig.json" to legadoJson
            )
        )
        val candidates = ReaderTypographyTransfer.decode(zip, "readConfig.zip")
        assertEquals(1, candidates.size)
        assertEquals(22f / 17f, candidates.first().preset.fontScale!!, 0.001f)
    }

    @Test
    fun `解析多配置数组并支持部分字段合并不覆盖未提及项`() {
        val array = """
            [
              {"name":"方案A","textSize":20,"lineSpacingExtra":10,"paragraphSpacing":2},
              {"name":"方案B","textSize":24,"paragraphIndent":"    "}
            ]
        """.trimIndent()
        val candidates = ReaderTypographyTransfer.decode(array.toByteArray(Charsets.UTF_8))
        assertEquals(2, candidates.size)
        assertEquals("方案A", candidates[0].name)
        assertEquals("方案B", candidates[1].name)

        val base = CustomReaderTheme(1L, "测试", 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt())
        val appliedA = ReaderTypographyTransfer.applyToTheme(base, candidates[0].preset)
        assertEquals(20f / 17f, appliedA.fontScale, 0.001f)
        assertEquals(1.0f * 1.25f, appliedA.lineHeight, 0.001f)
        // 方案A 未提及首行缩进/左右边距，必须保留原值
        assertEquals(base.firstLineIndentEm, appliedA.firstLineIndentEm, 0.001f)
        assertEquals(base.pageMarginLeft, appliedA.pageMarginLeft, 0.001f)
        // 方案B 未提及行高，保留原行高；4 个半角空格缩进 = 2em
        val appliedB = ReaderTypographyTransfer.applyToTheme(base, candidates[1].preset)
        assertEquals(base.lineHeight, appliedB.lineHeight, 0.001f)
        assertEquals(2f, appliedB.firstLineIndentEm!!, 0.01f)
    }

    @Test
    fun `非排版 JSON 或损坏压缩包拒绝并抛友好异常`() {
        val booksJson = """[{"bookUrl":"https://a","name":"某小说","author":"张三"}]"""
        assertThrows(ReaderTypographyTransferException::class.java) {
            ReaderTypographyTransfer.decode(booksJson.toByteArray(Charsets.UTF_8), "books.json")
        }
        assertThrows(ReaderTypographyTransferException::class.java) {
            ReaderTypographyTransfer.decode("not json at all".toByteArray(Charsets.UTF_8), "a.txt")
        }
        assertThrows(ReaderTypographyTransferException::class.java) {
            ReaderTypographyTransfer.decode(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2, 3), "broken.zip")
        }
    }

    @Test
    fun `MoRead 导出再导入无损还原排版字段且导出兼容 Legado`() {
        val original = CustomReaderTheme(
            id = 7L, name = "我的纸", backgroundArgb = 0xFFF5EBDC.toInt(),
            textArgb = 0xFF332A22.toInt(), accentArgb = 0xFF9E5A3C.toInt(),
            font = ReaderFont.SERIF, fontScale = 1.3f, fontWeight = 500, lineHeight = 1.72f,
            pageMarginLeft = 1.4f, pageMarginRight = 1.6f, pageMarginTop = 0.6f, pageMarginBottom = 0.4f,
            letterSpacingEm = 0.06f, paragraphSpacingEm = 0.8f, firstLineIndentEm = 0f,
            titleScale = 1.5f, titleTopSpacing = 0.9f, titleBottomSpacing = 1.4f,
            titleStyle = ReaderTitleStyle(alignment = ReaderTitleAlignment.CENTER, bold = false),
            headerMarginTop = 0.5f, footerMarginBottom = 0.25f,
            textJustification = false, showHeader = false, showFooter = true
        )
        val settings = ReaderSettings(
            fontScale = original.fontScale,
            font = original.font,
            fontWeight = original.fontWeight,
            lineHeight = original.lineHeight,
            pageMarginLeft = original.pageMarginLeft,
            pageMarginRight = original.pageMarginRight,
            pageMarginTop = original.pageMarginTop,
            pageMarginBottom = original.pageMarginBottom,
            letterSpacingEm = original.letterSpacingEm,
            paragraphSpacingEm = original.paragraphSpacingEm,
            firstLineIndentEm = original.firstLineIndentEm,
            titleScale = original.titleScale,
            titleTopSpacing = original.titleTopSpacing,
            titleBottomSpacing = original.titleBottomSpacing,
            titleStyle = original.titleStyle,
            headerMarginTop = original.headerMarginTop,
            footerMarginBottom = original.footerMarginBottom,
            textJustification = original.textJustification,
            showHeader = original.showHeader,
            showFooter = original.showFooter,
            pageMode = PageMode.PAGINATED,
            pageTurnAnimation = PageTurnAnimation.MODERN_SIMULATION
        )
        val encoded = ReaderTypographyTransfer.encode(settings, name = "纸感方案")
        assertTrue("导出 JSON 应包含 Legado 兼容字段 textSize", encoded.contains("\"textSize\""))
        assertTrue("导出 JSON 应包含 Legado 兼容字段 lineSpacingExtra", encoded.contains("\"lineSpacingExtra\""))

        val decoded = ReaderTypographyTransfer.decode(encoded.toByteArray(Charsets.UTF_8), "moard.json")
        assertEquals(1, decoded.size)
        assertEquals("纸感方案", decoded.first().name)
        val p = decoded.first().preset
        assertEquals(PageTurnAnimation.MODERN_SIMULATION, p.pageTurnAnimation)
        assertEquals(PageMode.PAGINATED, p.pageMode)

        val restored = ReaderTypographyTransfer.applyToTheme(original, p)
        assertEquals(original.fontScale, restored.fontScale, 0.0001f)
        assertEquals(original.font, restored.font)
        assertEquals(original.fontWeight, restored.fontWeight)
        assertEquals(original.lineHeight, restored.lineHeight, 0.0001f)
        assertEquals(original.pageMarginLeft, restored.pageMarginLeft, 0.0001f)
        assertEquals(original.pageMarginRight, restored.pageMarginRight, 0.0001f)
        assertEquals(original.pageMarginTop, restored.pageMarginTop, 0.0001f)
        assertEquals(original.pageMarginBottom, restored.pageMarginBottom, 0.0001f)
        assertEquals(original.letterSpacingEm, restored.letterSpacingEm, 0.0001f)
        assertEquals(original.paragraphSpacingEm, restored.paragraphSpacingEm, 0.0001f)
        assertEquals(original.firstLineIndentEm, restored.firstLineIndentEm, 0.0001f)
        assertEquals(original.titleScale, restored.titleScale, 0.0001f)
        assertEquals(original.titleTopSpacing, restored.titleTopSpacing, 0.0001f)
        assertEquals(original.titleBottomSpacing, restored.titleBottomSpacing, 0.0001f)
        assertEquals(original.titleStyle.alignment, restored.titleStyle.alignment)
        assertEquals(original.titleStyle.bold, restored.titleStyle.bold)
        assertEquals(original.headerMarginTop, restored.headerMarginTop, 0.0001f)
        assertEquals(original.footerMarginBottom, restored.footerMarginBottom, 0.0001f)
        assertEquals(original.textJustification, restored.textJustification)
        assertEquals(original.showHeader, restored.showHeader)
        assertEquals(original.showFooter, restored.showFooter)
        assertEquals(original.backgroundArgb, restored.backgroundArgb)
        assertEquals(original.textArgb, restored.textArgb)
    }

    @Test
    fun `外部字体命中字体库则应用未命中则保留原字体并提示`() {
        val font = ReaderFontAsset(id = "font-1", displayName = "霞鹜文楷", filePath = "/data/fonts/lxgw.ttf", originalFileName = "lxgw.ttf")
        val pMatched = ReaderTypographyTransfer.decode(legadoJson.toByteArray()).first().preset
        val notes = mutableListOf<String>()
        val matchedTheme = ReaderTypographyTransfer.applyToTheme(
            CustomReaderTheme(1L, "t", 0, 0, 0, font = ReaderFont.SYSTEM),
            pMatched, listOf(font), notes
        )
        assertEquals(ReaderFont.CUSTOM, matchedTheme.font)
        assertEquals("font-1", matchedTheme.customFontId)

        val missingNotes = mutableListOf<String>()
        val pMissing = pMatched.copy(fontNameHint = "不存在的字体ABC")
        val unmatchedTheme = ReaderTypographyTransfer.applyToTheme(
            CustomReaderTheme(1L, "t", 0, 0, 0, font = ReaderFont.SERIF),
            pMissing, emptyList(), missingNotes
        )
        assertEquals(ReaderFont.SERIF, unmatchedTheme.font)
        assertTrue(missingNotes.isNotEmpty())
    }

    @Test
    fun `越界数值收敛到 MoRead 安全范围且空配置对象不误判`() {
        val extreme = """{"name":"极端","textSize":99,"lineSpacingExtra":60,"paragraphSpacing":50,"letterSpacing":9,"firstLineIndentEm":99,"paddingLeft":999}"""
        val p = ReaderTypographyTransfer.decode(extreme.toByteArray()).first().preset
        assertTrue(p.fontScale!! <= 2f)
        assertTrue(p.lineHeight!! <= 2.2f)
        assertTrue(p.paragraphSpacingEm!! <= 1.5f)
        assertTrue(p.letterSpacingEm!! <= 0.2f)
        assertTrue(p.firstLineIndentEm!! <= 4f)
        assertTrue(p.pageMarginLeft!! <= ReaderMarginLimits.HORIZONTAL_MAX)
        assertNotNull(ReaderTypographyTransfer.encode(ReaderSettings(), "默认"))
        assertNull(p.font)

        assertThrows(ReaderTypographyTransferException::class.java) {
            ReaderTypographyTransfer.decode("{\"foo\":1,\"bar\":2}".toByteArray())
        }
    }
}
