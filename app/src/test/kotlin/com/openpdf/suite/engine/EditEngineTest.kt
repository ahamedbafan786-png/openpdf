package com.openpdf.suite.engine

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class EditEngineTest {

    private fun createSamplePdf(
        pageCount: Int,
        initialRotation: Int = 0,
        box: PDRectangle = PDRectangle(600f, 800f)
    ): ByteArray {
        val doc = PDDocument()
        for (i in 1..pageCount) {
            val page = PDPage(box)
            page.rotation = initialRotation
            doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 12f)
                cs.newLineAtOffset(50f, 700f)
                cs.showText("CONTENT_$i")
                cs.endText()
            }
        }
        val out = ByteArrayOutputStream()
        doc.save(out)
        doc.close()
        return out.toByteArray()
    }

    private fun createPngBytes(width: Int, height: Int, withAlpha: Boolean): ByteArray {
        val type = if (withAlpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
        val img = BufferedImage(width, height, type)
        val g = img.createGraphics()
        if (withAlpha) {
            g.color = Color(0, 0, 0, 0)
            g.fillRect(0, 0, width, height)
            g.color = Color(20, 40, 160, 220)
            g.drawLine(4, height / 2, width - 4, height / 3)
        } else {
            g.color = Color(200, 50, 50)
            g.fillRect(0, 0, width, height)
        }
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "png", out)
        return out.toByteArray()
    }

    private fun createJpegBytes(width: Int, height: Int): ByteArray {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(40, 140, 220)
        g.fillRect(0, 0, width, height)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(img, "jpg", out)
        return out.toByteArray()
    }

    @Test
    fun testRotatePdf_globalAndRange_updatesRotationsCorrectly() {
        val srcPdf = createSamplePdf(4, initialRotation = 90)
        val out = ByteArrayOutputStream()

        val rotated = EditEngine.rotatePdf(
            input = ByteArrayInputStream(srcPdf),
            angleDegrees = 180,
            pageRangeSpec = "1,3-4",
            output = out
        )

        assertEquals(3, rotated)
        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            assertEquals(270, doc.getPage(0).rotation)
            assertEquals(90, doc.getPage(1).rotation)
            assertEquals(270, doc.getPage(2).rotation)
            assertEquals(270, doc.getPage(3).rotation)
        }
    }

    @Test
    fun testRotatePdf_invalidAngle_throwsIllegalArgumentException() {
        val srcPdf = createSamplePdf(2)
        assertThrows(IllegalArgumentException::class.java) {
            EditEngine.rotatePdf(
                input = ByteArrayInputStream(srcPdf),
                angleDegrees = 45,
                pageRangeSpec = "all",
                output = ByteArrayOutputStream()
            )
        }
    }

    @Test
    fun testComputeCroppedBox_respectsAllPageRotations() {
        val base = PDRectangle(0f, 0f, 400f, 800f)
        val margins = CropMargins(leftFraction = 0.1f, topFraction = 0.2f, rightFraction = 0.05f, bottomFraction = 0.15f)

        val r0 = EditEngine.computeCroppedBox(base, 0, margins)
        assertEquals(40f, r0.lowerLeftX, 0.01f)
        assertEquals(380f, r0.upperRightX, 0.01f)
        assertEquals(120f, r0.lowerLeftY, 0.01f)
        assertEquals(640f, r0.upperRightY, 0.01f)

        val r90 = EditEngine.computeCroppedBox(base, 90, margins)
        // 90° CW: visual left->bottom (lly + 0.1*800 = 80), visual right->top (ury - 0.05*800 = 760)
        // visual top->left (llx + 0.2*400 = 80), visual bottom->right (urx - 0.15*400 = 340)
        assertEquals(80f, r90.lowerLeftX, 0.01f)
        assertEquals(340f, r90.upperRightX, 0.01f)
        assertEquals(80f, r90.lowerLeftY, 0.01f)
        assertEquals(760f, r90.upperRightY, 0.01f)

        val r180 = EditEngine.computeCroppedBox(base, 180, margins)
        assertEquals(20f, r180.lowerLeftX, 0.01f)
        assertEquals(360f, r180.upperRightX, 0.01f)
        assertEquals(160f, r180.lowerLeftY, 0.01f)
        assertEquals(680f, r180.upperRightY, 0.01f)

        val r270 = EditEngine.computeCroppedBox(base, 270, margins)
        assertEquals(60f, r270.lowerLeftX, 0.01f)
        assertEquals(320f, r270.upperRightX, 0.01f)
        assertEquals(40f, r270.lowerLeftY, 0.01f)
        assertEquals(720f, r270.upperRightY, 0.01f)
    }

    @Test
    fun testCropPdf_appliesCropBoxToSelectedPages() {
        val srcPdf = createSamplePdf(3, box = PDRectangle(600f, 800f))
        val out = ByteArrayOutputStream()

        val cropped = EditEngine.cropPdf(
            input = ByteArrayInputStream(srcPdf),
            margins = CropMargins(leftFraction = 0.1f, topFraction = 0.1f, rightFraction = 0.1f, bottomFraction = 0.1f),
            pageRangeSpec = "1,3",
            output = out
        )

        assertEquals(2, cropped)
        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            assertEquals(480f, doc.getPage(0).cropBox.width, 0.1f)
            assertEquals(640f, doc.getPage(0).cropBox.height, 0.1f)
            assertEquals(600f, doc.getPage(1).cropBox.width, 0.1f)
            assertEquals(480f, doc.getPage(2).cropBox.width, 0.1f)
        }
    }

    @Test
    fun testAddWatermark_textAllPositionsAndLayers_embedsWatermarkText() {
        val srcPdf = createSamplePdf(3)

        for (pos in WatermarkPosition.entries) {
            val out = ByteArrayOutputStream()
            val layer = if (pos.ordinal % 2 == 0) WatermarkLayer.OVER_CONTENT else WatermarkLayer.UNDER_CONTENT
            val stamped = EditEngine.addWatermark(
                input = ByteArrayInputStream(srcPdf),
                options = WatermarkOptions(
                    text = "CONFIDENTIAL_${pos.name}",
                    fontSize = 36f,
                    opacity = 0.4f,
                    rotationDegrees = 30f,
                    position = pos,
                    layer = layer,
                    pageRangeSpec = "1-2"
                ),
                output = out
            )

            assertEquals(2, stamped)
            PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
                val stripper = PDFTextStripper()
                stripper.startPage = 1
                stripper.endPage = 1
                assertTrue(stripper.getText(doc).contains("CONFIDENTIAL_${pos.name}"))

                stripper.startPage = 3
                stripper.endPage = 3
                assertFalse(stripper.getText(doc).contains("CONFIDENTIAL_${pos.name}"))
            }
        }
    }

    @Test
    fun testAddWatermark_imageWatermark_embedsImageXObject() {
        val srcPdf = createSamplePdf(2)
        val jpegBytes = createJpegBytes(120, 60)
        val out = ByteArrayOutputStream()

        val count = EditEngine.addWatermark(
            input = ByteArrayInputStream(srcPdf),
            options = WatermarkOptions(
                imageBytes = jpegBytes,
                opacity = 0.5f,
                rotationDegrees = -15f,
                position = WatermarkPosition.BOTTOM_RIGHT,
                layer = WatermarkLayer.UNDER_CONTENT,
                pageRangeSpec = "2"
            ),
            output = out
        )

        assertEquals(1, count)
        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            assertEquals(0, doc.getPage(0).resources.xObjectNames.count())
            assertTrue(doc.getPage(1).resources.xObjectNames.count() >= 1)
        }
    }

    @Test
    fun testAddWatermark_invalidInputs_throws() {
        val srcPdf = createSamplePdf(1)
        assertThrows(IllegalArgumentException::class.java) {
            EditEngine.addWatermark(
                input = ByteArrayInputStream(srcPdf),
                options = WatermarkOptions(text = "  ", imageBytes = null),
                output = ByteArrayOutputStream()
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            EditEngine.addWatermark(
                input = ByteArrayInputStream(srcPdf),
                options = WatermarkOptions(text = "OK", opacity = 1.5f),
                output = ByteArrayOutputStream()
            )
        }
    }

    @Test
    fun testAddPageNumbers_allAnchorsAndFormats_writesExpectedLabels() {
        val srcPdf = createSamplePdf(3)

        for (anchor in PageNumberAnchor.entries) {
            for (format in PageNumberFormat.entries) {
                val out = ByteArrayOutputStream()
                val count = EditEngine.addPageNumbers(
                    input = ByteArrayInputStream(srcPdf),
                    options = PageNumberOptions(
                        anchor = anchor,
                        startNumber = 1,
                        marginPts = 20f,
                        fontSize = 11f,
                        format = format,
                        pageRangeSpec = "all"
                    ),
                    output = out
                )
                assertEquals(3, count)

                PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
                    val stripper = PDFTextStripper()
                    stripper.startPage = 2
                    stripper.endPage = 2
                    val page2Text = stripper.getText(doc)
                    val expected = EditEngine.formatPageNumber(2, 3, format)
                    assertTrue("Expected '$expected' in page 2 text: $page2Text", page2Text.contains(expected))
                }
            }
        }
    }

    @Test
    fun testAddPageNumbers_customStartNumberAndRange() {
        val srcPdf = createSamplePdf(4)
        val out = ByteArrayOutputStream()

        val count = EditEngine.addPageNumbers(
            input = ByteArrayInputStream(srcPdf),
            options = PageNumberOptions(
                anchor = PageNumberAnchor.TOP_RIGHT,
                startNumber = 10,
                format = PageNumberFormat.PAGE_NUMBER_OF_TOTAL,
                pageRangeSpec = "2-3"
            ),
            output = out
        )

        assertEquals(2, count)
        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            val stripper = PDFTextStripper()
            stripper.startPage = 1
            stripper.endPage = 1
            assertFalse(stripper.getText(doc).contains("Page 10"))

            stripper.startPage = 2
            stripper.endPage = 2
            assertTrue(stripper.getText(doc).contains("Page 10 of 11"))

            stripper.startPage = 3
            stripper.endPage = 3
            assertTrue(stripper.getText(doc).contains("Page 11 of 11"))
        }
    }

    @Test
    fun testSignPdf_transparentPngSignature_embedsWithSMaskOnTargetPage() {
        val srcPdf = createSamplePdf(3)
        val sigPng = createPngBytes(180, 60, withAlpha = true)
        val out = ByteArrayOutputStream()

        val stamped = EditEngine.signPdf(
            input = ByteArrayInputStream(srcPdf),
            signatureImageBytes = sigPng,
            placement = SignaturePlacement(
                pageNumber = 2,
                xFraction = 0.55f,
                yFromTopFraction = 0.78f,
                widthFraction = 0.30f
            ),
            output = out
        )

        assertEquals(1, stamped)
        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            assertEquals(0, doc.getPage(0).resources.xObjectNames.count())
            assertEquals(0, doc.getPage(2).resources.xObjectNames.count())

            val p2Names = doc.getPage(1).resources.xObjectNames.toList()
            assertEquals(1, p2Names.size)
            val xObj = doc.getPage(1).resources.getXObject(p2Names.first()) as? PDImageXObject
            assertNotNull(xObj)
            assertEquals(180, xObj!!.width)
            assertEquals(60, xObj.height)
            assertNotNull("Expected alpha soft mask for transparent signature PNG", xObj.softMask)
        }
    }

    @Test
    fun testSignPdf_invalidPageOrEmptySignature_throws() {
        val srcPdf = createSamplePdf(2)
        val sigPng = createPngBytes(40, 20, withAlpha = true)

        assertThrows(IllegalArgumentException::class.java) {
            EditEngine.signPdf(
                input = ByteArrayInputStream(srcPdf),
                signatureImageBytes = ByteArray(0),
                placement = SignaturePlacement(pageNumber = 1),
                output = ByteArrayOutputStream()
            )
        }

        assertThrows(IllegalArgumentException::class.java) {
            EditEngine.signPdf(
                input = ByteArrayInputStream(srcPdf),
                signatureImageBytes = sigPng,
                placement = SignaturePlacement(pageNumber = 5),
                output = ByteArrayOutputStream()
            )
        }
    }

    @Test
    fun testSanitizeWinAnsi_normalizesSmartPunctuationAndSkipsSoftHyphen() {
        val raw = "It\u2019s \u201Cready\u201D\u00A0\u2014\u00AD\u2026 \u2022 OK \u4E2D"
        val sanitized = EditEngine.sanitizeWinAnsi(raw)
        assertEquals("It's \"ready\" -... * OK ?", sanitized)

        // Verify embedding sanitized watermark text into a PDF succeeds cleanly
        val srcPdf = createSamplePdf(1)
        val out = ByteArrayOutputStream()
        val count = EditEngine.addWatermark(
            input = ByteArrayInputStream(srcPdf),
            options = WatermarkOptions(text = raw, opacity = 0.5f, rotationDegrees = 0f),
            output = out
        )
        assertEquals(1, count)
        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            val extracted = PDFTextStripper().getText(doc)
            assertTrue("Actual extracted: [$extracted]", extracted.contains("It's \"ready\" -... * OK ?"))
        }
    }

    @Test
    fun testWatermarkPageNumbersAndSign_onRotatedPages_succeedsAndExtractsText() {
        val sigPng = createPngBytes(120, 40, withAlpha = true)
        for (rot in listOf(90, 180, 270)) {
            val srcPdf = createSamplePdf(1, initialRotation = rot)

            val wmOut = ByteArrayOutputStream()
            EditEngine.addWatermark(
                input = ByteArrayInputStream(srcPdf),
                options = WatermarkOptions(
                    text = "ROT_$rot",
                    position = WatermarkPosition.CENTER,
                    opacity = 0.4f,
                    rotationDegrees = 0f
                ),
                output = wmOut
            )

            val numOut = ByteArrayOutputStream()
            EditEngine.addPageNumbers(
                input = ByteArrayInputStream(wmOut.toByteArray()),
                options = PageNumberOptions(
                    anchor = PageNumberAnchor.BOTTOM_RIGHT,
                    format = PageNumberFormat.PAGE_NUMBER_OF_TOTAL
                ),
                output = numOut
            )

            val signedOut = ByteArrayOutputStream()
            EditEngine.signPdf(
                input = ByteArrayInputStream(numOut.toByteArray()),
                signatureImageBytes = sigPng,
                placement = SignaturePlacement(pageNumber = 1, xFraction = 0.5f, yFromTopFraction = 0.7f),
                output = signedOut
            )

            PDDocument.load(ByteArrayInputStream(signedOut.toByteArray())).use { doc ->
                assertEquals(rot, doc.getPage(0).rotation)
                assertEquals(1, doc.getPage(0).resources.xObjectNames.count())
                val text = PDFTextStripper().getText(doc)
                assertTrue("Expected watermark ROT_$rot in [$text]", text.contains("ROT_$rot"))
                assertTrue("Expected page number 'Page 1 of 1' in [$text]", text.contains("Page 1 of 1"))
            }
        }
    }

    @Test
    fun testCropPdfByBox_setsExactCropBoxOnSelectedPages() {
        val srcPdf = createSamplePdf(2, box = PDRectangle(600f, 800f))
        val out = ByteArrayOutputStream()
        val box = PDRectangle(50f, 100f, 300f, 500f)

        val count = EditEngine.cropPdfByBox(
            input = ByteArrayInputStream(srcPdf),
            cropBox = box,
            pageRangeSpec = "2",
            output = out
        )

        assertEquals(1, count)
        PDDocument.load(ByteArrayInputStream(out.toByteArray())).use { doc ->
            assertEquals(600f, doc.getPage(0).cropBox.width, 0.1f)
            assertEquals(50f, doc.getPage(1).cropBox.lowerLeftX, 0.1f)
            assertEquals(100f, doc.getPage(1).cropBox.lowerLeftY, 0.1f)
            assertEquals(300f, doc.getPage(1).cropBox.width, 0.1f)
            assertEquals(500f, doc.getPage(1).cropBox.height, 0.1f)
        }
    }
}
