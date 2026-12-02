package com.openpdf.suite.engine

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class OcrEngineTest {

    private fun createBlankPdf(pageCount: Int, rotation: Int = 0): ByteArray {
        val doc = PDDocument()
        for (i in 0 until pageCount) {
            val page = PDPage(PDRectangle.LETTER)
            page.rotation = rotation
            doc.addPage(page)
        }
        val out = ByteArrayOutputStream()
        doc.save(out)
        doc.close()
        return out.toByteArray()
    }

    @Test
    fun testEmbedInvisibleTextLayer_writesSearchableTextWithRenderingModeNeither() {
        val srcPdf = createBlankPdf(2)
        val ocrPages = listOf(
            OcrPageResult(
                pageNumber = 1,
                fullText = "OpenPDF Offline OCR",
                wordBoxes = listOf(
                    OcrWordBox("OpenPDF", 100f, 100f, 260f, 140f),
                    OcrWordBox("Offline", 280f, 100f, 400f, 140f),
                    OcrWordBox("OCR", 420f, 100f, 500f, 140f)
                ),
                imageWidth = 1000,
                imageHeight = 1400
            ),
            OcrPageResult(
                pageNumber = 2,
                fullText = "Invoice Total 250",
                wordBoxes = listOf(
                    OcrWordBox("Invoice", 80f, 200f, 220f, 240f),
                    OcrWordBox("Total", 240f, 200f, 340f, 240f),
                    OcrWordBox("250", 360f, 200f, 440f, 240f)
                ),
                imageWidth = 1000,
                imageHeight = 1400
            )
        )

        val out = ByteArrayOutputStream()
        val result = OcrEngine.embedInvisibleTextLayer(
            input = ByteArrayInputStream(srcPdf),
            ocrResults = ocrPages,
            output = out
        )

        assertEquals(2, result.pagesProcessed)
        assertEquals(6, result.totalWordsRecognized)
        assertEquals("OpenPDF Offline OCR", result.extractedTextByPage[1])
        assertEquals("Invoice Total 250", result.extractedTextByPage[2])

        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            val stripper = PDFTextStripper()
            stripper.startPage = 1
            stripper.endPage = 1
            val p1Text = stripper.getText(doc)
            assertTrue(p1Text.contains("OpenPDF"))
            assertTrue(p1Text.contains("Offline"))
            assertTrue(p1Text.contains("OCR"))

            stripper.startPage = 2
            stripper.endPage = 2
            val p2Text = stripper.getText(doc)
            assertTrue(p2Text.contains("Invoice"))
            assertTrue(p2Text.contains("250"))

            // Verify RenderingMode.NEITHER (PDF operator "3 Tr") is emitted in page 1 content stream
            val rawContent = doc.getPage(0).contents.readBytes().toString(Charsets.ISO_8859_1)
            assertTrue("Expected '3 Tr' (RenderingMode.NEITHER) in content stream", rawContent.contains("3 Tr"))
        }
    }

    @Test
    fun testEmbedInvisibleTextLayer_rotatedPageAndEmptyWords_succeedsCleanly() {
        val srcPdf = createBlankPdf(2, rotation = 90)
        val ocrPages = listOf(
            OcrPageResult(
                pageNumber = 1,
                fullText = "Rotated",
                wordBoxes = listOf(OcrWordBox("Rotated", 120f, 150f, 320f, 200f)),
                imageWidth = 1400,
                imageHeight = 1000
            ),
            OcrPageResult(
                pageNumber = 2,
                fullText = "",
                wordBoxes = emptyList(),
                imageWidth = 1400,
                imageHeight = 1000
            )
        )

        val out = ByteArrayOutputStream()
        val result = OcrEngine.embedInvisibleTextLayer(
            input = ByteArrayInputStream(srcPdf),
            ocrResults = ocrPages,
            output = out
        )

        assertEquals(2, result.pagesProcessed)
        assertEquals(1, result.totalWordsRecognized)

        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            val stripper = PDFTextStripper()
            stripper.startPage = 1
            stripper.endPage = 1
            assertTrue(stripper.getText(doc).contains("Rotated"))
        }
    }

    @Test
    fun testEmbedInvisibleTextLayer_outOfBoundsPage_throwsIllegalArgumentException() {
        val srcPdf = createBlankPdf(1)
        val badPages = listOf(
            OcrPageResult(
                pageNumber = 3,
                fullText = "Oops",
                wordBoxes = listOf(OcrWordBox("Oops", 10f, 10f, 50f, 30f)),
                imageWidth = 500,
                imageHeight = 500
            )
        )

        assertThrows(IllegalArgumentException::class.java) {
            OcrEngine.embedInvisibleTextLayer(
                input = ByteArrayInputStream(srcPdf),
                ocrResults = badPages,
                output = ByteArrayOutputStream()
            )
        }
    }

    @Test
    fun testMakeSearchablePdf_invalidDpi_throwsIllegalArgumentException() = runTest {
        var threw = false
        try {
            OcrEngine.makeSearchablePdf(
                pdfFile = File("nonexistent.pdf"),
                output = ByteArrayOutputStream(),
                dpi = 0
            )
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun testEmbedInvisibleTextLayer_sanitizesSmartPunctuationAndUnicode() {
        val srcPdf = createBlankPdf(1)
        val ocrPages = listOf(
            OcrPageResult(
                pageNumber = 1,
                fullText = "It\u2019s \u201Csearchable\u201D\u2014100%\u00AD",
                wordBoxes = listOf(
                    OcrWordBox("It\u2019s", 50f, 100f, 140f, 130f),
                    OcrWordBox("\u201Csearchable\u201D\u2014100%\u00AD", 160f, 100f, 420f, 130f)
                ),
                imageWidth = 1000,
                imageHeight = 1400
            )
        )

        val out = ByteArrayOutputStream()
        OcrEngine.embedInvisibleTextLayer(
            input = ByteArrayInputStream(srcPdf),
            ocrResults = ocrPages,
            output = out
        )

        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            val text = PDFTextStripper().getText(doc)
            assertTrue("Expected normalized apostrophe in '$text'", text.contains("It's"))
            assertTrue("Expected normalized quotes/dash in '$text'", text.contains("\"searchable\"-100%"))
        }
    }
}
