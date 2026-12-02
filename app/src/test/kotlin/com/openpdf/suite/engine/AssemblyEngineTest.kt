package com.openpdf.suite.engine

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class AssemblyEngineTest {

    private fun createSamplePdf(pageCount: Int): ByteArray {
        val doc = PDDocument()
        for (i in 0 until pageCount) {
            doc.addPage(PDPage())
        }
        val out = ByteArrayOutputStream()
        doc.save(out)
        doc.close()
        return out.toByteArray()
    }

    private fun createLabeledPdf(pageCount: Int): ByteArray {
        val doc = PDDocument()
        for (i in 1..pageCount) {
            val page = PDPage()
            doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 12f)
                cs.newLineAtOffset(72f, 700f)
                cs.showText("PAGE_$i")
                cs.endText()
            }
        }
        val out = ByteArrayOutputStream()
        doc.save(out)
        doc.close()
        return out.toByteArray()
    }

    private fun extractPageTexts(pdfBytes: ByteArray): List<String> {
        return PDDocument.load(ByteArrayInputStream(pdfBytes)).use { doc ->
            val stripper = PDFTextStripper()
            (1..doc.numberOfPages).map { p ->
                stripper.startPage = p
                stripper.endPage = p
                stripper.getText(doc).replace("\\s+".toRegex(), "")
            }
        }
    }

    @Test
    fun testMergePdfs_twoDocuments_combinesPageCount() {
        val pdf1 = createSamplePdf(2)
        val pdf2 = createSamplePdf(3)

        val mergedOut = ByteArrayOutputStream()
        AssemblyEngine.mergePdfs(
            inputs = listOf(ByteArrayInputStream(pdf1), ByteArrayInputStream(pdf2)),
            output = mergedOut
        )

        val mergedDoc = PDDocument.load(ByteArrayInputStream(mergedOut.toByteArray()))
        assertEquals(5, mergedDoc.numberOfPages)
        mergedDoc.close()
    }

    @Test
    fun testMergePdfs_threeDocuments_combinesPageCount() {
        val pdf1 = createSamplePdf(1)
        val pdf2 = createSamplePdf(2)
        val pdf3 = createSamplePdf(4)

        val mergedOut = ByteArrayOutputStream()
        AssemblyEngine.mergePdfs(
            inputs = listOf(
                ByteArrayInputStream(pdf1),
                ByteArrayInputStream(pdf2),
                ByteArrayInputStream(pdf3)
            ),
            output = mergedOut
        )

        val mergedDoc = PDDocument.load(ByteArrayInputStream(mergedOut.toByteArray()))
        assertEquals(7, mergedDoc.numberOfPages)
        mergedDoc.close()
    }

    @Test
    fun testMergePdfs_emptyInput_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.mergePdfs(emptyList(), ByteArrayOutputStream())
        }
    }

    @Test
    fun testSplitByRange_validRange_extractsExactPages() {
        val srcPdf = createSamplePdf(5)

        val splitOut = ByteArrayOutputStream()
        AssemblyEngine.splitByRange(
            input = ByteArrayInputStream(srcPdf),
            startPage = 2,
            endPage = 4,
            output = splitOut
        )

        val splitDoc = PDDocument.load(ByteArrayInputStream(splitOut.toByteArray()))
        assertEquals(3, splitDoc.numberOfPages)
        splitDoc.close()
    }

    @Test
    fun testSplitByRange_singlePage_extractsOnePage() {
        val srcPdf = createSamplePdf(4)

        val splitOut = ByteArrayOutputStream()
        AssemblyEngine.splitByRange(
            input = ByteArrayInputStream(srcPdf),
            startPage = 3,
            endPage = 3,
            output = splitOut
        )

        val splitDoc = PDDocument.load(ByteArrayInputStream(splitOut.toByteArray()))
        assertEquals(1, splitDoc.numberOfPages)
        splitDoc.close()
    }

    @Test
    fun testSplitByRange_outOfBounds_throwsIllegalArgumentException() {
        val srcPdf = createSamplePdf(3)

        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.splitByRange(ByteArrayInputStream(srcPdf), 0, 2, ByteArrayOutputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.splitByRange(ByteArrayInputStream(srcPdf), 1, 5, ByteArrayOutputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.splitByRange(ByteArrayInputStream(srcPdf), 3, 2, ByteArrayOutputStream())
        }
    }

    @Test
    fun testSplitByRange_encryptedPdfWithPassword_succeeds() {
        val srcPdf = createSamplePdf(4)
        val password = "splitSecretPassword"

        val encOut = ByteArrayOutputStream()
        SecurityEngine.protectPdf(
            input = ByteArrayInputStream(srcPdf),
            output = encOut,
            userPassword = password,
            ownerPassword = password
        )

        val splitOut = ByteArrayOutputStream()
        AssemblyEngine.splitByRange(
            input = ByteArrayInputStream(encOut.toByteArray()),
            startPage = 1,
            endPage = 2,
            output = splitOut,
            password = password
        )

        val splitDoc = PDDocument.load(ByteArrayInputStream(splitOut.toByteArray()))
        assertEquals(2, splitDoc.numberOfPages)
        splitDoc.close()
    }

    @Test
    fun testParsePageRangeSpec_multiRangesAndValidation() {
        assertEquals(listOf(1, 2, 3, 5, 7, 8, 9), AssemblyEngine.parsePageRangeSpec("1-3, 5, 7-9", 10))
        assertEquals(listOf(1, 2, 3, 4), AssemblyEngine.parsePageRangeSpec("all", 4, allowAllKeyword = true))

        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.parsePageRangeSpec("", 5, allowAllKeyword = false)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.parsePageRangeSpec("5-3", 6)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.parsePageRangeSpec("1,8", 5)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.parsePageRangeSpec("1,,3", 5)
        }
    }

    @Test
    fun testSplitByRanges_multiRange_preservesSelectedPagesInOrder() {
        val srcPdf = createLabeledPdf(9)
        val out = ByteArrayOutputStream()

        val count = AssemblyEngine.splitByRanges(
            input = ByteArrayInputStream(srcPdf),
            rangeSpec = "1-3,5,7-9",
            output = out
        )

        assertEquals(7, count)
        val texts = extractPageTexts(out.toByteArray())
        assertEquals(listOf("PAGE_1", "PAGE_2", "PAGE_3", "PAGE_5", "PAGE_7", "PAGE_8", "PAGE_9"), texts)
    }

    @Test
    fun testSplitByRangesAsZip_producesSeparatePdfsPerRange() {
        val srcPdf = createLabeledPdf(8)
        val zipOut = ByteArrayOutputStream()

        val parts = AssemblyEngine.splitByRangesAsZip(
            input = ByteArrayInputStream(srcPdf),
            rangeSpec = "1-3,5,7-8",
            zipOutput = zipOut
        )

        assertEquals(3, parts)
        val entries = readZipEntries(zipOut.toByteArray())
        assertEquals(3, entries.size)
        assertEquals(listOf("PAGE_1", "PAGE_2", "PAGE_3"), extractPageTexts(entries[0].second))
        assertEquals(listOf("PAGE_5"), extractPageTexts(entries[1].second))
        assertEquals(listOf("PAGE_7", "PAGE_8"), extractPageTexts(entries[2].second))
    }

    @Test
    fun testSplitByChunkSize_andAsZip_splitsCorrectly() {
        val srcPdf = createLabeledPdf(5)
        val zipOut = ByteArrayOutputStream()

        val chunks = AssemblyEngine.splitByChunkSizeAsZip(
            input = ByteArrayInputStream(srcPdf),
            chunkSize = 2,
            zipOutput = zipOut
        )

        assertEquals(3, chunks)
        val entries = readZipEntries(zipOut.toByteArray())
        assertEquals(3, entries.size)
        assertEquals(listOf("PAGE_1", "PAGE_2"), extractPageTexts(entries[0].second))
        assertEquals(listOf("PAGE_3", "PAGE_4"), extractPageTexts(entries[1].second))
        assertEquals(listOf("PAGE_5"), extractPageTexts(entries[2].second))

        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.splitByChunkSizeAsZip(ByteArrayInputStream(srcPdf), 0, ByteArrayOutputStream())
        }
    }

    @Test
    fun testExtractAllPages_andAsZip_extractsEveryPage() {
        val srcPdf = createLabeledPdf(4)
        val zipOut = ByteArrayOutputStream()

        val extracted = AssemblyEngine.extractAllPagesAsZip(
            input = ByteArrayInputStream(srcPdf),
            zipOutput = zipOut
        )

        assertEquals(4, extracted)
        val entries = readZipEntries(zipOut.toByteArray())
        assertEquals(4, entries.size)
        for (i in 1..4) {
            assertTrue(entries[i - 1].first.endsWith("_${i}.pdf"))
            assertEquals(listOf("PAGE_$i"), extractPageTexts(entries[i - 1].second))
        }
    }

    @Test
    fun testRemovePages_setAndRangeSpec_removesExactPages() {
        val srcPdf = createLabeledPdf(5)
        val out = ByteArrayOutputStream()

        val remaining = AssemblyEngine.removePages(
            input = ByteArrayInputStream(srcPdf),
            pagesToRemove = setOf(2, 4),
            output = out
        )

        assertEquals(3, remaining)
        assertEquals(listOf("PAGE_1", "PAGE_3", "PAGE_5"), extractPageTexts(out.toByteArray()))

        val out2 = ByteArrayOutputStream()
        val remaining2 = AssemblyEngine.removePages(
            input = ByteArrayInputStream(srcPdf),
            rangeSpec = "1-2,5",
            output = out2
        )
        assertEquals(2, remaining2)
        assertEquals(listOf("PAGE_3", "PAGE_4"), extractPageTexts(out2.toByteArray()))
    }

    @Test
    fun testRemovePages_invalidArguments_throws() {
        val srcPdf = createSamplePdf(3)

        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.removePages(ByteArrayInputStream(srcPdf), emptySet(), ByteArrayOutputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.removePages(ByteArrayInputStream(srcPdf), setOf(1, 2, 3), ByteArrayOutputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.removePages(ByteArrayInputStream(srcPdf), setOf(4), ByteArrayOutputStream())
        }
    }

    @Test
    fun testOrganizePdf_reordersRotatesAndDeletesPages() {
        val srcPdf = createLabeledPdf(4)
        val out = ByteArrayOutputStream()

        val specs = listOf(
            PageSpec(pageNumber = 4, rotationDegrees = 90),
            PageSpec(pageNumber = 1, rotationDegrees = 180),
            PageSpec(pageNumber = 2, rotationDegrees = -90)
        )
        val count = AssemblyEngine.organizePdf(
            input = ByteArrayInputStream(srcPdf),
            pageSpecs = specs,
            output = out
        )

        assertEquals(3, count)
        val outBytes = out.toByteArray()
        assertEquals(listOf("PAGE_4", "PAGE_1", "PAGE_2"), extractPageTexts(outBytes))

        PDDocument.load(ByteArrayInputStream(outBytes)).use { doc ->
            assertEquals(90, doc.getPage(0).rotation)
            assertEquals(180, doc.getPage(1).rotation)
            assertEquals(270, doc.getPage(2).rotation)
        }
    }

    @Test
    fun testOrganizePdf_invalidSpecs_throws() {
        val srcPdf = createSamplePdf(2)

        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.organizePdf(ByteArrayInputStream(srcPdf), emptyList(), ByteArrayOutputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.organizePdf(ByteArrayInputStream(srcPdf), listOf(PageSpec(3, 0)), ByteArrayOutputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssemblyEngine.organizePdf(ByteArrayInputStream(srcPdf), listOf(PageSpec(1, 45)), ByteArrayOutputStream())
        }
    }

    @Test
    fun testOrganizePdf_duplicatePagesWithDistinctRotations_staysIndependent() {
        val srcPdf = createLabeledPdf(2)
        val out = ByteArrayOutputStream()

        val specs = listOf(
            PageSpec(pageNumber = 1, rotationDegrees = 0),
            PageSpec(pageNumber = 1, rotationDegrees = 90),
            PageSpec(pageNumber = 1, rotationDegrees = 270)
        )
        val count = AssemblyEngine.organizePdf(
            input = ByteArrayInputStream(srcPdf),
            pageSpecs = specs,
            output = out
        )

        assertEquals(3, count)
        val outBytes = out.toByteArray()
        assertEquals(listOf("PAGE_1", "PAGE_1", "PAGE_1"), extractPageTexts(outBytes))
        PDDocument.load(ByteArrayInputStream(outBytes)).use { doc ->
            assertEquals(0, doc.getPage(0).rotation)
            assertEquals(90, doc.getPage(1).rotation)
            assertEquals(270, doc.getPage(2).rotation)
        }
    }

    @Test
    fun testSplitByRangesToSeparateOutputs_writesEachGroupSeparately() {
        val srcPdf = createLabeledPdf(6)
        val outputs = mutableListOf<Pair<List<Int>, ByteArrayOutputStream>>()

        val groupCount = AssemblyEngine.splitByRangesToSeparateOutputs(
            input = ByteArrayInputStream(srcPdf),
            rangeSpec = "1-2,4,5-6",
            outputFactory = { _, pages ->
                val baos = ByteArrayOutputStream()
                outputs.add(pages to baos)
                baos
            }
        )

        assertEquals(3, groupCount)
        assertEquals(listOf(1, 2), outputs[0].first)
        assertEquals(listOf("PAGE_1", "PAGE_2"), extractPageTexts(outputs[0].second.toByteArray()))
        assertEquals(listOf(4), outputs[1].first)
        assertEquals(listOf("PAGE_4"), extractPageTexts(outputs[1].second.toByteArray()))
        assertEquals(listOf(5, 6), outputs[2].first)
        assertEquals(listOf("PAGE_5", "PAGE_6"), extractPageTexts(outputs[2].second.toByteArray()))
    }

    private fun readZipEntries(zipBytes: ByteArray): List<Pair<String, ByteArray>> {
        val list = mutableListOf<Pair<String, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                list.add(Pair(entry.name, zis.readBytes()))
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return list
    }
}
