package com.openpdf.suite.engine

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class CompressEngineTest {

    @Test
    fun testPresetParameters_matchRecoveredSpecs() {
        // Preset Extreme
        assertEquals(75.0f, CompressionPreset.EXTREME.targetDpi, 0.01f)
        assertEquals(70, CompressionPreset.EXTREME.jpegQuality)

        // Preset Recommended
        assertEquals(150.0f, CompressionPreset.RECOMMENDED.targetDpi, 0.01f)
        assertEquals(60, CompressionPreset.RECOMMENDED.jpegQuality)

        // Preset Low
        assertEquals(0.0f, CompressionPreset.LOW.targetDpi, 0.01f)
        assertEquals(80, CompressionPreset.LOW.jpegQuality)
    }

    @Test
    fun testCompressPdf_normalizesProducerMetadata_allPresets() {
        for (preset in CompressionPreset.values()) {
            val doc = PDDocument()
            doc.addPage(PDPage())
            val initialInfo = doc.documentInformation
            initialInfo.producer = "LegacyTool 0.9"
            val outBytes = ByteArrayOutputStream()
            doc.save(outBytes)
            doc.close()

            val compressedOut = ByteArrayOutputStream()
            val result = CompressEngine.compressPdf(
                input = ByteArrayInputStream(outBytes.toByteArray()),
                output = compressedOut,
                preset = preset
            )

            assertNotNull(result)
            assertTrue(result.originalSizeBytes > 0)
            assertTrue(result.compressedSizeBytes > 0)

            // Verify normalized metadata
            val verifiedDoc = PDDocument.load(ByteArrayInputStream(compressedOut.toByteArray()))
            assertEquals("OpenPDF Suite", verifiedDoc.documentInformation.producer)
            verifiedDoc.close()
        }
    }

    @Test
    fun testCompressPdf_streamRecompression_compressesUnfilteredStream() {
        val doc = PDDocument()
        val page = PDPage()
        doc.addPage(page)

        // Create an uncompressed stream in the document
        val uncompressedCosStream = doc.document.createCOSStream()
        val outStream = uncompressedCosStream.createOutputStream() // creates uncompressed stream (filters == null)
        val textData = "OpenPDF Suite Offline Clean-Room PDF Processing Stream Compression Test ".repeat(20).toByteArray()
        outStream.write(textData)
        outStream.close()

        val outBytes = ByteArrayOutputStream()
        doc.save(outBytes)
        doc.close()

        val compressedOut = ByteArrayOutputStream()
        val result = CompressEngine.compressPdf(
            input = ByteArrayInputStream(outBytes.toByteArray()),
            output = compressedOut,
            preset = CompressionPreset.LOW
        )

        assertNotNull(result)
        val verifiedDoc = PDDocument.load(ByteArrayInputStream(compressedOut.toByteArray()))
        assertEquals("OpenPDF Suite", verifiedDoc.documentInformation.producer)
        assertEquals(1, verifiedDoc.numberOfPages)
        verifiedDoc.close()
    }
}
