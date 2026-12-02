package com.openpdf.suite.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PdfPageSize(val label: String) {
    FIT("Fit to Image"),
    A4("A4"),
    LETTER("Letter")
}

enum class PageOrientation(val label: String) {
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape")
}

enum class ImageExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String
) {
    PNG("PNG (Lossless)", "png", "image/png"),
    JPEG("JPEG (Compact)", "jpg", "image/jpeg")
}

data class ImageToPdfOptions(
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val orientation: PageOrientation = PageOrientation.PORTRAIT,
    val marginPts: Float = 24f
)

data class ImageDrawRect(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
)

data class RenderedPageResult(
    val pageNumber: Int,
    val widthPx: Int,
    val heightPx: Int,
    val file: File
)

object ConvertEngine {

    /**
     * Converts a list of encoded image byte arrays (JPEG, PNG, etc.) into a multi-page PDF.
     * Returns the number of pages created.
     */
    fun imagesToPdf(
        imageBytesList: List<ByteArray>,
        options: ImageToPdfOptions = ImageToPdfOptions(),
        output: OutputStream
    ): Int {
        require(imageBytesList.isNotEmpty()) { "At least one image must be provided." }
        require(options.marginPts >= 0f) { "marginPts cannot be negative." }

        val doc = PDDocument()
        try {
            for (bytes in imageBytesList) {
                val pdImage = PdfImageSupport.createImageXObject(doc, bytes)
                val (pageRect, drawRect) = computePageSizeAndDrawRect(
                    imgWidth = max(1, pdImage.width),
                    imgHeight = max(1, pdImage.height),
                    options = options
                )
                val page = PDPage(pageRect)
                doc.addPage(page)

                PDPageContentStream(doc, page).use { cs ->
                    cs.drawImage(pdImage, drawRect.x, drawRect.y, drawRect.width, drawRect.height)
                }
            }
            doc.save(output)
            output.flush()
            return imageBytesList.size
        } finally {
            doc.close()
        }
    }

    /**
     * Computes target [PDRectangle] page dimensions and centered aspect-preserving [ImageDrawRect].
     */
    fun computePageSizeAndDrawRect(
        imgWidth: Int,
        imgHeight: Int,
        options: ImageToPdfOptions
    ): Pair<PDRectangle, ImageDrawRect> {
        val wPx = max(1, imgWidth).toFloat()
        val hPx = max(1, imgHeight).toFloat()
        val margin = options.marginPts.coerceAtLeast(0f)

        val pageRect: PDRectangle = when (options.pageSize) {
            PdfPageSize.FIT -> {
                val rawW = wPx + 2f * margin
                val rawH = hPx + 2f * margin
                PDRectangle(rawW, rawH)
            }
            PdfPageSize.A4 -> {
                val base = PDRectangle.A4
                orientRect(base.width, base.height, options.orientation)
            }
            PdfPageSize.LETTER -> {
                val base = PDRectangle.LETTER
                orientRect(base.width, base.height, options.orientation)
            }
        }

        val effectiveMarginX = min(margin, pageRect.width * 0.4f)
        val effectiveMarginY = min(margin, pageRect.height * 0.4f)
        val availW = max(1f, pageRect.width - 2f * effectiveMarginX)
        val availH = max(1f, pageRect.height - 2f * effectiveMarginY)

        val scale = min(availW / wPx, availH / hPx)
        val drawW = wPx * scale
        val drawH = hPx * scale
        val drawX = (pageRect.width - drawW) / 2f
        val drawY = (pageRect.height - drawH) / 2f

        return Pair(pageRect, ImageDrawRect(drawX, drawY, drawW, drawH))
    }

    private fun orientRect(w: Float, h: Float, orientation: PageOrientation): PDRectangle {
        val shortSide = min(w, h)
        val longSide = max(w, h)
        return when (orientation) {
            PageOrientation.PORTRAIT -> PDRectangle(shortSide, longSide)
            PageOrientation.LANDSCAPE -> PDRectangle(longSide, shortSide)
        }
    }

    /**
     * Computes pixel dimensions for rendering a PDF page of size [pageWidthPts] x [pageHeightPts]
     * at [dpi] (where 72 PDF points = 1 inch).
     */
    fun computePixelDimensionsForDpi(
        pageWidthPts: Float,
        pageHeightPts: Float,
        dpi: Int
    ): Pair<Int, Int> {
        require(dpi > 0) { "DPI must be positive, was $dpi." }
        require(pageWidthPts > 0f && pageHeightPts > 0f) {
            "Page dimensions must be positive."
        }
        val pxW = ((pageWidthPts / 72f) * dpi).roundToInt().coerceAtLeast(1)
        val pxH = ((pageHeightPts / 72f) * dpi).roundToInt().coerceAtLeast(1)
        return Pair(pxW, pxH)
    }

    /**
     * Renders all pages of [pdfFile] into [outputDir] as PNG or JPEG files at the requested [dpi],
     * streaming one page at a time using Android [PdfRenderer] first and falling back to
     * PDFBox [PDFRenderer] if needed so peak bitmap memory stays bounded to a single page.
     */
    fun renderPdfPagesToFiles(
        pdfFile: File,
        outputDir: File,
        dpi: Int = 150,
        format: ImageExportFormat = ImageExportFormat.PNG,
        jpegQuality: Int = 90,
        baseName: String = "page"
    ): List<RenderedPageResult> {
        require(dpi > 0) { "DPI must be positive." }
        if (!outputDir.exists()) {
            outputDir.mkdirs()
        }

        val results = mutableListOf<RenderedPageResult>()
        val compressFormat = when (format) {
            ImageExportFormat.PNG -> Bitmap.CompressFormat.PNG
            ImageExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
        }
        val clampedQuality = jpegQuality.coerceIn(10, 100)

        forEachRenderedPage(pdfFile = pdfFile, dpi = dpi) { pageNum, _, bitmap ->
            val outFile = File(outputDir, "${baseName}_${pageNum}.${format.extension}")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(compressFormat, clampedQuality, fos)
                fos.flush()
            }
            results.add(
                RenderedPageResult(
                    pageNumber = pageNum,
                    widthPx = bitmap.width,
                    heightPx = bitmap.height,
                    file = outFile
                )
            )
        }

        return results
    }

    /**
     * Streams rendered page [Bitmap]s one page at a time, recycling each bitmap immediately
     * after [onPage] returns. Tries Android's native [PdfRenderer] first and falls back to
     * PDFBox [PDFRenderer] if needed (e.g., encrypted PDFs or unsupported streams).
     */
    suspend fun forEachRenderedPageSuspend(
        pdfFile: File,
        dpi: Int = 150,
        password: String = "",
        onPage: suspend (pageNumber: Int, totalPages: Int, bitmap: Bitmap) -> Unit
    ) {
        require(dpi > 0) { "DPI must be positive." }

        var androidSuccess = false
        if (password.isEmpty()) {
            try {
                val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                try {
                    val total = renderer.pageCount
                    check(total > 0) { "PdfRenderer reported 0 pages." }
                    for (i in 0 until total) {
                        val bmp = renderAndroidPageBitmap(renderer, i, dpi)
                        try {
                            onPage(i + 1, total, bmp)
                        } finally {
                            if (!bmp.isRecycled) bmp.recycle()
                        }
                    }
                    androidSuccess = true
                } finally {
                    try { renderer.close() } catch (_: Throwable) {}
                    try { pfd.close() } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {
                androidSuccess = false
            }
        }

        if (!androidSuccess) {
            pdfFile.inputStream().use { ins ->
                val doc = AssemblyEngine.loadDocument(ins, password)
                try {
                    val pdfRenderer = PDFRenderer(doc)
                    val total = doc.numberOfPages
                    for (i in 0 until total) {
                        val bmp = pdfRenderer.renderImageWithDPI(i, dpi.toFloat(), ImageType.RGB)
                        try {
                            onPage(i + 1, total, bmp)
                        } finally {
                            if (bmp != null && !bmp.isRecycled) bmp.recycle()
                        }
                    }
                } finally {
                    doc.close()
                }
            }
        }
    }

    fun forEachRenderedPage(
        pdfFile: File,
        dpi: Int = 150,
        password: String = "",
        onPage: (pageNumber: Int, totalPages: Int, bitmap: Bitmap) -> Unit
    ) {
        require(dpi > 0) { "DPI must be positive." }

        var androidSuccess = false
        if (password.isEmpty()) {
            try {
                val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                try {
                    val total = renderer.pageCount
                    check(total > 0) { "PdfRenderer reported 0 pages." }
                    for (i in 0 until total) {
                        val bmp = renderAndroidPageBitmap(renderer, i, dpi)
                        try {
                            onPage(i + 1, total, bmp)
                        } finally {
                            if (!bmp.isRecycled) bmp.recycle()
                        }
                    }
                    androidSuccess = true
                } finally {
                    try { renderer.close() } catch (_: Throwable) {}
                    try { pfd.close() } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {
                androidSuccess = false
            }
        }

        if (!androidSuccess) {
            pdfFile.inputStream().use { ins ->
                val doc = AssemblyEngine.loadDocument(ins, password)
                try {
                    val pdfRenderer = PDFRenderer(doc)
                    val total = doc.numberOfPages
                    for (i in 0 until total) {
                        val bmp = pdfRenderer.renderImageWithDPI(i, dpi.toFloat(), ImageType.RGB)
                        try {
                            onPage(i + 1, total, bmp)
                        } finally {
                            if (bmp != null && !bmp.isRecycled) bmp.recycle()
                        }
                    }
                } finally {
                    doc.close()
                }
            }
        }
    }

    private fun renderAndroidPageBitmap(renderer: PdfRenderer, pageIndex: Int, dpi: Int): Bitmap {
        val page = renderer.openPage(pageIndex)
        try {
            val (wPx, hPx) = computePixelDimensionsForDpi(
                page.width.toFloat(),
                page.height.toFloat(),
                dpi
            )
            // Clamp maximum dimension to avoid OOM on giant pages
            val maxDim = 4096
            val scale = min(1f, min(maxDim.toFloat() / wPx, maxDim.toFloat() / hPx))
            val finalW = max(1, (wPx * scale).roundToInt())
            val finalH = max(1, (hPx * scale).roundToInt())

            val bmp = Bitmap.createBitmap(finalW, finalH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        } finally {
            page.close()
        }
    }

    /**
     * Renders a PDF file using Android's native [PdfRenderer] onto white-backed ARGB_8888 Bitmaps.
     */
    fun renderWithAndroidPdfRenderer(pdfFile: File, dpi: Int = 150): List<Bitmap> {
        val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        val bitmaps = mutableListOf<Bitmap>()
        try {
            check(renderer.pageCount > 0) { "PdfRenderer reported 0 pages." }
            for (i in 0 until renderer.pageCount) {
                bitmaps.add(renderAndroidPageBitmap(renderer, i, dpi))
            }
            return bitmaps
        } catch (t: Throwable) {
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            throw t
        } finally {
            renderer.close()
            pfd.close()
        }
    }

    /**
     * Fallback renderer using PDFBox [PDFRenderer].
     */
    fun renderWithPdfBox(
        input: InputStream,
        dpi: Int = 150,
        password: String = ""
    ): List<Bitmap> {
        val doc = AssemblyEngine.loadDocument(input, password)
        val bitmaps = mutableListOf<Bitmap>()
        try {
            val renderer = PDFRenderer(doc)
            for (i in 0 until doc.numberOfPages) {
                bitmaps.add(renderer.renderImageWithDPI(i, dpi.toFloat(), ImageType.RGB))
            }
            return bitmaps
        } catch (t: Throwable) {
            bitmaps.forEach { if (!it.isRecycled) it.recycle() }
            throw t
        } finally {
            doc.close()
        }
    }

    /**
     * Packages multiple existing [files] into a ZIP stream. Returns the number of entries written.
     */
    fun packageFilesAsZip(files: List<File>, zipOutput: OutputStream): Int {
        require(files.isNotEmpty()) { "Files list cannot be empty for ZIP packaging." }
        ZipOutputStream(zipOutput).use { zos ->
            for (file in files) {
                zos.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
            zos.finish()
        }
        zipOutput.flush()
        return files.size
    }

    /**
     * Packages in-memory named byte arrays into a ZIP stream. Returns the number of entries written.
     */
    fun packageByteEntriesAsZip(entries: List<Pair<String, ByteArray>>, zipOutput: OutputStream): Int {
        require(entries.isNotEmpty()) { "Entries list cannot be empty for ZIP packaging." }
        ZipOutputStream(zipOutput).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
            zos.finish()
        }
        zipOutput.flush()
        return entries.size
    }

    /**
     * Builds a 20-float Android ColorMatrix array for scan brightness/contrast/grayscale cleanup.
     * - [brightness] in `-100f..100f` (0f = neutral)
     * - [contrast] in `0.5f..3.0f` (1f = neutral)
     * - [grayscale] converts to luminance grayscale when true
     */
    fun buildScanEnhanceColorMatrixArray(
        brightness: Float = 0f,
        contrast: Float = 1f,
        grayscale: Boolean = false
    ): FloatArray {
        val c = contrast.coerceIn(0.2f, 4.0f)
        val b = brightness.coerceIn(-255f, 255f)
        val translate = (-0.5f * c + 0.5f) * 255f + b

        return if (grayscale) {
            val lr = 0.299f * c
            val lg = 0.587f * c
            val lb = 0.114f * c
            floatArrayOf(
                lr, lg, lb, 0f, translate,
                lr, lg, lb, 0f, translate,
                lr, lg, lb, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        } else {
            floatArrayOf(
                c, 0f, 0f, 0f, translate,
                0f, c, 0f, 0f, translate,
                0f, 0f, c, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        }
    }

    /**
     * Crops (optional) and applies brightness/contrast/grayscale cleanup to a scanned [Bitmap].
     */
    fun enhanceScannedBitmap(
        source: Bitmap,
        brightness: Float = 10f,
        contrast: Float = 1.25f,
        grayscale: Boolean = false,
        cropMargins: CropMargins? = null
    ): Bitmap {
        val cropLeft = if (cropMargins != null) (source.width * cropMargins.leftFraction).roundToInt() else 0
        val cropTop = if (cropMargins != null) (source.height * cropMargins.topFraction).roundToInt() else 0
        val cropRight = if (cropMargins != null) (source.width * cropMargins.rightFraction).roundToInt() else 0
        val cropBottom = if (cropMargins != null) (source.height * cropMargins.bottomFraction).roundToInt() else 0

        val outW = max(1, source.width - cropLeft - cropRight)
        val outH = max(1, source.height - cropTop - cropBottom)

        val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            val matrix = ColorMatrix(buildScanEnhanceColorMatrixArray(brightness, contrast, grayscale))
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        val srcRect = android.graphics.Rect(cropLeft, cropTop, cropLeft + outW, cropTop + outH)
        val dstRect = android.graphics.Rect(0, 0, outW, outH)
        canvas.drawBitmap(source, srcRect, dstRect, paint)
        return result
    }
}
