package com.openpdf.suite.engine

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import javax.imageio.ImageIO

class ConvertEngineTest {

    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private fun createJpeg(w: Int, h: Int): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(30, 120, 200)
        g.fillRect(0, 0, w, h)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "jpg", out)
        return out.toByteArray()
    }

    private fun createPng(w: Int, h: Int): ByteArray {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = Color(220, 90, 40, 255)
        g.fillRect(0, 0, w, h)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }

    @Test
    fun testImagesToPdf_a4PortraitAndLandscape_createsExpectedPages() {
        val img1 = createJpeg(400, 300)
        val img2 = createPng(200, 500)

        val outPortrait = ByteArrayOutputStream()
        val countP = ConvertEngine.imagesToPdf(
            imageBytesList = listOf(img1, img2),
            options = ImageToPdfOptions(
                pageSize = PdfPageSize.A4,
                orientation = PageOrientation.PORTRAIT,
                marginPts = 20f
            ),
            output = outPortrait
        )
        assertEquals(2, countP)

        PDDocument.load(ByteArrayInputStream(outPortrait.toByteArray())).use { doc ->
            assertEquals(2, doc.numberOfPages)
            assertEquals(PDRectangle.A4.width, doc.getPage(0).mediaBox.width, 0.5f)
            assertEquals(PDRectangle.A4.height, doc.getPage(0).mediaBox.height, 0.5f)
            assertEquals(1, doc.getPage(0).resources.xObjectNames.count())
            assertEquals(1, doc.getPage(1).resources.xObjectNames.count())
        }

        val outLandscape = ByteArrayOutputStream()
        ConvertEngine.imagesToPdf(
            imageBytesList = listOf(img1),
            options = ImageToPdfOptions(
                pageSize = PdfPageSize.LETTER,
                orientation = PageOrientation.LANDSCAPE,
                marginPts = 12f
            ),
            output = outLandscape
        )

        PDDocument.load(ByteArrayInputStream(outLandscape.toByteArray())).use { doc ->
            val box = doc.getPage(0).mediaBox
            assertTrue("Expected landscape width > height", box.width > box.height)
            assertEquals(PDRectangle.LETTER.height, box.width, 0.5f)
            assertEquals(PDRectangle.LETTER.width, box.height, 0.5f)
        }
    }

    @Test
    fun testImagesToPdf_fitMode_sizesPageToImagePlusMargins() {
        val img = createJpeg(320, 240)
        val out = ByteArrayOutputStream()

        ConvertEngine.imagesToPdf(
            imageBytesList = listOf(img),
            options = ImageToPdfOptions(pageSize = PdfPageSize.FIT, marginPts = 10f),
            output = out
        )

        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            val box = doc.getPage(0).mediaBox
            assertEquals(340f, box.width, 0.5f)
            assertEquals(260f, box.height, 0.5f)
        }
    }

    @Test
    fun testImagesToPdf_emptyInput_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            ConvertEngine.imagesToPdf(emptyList(), ImageToPdfOptions(), ByteArrayOutputStream())
        }
    }

    @Test
    fun testComputePageSizeAndDrawRect_preservesAspectRatio() {
        val (pageRect, drawRect) = ConvertEngine.computePageSizeAndDrawRect(
            imgWidth = 1000,
            imgHeight = 500,
            options = ImageToPdfOptions(PdfPageSize.A4, PageOrientation.PORTRAIT, marginPts = 20f)
        )

        assertEquals(2f, drawRect.width / drawRect.height, 0.01f)
        assertTrue(drawRect.x >= 20f - 0.1f)
        assertTrue(drawRect.y >= 20f - 0.1f)
        assertTrue(drawRect.x + drawRect.width <= pageRect.width - 20f + 0.1f)
    }

    @Test
    fun testComputePixelDimensionsForDpi_calculatesExactPixels() {
        // US Letter 612 x 792 pts = 8.5 x 11 inches
        assertEquals(Pair(612, 792), ConvertEngine.computePixelDimensionsForDpi(612f, 792f, 72))
        assertEquals(Pair(1275, 1650), ConvertEngine.computePixelDimensionsForDpi(612f, 792f, 150))
        assertEquals(Pair(2550, 3300), ConvertEngine.computePixelDimensionsForDpi(612f, 792f, 300))

        assertThrows(IllegalArgumentException::class.java) {
            ConvertEngine.computePixelDimensionsForDpi(612f, 792f, 0)
        }
    }

    @Test
    fun testPackageByteEntriesAsZip_createsValidZipArchive() {
        val entries = listOf(
            "page_1.png" to byteArrayOf(1, 2, 3),
            "page_2.png" to byteArrayOf(4, 5, 6, 7)
        )
        val zipOut = ByteArrayOutputStream()
        val count = ConvertEngine.packageByteEntriesAsZip(entries, zipOut)

        assertEquals(2, count)
        val unpacked = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipOut.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                unpacked[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertEquals(2, unpacked.size)
        assertEquals(listOf<Byte>(1, 2, 3), unpacked["page_1.png"]!!.toList())
        assertEquals(listOf<Byte>(4, 5, 6, 7), unpacked["page_2.png"]!!.toList())

        assertThrows(IllegalArgumentException::class.java) {
            ConvertEngine.packageByteEntriesAsZip(emptyList(), ByteArrayOutputStream())
        }
    }

    @Test
    fun testBuildScanEnhanceColorMatrixArray_neutralAndGrayscale() {
        val neutral = ConvertEngine.buildScanEnhanceColorMatrixArray(
            brightness = 0f,
            contrast = 1f,
            grayscale = false
        )
        assertEquals(20, neutral.size)
        assertEquals(1f, neutral[0], 0.001f)
        assertEquals(0f, neutral[4], 0.001f)
        assertEquals(1f, neutral[6], 0.001f)
        assertEquals(1f, neutral[12], 0.001f)

        val gray = ConvertEngine.buildScanEnhanceColorMatrixArray(
            brightness = 10f,
            contrast = 1.5f,
            grayscale = true
        )
        // R, G, B rows should carry identical luminance weights
        assertEquals(gray[0], gray[5], 0.001f)
        assertEquals(gray[1], gray[6], 0.001f)
        assertEquals(gray[2], gray[7], 0.001f)
        assertEquals(gray[4], gray[9], 0.001f)
    }

    @Test
    fun testPackageFilesAsZip_packsRealFilesAndValidatesEmpty() {
        val f1 = tempFolder.newFile("page_1.png").apply { writeBytes(byteArrayOf(10, 20, 30)) }
        val f2 = tempFolder.newFile("page_2.png").apply { writeBytes(byteArrayOf(40, 50)) }

        val zipOut = ByteArrayOutputStream()
        val count = ConvertEngine.packageFilesAsZip(listOf(f1, f2), zipOut)
        assertEquals(2, count)

        val unpacked = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipOut.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                unpacked[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertEquals(listOf<Byte>(10, 20, 30), unpacked["page_1.png"]!!.toList())
        assertEquals(listOf<Byte>(40, 50), unpacked["page_2.png"]!!.toList())

        assertThrows(IllegalArgumentException::class.java) {
            ConvertEngine.packageFilesAsZip(emptyList(), ByteArrayOutputStream())
        }
    }

    @Test
    fun testRenderPdfPagesToFiles_invalidDpi_throwsIllegalArgumentException() {
        val dummyFile = File(tempFolder.root, "dummy.pdf")
        assertThrows(IllegalArgumentException::class.java) {
            ConvertEngine.renderPdfPagesToFiles(dummyFile, tempFolder.root, dpi = 0)
        }
    }

    @Test
    fun testComputePageSizeAndDrawRect_clampsOversizedMargin() {
        val (pageRect, drawRect) = ConvertEngine.computePageSizeAndDrawRect(
            imgWidth = 800,
            imgHeight = 600,
            options = ImageToPdfOptions(PdfPageSize.A4, PageOrientation.PORTRAIT, marginPts = 5000f)
        )
        assertTrue(drawRect.width > 0f && drawRect.height > 0f)
        assertTrue(drawRect.x >= 0f && drawRect.y >= 0f)
        assertTrue(drawRect.x + drawRect.width <= pageRect.width + 0.1f)
        assertTrue(drawRect.y + drawRect.height <= pageRect.height + 0.1f)
    }
}
