package com.openpdf.suite.engine

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class PageSpec(
    val pageNumber: Int,
    val rotationDegrees: Int = 0
)

object AssemblyEngine {

    /**
     * Merges multiple PDF InputStreams into a single output PDF document using PDFMergerUtility.
     */
    fun mergePdfs(inputs: List<InputStream>, output: OutputStream) {
        require(inputs.isNotEmpty()) { "Inputs list cannot be empty for merging." }

        val merger = PDFMergerUtility()
        for (input in inputs) {
            merger.addSource(input)
        }
        merger.destinationStream = output
        try {
            merger.mergeDocuments(MemoryUsageSetting.setupMainMemoryOnly())
        } catch (e: NoSuchMethodError) {
            merger.mergeDocuments()
        }
        output.flush()
    }

    /**
     * Extracts a page range [startPage..endPage] (1-indexed inclusive) from input into output PDF.
     * Optionally accepts password if document is encrypted.
     */
    fun splitByRange(
        input: InputStream,
        startPage: Int,
        endPage: Int,
        output: OutputStream,
        password: String = ""
    ) {
        val srcDoc = loadDocument(input, password)
        try {
            val totalPages = srcDoc.numberOfPages
            require(startPage in 1..totalPages) {
                "startPage $startPage is out of range (1..$totalPages)"
            }
            require(endPage in startPage..totalPages) {
                "endPage $endPage is out of range ($startPage..$totalPages)"
            }

            val outDoc = PDDocument()
            try {
                for (p in startPage..endPage) {
                    outDoc.importPage(srcDoc.getPage(p - 1))
                }
                outDoc.save(output)
                output.flush()
            } finally {
                outDoc.close()
            }
        } finally {
            srcDoc.close()
        }
    }

    /**
     * Parses a page range specification like "1-3,5,7-9" into ordered 1-indexed page numbers.
     * If [allowAllKeyword] is true and [rangeSpec] is blank or "all" (case-insensitive),
     * returns all pages `1..totalPages`.
     */
    fun parsePageRangeSpec(
        rangeSpec: String,
        totalPages: Int,
        allowAllKeyword: Boolean = false
    ): List<Int> {
        require(totalPages >= 1) { "Document must have at least 1 page." }
        val trimmed = rangeSpec.trim()
        if (allowAllKeyword && (trimmed.isEmpty() || trimmed.equals("all", ignoreCase = true))) {
            return (1..totalPages).toList()
        }
        require(trimmed.isNotEmpty()) { "Page range specification cannot be empty." }

        val groups = parseRangesGrouped(trimmed, totalPages)
        return groups.flatten()
    }

    /**
     * Parses comma-separated page range tokens (e.g. "1-3,5,7-9") into separate lists of
     * 1-indexed page numbers, preserving token order.
     */
    fun parseRangesGrouped(rangeSpec: String, totalPages: Int): List<List<Int>> {
        require(totalPages >= 1) { "Document must have at least 1 page." }
        val trimmed = rangeSpec.trim()
        require(trimmed.isNotEmpty()) { "Page range specification cannot be empty." }

        val tokens = trimmed.split(",").map { it.trim() }
        require(tokens.none { it.isEmpty() }) {
            "Malformed page range '$rangeSpec': empty segment."
        }

        val result = mutableListOf<List<Int>>()
        for (token in tokens) {
            if ("-" in token) {
                val parts = token.split("-")
                require(parts.size == 2) { "Malformed page range token '$token'." }
                val start = parts[0].trim().toIntOrNull()
                    ?: throw IllegalArgumentException("Invalid start page in '$token'.")
                val end = parts[1].trim().toIntOrNull()
                    ?: throw IllegalArgumentException("Invalid end page in '$token'.")
                require(start in 1..totalPages) {
                    "Page $start in '$token' is out of bounds (1..$totalPages)."
                }
                require(end in start..totalPages) {
                    "Range '$token' is invalid for document with $totalPages pages."
                }
                result.add((start..end).toList())
            } else {
                val page = token.toIntOrNull()
                    ?: throw IllegalArgumentException("Invalid page number '$token'.")
                require(page in 1..totalPages) {
                    "Page $page is out of bounds (1..$totalPages)."
                }
                result.add(listOf(page))
            }
        }
        return result
    }

    /**
     * Extracts custom page ranges (e.g. "1-3,5,7-9") into a single combined PDF.
     * Returns the number of pages written.
     */
    fun splitByRanges(
        input: InputStream,
        rangeSpec: String,
        output: OutputStream,
        password: String = ""
    ): Int {
        val srcDoc = loadDocument(input, password)
        try {
            val pages = parsePageRangeSpec(rangeSpec, srcDoc.numberOfPages, allowAllKeyword = false)
            val outDoc = PDDocument()
            try {
                for (p in pages) {
                    outDoc.importPage(srcDoc.getPage(p - 1))
                }
                outDoc.save(output)
                output.flush()
            } finally {
                outDoc.close()
            }
            return pages.size
        } finally {
            srcDoc.close()
        }
    }

    /**
     * Extracts each comma-separated range in [rangeSpec] into its own PDF stream provided by [outputFactory].
     * Returns the number of PDF files produced.
     */
    fun splitByRangesToSeparateOutputs(
        input: InputStream,
        rangeSpec: String,
        outputFactory: (partIndex: Int, pages: List<Int>) -> OutputStream,
        password: String = ""
    ): Int {
        val srcDoc = loadDocument(input, password)
        try {
            val groups = parseRangesGrouped(rangeSpec, srcDoc.numberOfPages)
            groups.forEachIndexed { index, pages ->
                val outDoc = PDDocument()
                try {
                    for (p in pages) {
                        outDoc.importPage(srcDoc.getPage(p - 1))
                    }
                    outputFactory(index, pages).use { outStream ->
                        outDoc.save(outStream)
                        outStream.flush()
                    }
                } finally {
                    outDoc.close()
                }
            }
            return groups.size
        } finally {
            srcDoc.close()
        }
    }

    /**
     * Splits each comma-separated range in [rangeSpec] into individual PDFs bundled inside a ZIP archive.
     * Returns the number of PDF entries written to the ZIP.
     */
    fun splitByRangesAsZip(
        input: InputStream,
        rangeSpec: String,
        zipOutput: OutputStream,
        baseName: String = "split",
        password: String = ""
    ): Int {
        val srcDoc = loadDocument(input, password)
        try {
            val groups = parseRangesGrouped(rangeSpec, srcDoc.numberOfPages)
            ZipOutputStream(zipOutput).use { zos ->
                groups.forEachIndexed { index, pages ->
                    val outDoc = PDDocument()
                    val pdfBytes = try {
                        for (p in pages) {
                            outDoc.importPage(srcDoc.getPage(p - 1))
                        }
                        val baos = ByteArrayOutputStream()
                        outDoc.save(baos)
                        baos.toByteArray()
                    } finally {
                        outDoc.close()
                    }
                    val label = if (pages.size == 1) {
                        "${baseName}_part${index + 1}_p${pages.first()}.pdf"
                    } else {
                        "${baseName}_part${index + 1}_p${pages.first()}-${pages.last()}.pdf"
                    }
                    zos.putNextEntry(ZipEntry(label))
                    zos.write(pdfBytes)
                    zos.closeEntry()
                }
                zos.finish()
            }
            zipOutput.flush()
            return groups.size
        } finally {
            srcDoc.close()
        }
    }

    /**
     * Splits the PDF into fixed-size chunks of [chunkSize] pages each.
     * Returns the number of chunks produced.
     */
    fun splitByChunkSize(
        input: InputStream,
        chunkSize: Int,
        outputFactory: (chunkIndex: Int, startPage: Int, endPage: Int) -> OutputStream,
        password: String = ""
    ): Int {
        require(chunkSize >= 1) { "chunkSize must be at least 1, was $chunkSize." }
        val srcDoc = loadDocument(input, password)
        try {
            val totalPages = srcDoc.numberOfPages
            require(totalPages >= 1) { "Source PDF has no pages." }

            var chunkIndex = 0
            var start = 1
            while (start <= totalPages) {
                val end = minOf(totalPages, start + chunkSize - 1)
                val outDoc = PDDocument()
                try {
                    for (p in start..end) {
                        outDoc.importPage(srcDoc.getPage(p - 1))
                    }
                    outputFactory(chunkIndex, start, end).use { outStream ->
                        outDoc.save(outStream)
                        outStream.flush()
                    }
                } finally {
                    outDoc.close()
                }
                chunkIndex++
                start = end + 1
            }
            return chunkIndex
        } finally {
            srcDoc.close()
        }
    }

    /**
     * Splits the PDF into fixed-size chunks of [chunkSize] pages and packages all chunks into a ZIP stream.
     * Returns the number of chunk PDFs written.
     */
    fun splitByChunkSizeAsZip(
        input: InputStream,
        chunkSize: Int,
        zipOutput: OutputStream,
        baseName: String = "chunk",
        password: String = ""
    ): Int {
        require(chunkSize >= 1) { "chunkSize must be at least 1, was $chunkSize." }
        val srcDoc = loadDocument(input, password)
        try {
            val totalPages = srcDoc.numberOfPages
            require(totalPages >= 1) { "Source PDF has no pages." }

            var chunkIndex = 0
            ZipOutputStream(zipOutput).use { zos ->
                var start = 1
                while (start <= totalPages) {
                    val end = minOf(totalPages, start + chunkSize - 1)
                    val outDoc = PDDocument()
                    val pdfBytes = try {
                        for (p in start..end) {
                            outDoc.importPage(srcDoc.getPage(p - 1))
                        }
                        val baos = ByteArrayOutputStream()
                        outDoc.save(baos)
                        baos.toByteArray()
                    } finally {
                        outDoc.close()
                    }
                    zos.putNextEntry(ZipEntry("${baseName}_${chunkIndex + 1}_p${start}-${end}.pdf"))
                    zos.write(pdfBytes)
                    zos.closeEntry()
                    chunkIndex++
                    start = end + 1
                }
                zos.finish()
            }
            zipOutput.flush()
            return chunkIndex
        } finally {
            srcDoc.close()
        }
    }

    /**
     * Extracts every page of the input PDF into individual single-page PDFs via [outputFactory].
     * Returns the total number of extracted pages.
     */
    fun extractAllPages(
        input: InputStream,
        outputFactory: (pageNumber: Int) -> OutputStream,
        password: String = ""
    ): Int {
        return splitByChunkSize(
            input = input,
            chunkSize = 1,
            outputFactory = { _, startPage, _ -> outputFactory(startPage) },
            password = password
        )
    }

    /**
     * Extracts every page of the input PDF into individual single-page PDFs bundled in a ZIP stream.
     * Returns the total number of extracted pages.
     */
    fun extractAllPagesAsZip(
        input: InputStream,
        zipOutput: OutputStream,
        baseName: String = "page",
        password: String = ""
    ): Int {
        val srcDoc = loadDocument(input, password)
        try {
            val totalPages = srcDoc.numberOfPages
            require(totalPages >= 1) { "Source PDF has no pages." }
            ZipOutputStream(zipOutput).use { zos ->
                for (p in 1..totalPages) {
                    val outDoc = PDDocument()
                    val pdfBytes = try {
                        outDoc.importPage(srcDoc.getPage(p - 1))
                        val baos = ByteArrayOutputStream()
                        outDoc.save(baos)
                        baos.toByteArray()
                    } finally {
                        outDoc.close()
                    }
                    zos.putNextEntry(ZipEntry("${baseName}_${p}.pdf"))
                    zos.write(pdfBytes)
                    zos.closeEntry()
                }
                zos.finish()
            }
            zipOutput.flush()
            return totalPages
        } finally {
            srcDoc.close()
        }
    }

    /**
     * Removes the specified 1-indexed pages from [input] and writes the remaining pages to [output].
     * Returns the number of pages in the resulting PDF.
     */
    fun removePages(
        input: InputStream,
        pagesToRemove: Set<Int>,
        output: OutputStream,
        password: String = ""
    ): Int {
        require(pagesToRemove.isNotEmpty()) { "pagesToRemove cannot be empty." }
        val srcDoc = loadDocument(input, password)
        try {
            return removePagesFromDoc(srcDoc, pagesToRemove, output)
        } finally {
            srcDoc.close()
        }
    }

    /**
     * Convenience overload accepting a range specification string (e.g. "2,4-6") of pages to remove.
     */
    fun removePages(
        input: InputStream,
        rangeSpec: String,
        output: OutputStream,
        password: String = ""
    ): Int {
        val srcDoc = loadDocument(input, password)
        try {
            val pages = parsePageRangeSpec(rangeSpec, srcDoc.numberOfPages, allowAllKeyword = false).toSet()
            return removePagesFromDoc(srcDoc, pages, output)
        } finally {
            srcDoc.close()
        }
    }

    private fun removePagesFromDoc(
        srcDoc: PDDocument,
        pagesToRemove: Set<Int>,
        output: OutputStream
    ): Int {
        require(pagesToRemove.isNotEmpty()) { "pagesToRemove cannot be empty." }
        val totalPages = srcDoc.numberOfPages
        for (p in pagesToRemove) {
            require(p in 1..totalPages) {
                "Page $p to remove is out of bounds (1..$totalPages)."
            }
        }
        require(pagesToRemove.size < totalPages) {
            "Cannot remove all $totalPages pages from the document."
        }

        val outDoc = PDDocument()
        var keptCount = 0
        try {
            for (p in 1..totalPages) {
                if (p !in pagesToRemove) {
                    outDoc.importPage(srcDoc.getPage(p - 1))
                    keptCount++
                }
            }
            outDoc.save(output)
            output.flush()
        } finally {
            outDoc.close()
        }
        return keptCount
    }

    /**
     * Rebuilds a PDF document according to [pageSpecs] (custom order, deletions, duplicates, and per-page rotation).
     * Returns the number of pages in the organized PDF.
     */
    fun organizePdf(
        input: InputStream,
        pageSpecs: List<PageSpec>,
        output: OutputStream,
        password: String = ""
    ): Int {
        require(pageSpecs.isNotEmpty()) { "pageSpecs cannot be empty; at least one page must remain." }
        val srcDoc = loadDocument(input, password)
        try {
            val totalPages = srcDoc.numberOfPages
            for (spec in pageSpecs) {
                require(spec.pageNumber in 1..totalPages) {
                    "Page ${spec.pageNumber} is out of bounds (1..$totalPages)."
                }
                require(spec.rotationDegrees % 90 == 0) {
                    "Rotation degrees must be a multiple of 90, was ${spec.rotationDegrees}."
                }
            }

            val outDoc = PDDocument()
            try {
                for (spec in pageSpecs) {
                    val imported = outDoc.importPage(srcDoc.getPage(spec.pageNumber - 1))
                    if (spec.rotationDegrees != 0) {
                        imported.rotation = normalizeRotation(imported.rotation + spec.rotationDegrees)
                    }
                }
                outDoc.save(output)
                output.flush()
            } finally {
                outDoc.close()
            }
            return pageSpecs.size
        } finally {
            srcDoc.close()
        }
    }

    internal fun normalizeRotation(degrees: Int): Int {
        val mod = degrees % 360
        return if (mod < 0) mod + 360 else mod
    }

    internal fun loadDocument(input: InputStream, password: String = ""): PDDocument {
        return if (password.isNotEmpty()) {
            PDDocument.load(input, password)
        } else {
            PDDocument.load(input)
        }
    }
}
