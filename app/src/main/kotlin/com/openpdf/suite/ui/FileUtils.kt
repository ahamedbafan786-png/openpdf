package com.openpdf.suite.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object FileUtils {
    fun getFileName(context: Context, uri: Uri): String {
        var name = "document.pdf"
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index != -1) {
                    name = it.getString(index) ?: name
                }
            }
        }
        return name
    }

    fun getFileSize(context: Context, uri: Uri): Long {
        var size = 0L
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val index = it.getColumnIndex(OpenableColumns.SIZE)
                if (index != -1) {
                    size = it.getLong(index)
                }
            }
        }
        if (size == 0L) {
            try {
                context.contentResolver.openInputStream(uri)?.use {
                    size = it.available().toLong()
                }
            } catch (_: Exception) {
                // ignore
            }
        }
        return size
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        var size = bytes.toDouble()
        var unitIndex = 0
        while (size >= 1024 && unitIndex < units.size - 1) {
            size /= 1024
            unitIndex++
        }
        return String.format(java.util.Locale.US, "%.1f %s", size, units[unitIndex])
    }

    fun copyUriToCache(context: Context, uri: Uri, targetName: String): File {
        val targetFile = File(context.cacheDir, targetName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(targetFile).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Unable to open URI stream.")
        return targetFile
    }

    fun getProviderUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.provider",
            file
        )
    }

    fun createTempImageFile(context: Context, prefix: String = "scan_capture"): File {
        return File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}.jpg")
    }

    fun shareFile(context: Context, file: File, mimeType: String, title: String = "Share File") {
        try {
            val uri = getProviderUri(context, file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, title))
        } catch (_: Exception) {
            // Log or ignore if no handler available
        }
    }

    fun openFile(context: Context, file: File, mimeType: String, title: String = "Open File") {
        try {
            val uri = getProviderUri(context, file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, title))
        } catch (_: Exception) {
            // Log or ignore if no handler available
        }
    }

    fun sharePdf(context: Context, file: File) = shareFile(context, file, "application/pdf", "Share PDF")

    fun openPdf(context: Context, file: File) = openFile(context, file, "application/pdf", "Open PDF")

    fun shareZip(context: Context, file: File) = shareFile(context, file, "application/zip", "Share ZIP Archive")

    fun shareImage(context: Context, file: File, mimeType: String = "image/png") =
        shareFile(context, file, mimeType, "Share Image")

    fun openImage(context: Context, file: File, mimeType: String = "image/png") =
        openFile(context, file, mimeType, "Open Image")

    fun bitmapToPngBytes(bitmap: Bitmap): ByteArray {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        return baos.toByteArray()
    }

    fun bitmapToJpegBytes(bitmap: Bitmap, quality: Int = 90): ByteArray {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(10, 100), baos)
        return baos.toByteArray()
    }

    /**
     * Reads image bytes from [uri], normalizes EXIF orientation so the image is upright,
     * and returns JPEG/PNG bytes suitable for PDF embedding.
     */
    fun readImageBytesUpright(context: Context, uri: Uri): ByteArray {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Unable to read image URI.")

        val orientation = try {
            rawBytes.inputStream().use { ins ->
                ExifInterface(ins).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }

        if (orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED
        ) {
            return rawBytes
        }

        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return rawBytes
        val matrix = exifMatrixForOrientation(orientation)
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        return try {
            val baos = ByteArrayOutputStream()
            val format = if (rotated.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            rotated.compress(format, 92, baos)
            baos.toByteArray()
        } finally {
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()
        }
    }

    /**
     * Normalizes a captured camera image [file] in-place if it carries a non-normal EXIF
     * orientation tag, so subsequent [BitmapFactory.decodeFile] calls render upright.
     */
    fun normalizeImageFileExif(file: File) {
        if (!file.exists() || file.length() <= 0L) return
        val orientation = try {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
        if (orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED
        ) {
            return
        }

        val decoded = decodeSampledBitmap(file, maxDimensionPx = 2800) ?: return
        val matrix = exifMatrixForOrientation(orientation)
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        try {
            FileOutputStream(file).use { fos ->
                rotated.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                fos.flush()
            }
        } finally {
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()
        }
    }

    /**
     * Decodes [file] downsampled via `inSampleSize` so neither width nor height exceeds
     * roughly [maxDimensionPx] (preserving memory on 12MP-48MP camera captures).
     */
    fun decodeSampledBitmap(file: File, maxDimensionPx: Int = 2400): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) {
            return BitmapFactory.decodeFile(file.absolutePath)
        }
        var sampleSize = 1
        while (origW / sampleSize > maxDimensionPx || origH / sampleSize > maxDimensionPx) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }

    private fun exifMatrixForOrientation(orientation: Int): Matrix {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
        }
        return matrix
    }

    /**
     * Renders a single 0-indexed page from [pdfFile] to a white-backed [Bitmap] using
     * Android [PdfRenderer] (falling back to PDFBox [PDFRenderer] if needed).
     */
    fun renderPdfPageBitmap(pdfFile: File, pageIndex: Int, targetWidthPx: Int = 800): Bitmap? {
        try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (pageIndex !in 0 until renderer.pageCount) return null
                    renderer.openPage(pageIndex).use { page ->
                        val ratio = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
                        val w = max(64, targetWidthPx)
                        val h = max(64, (w * ratio).roundToInt())
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        return bmp
                    }
                }
            }
        } catch (_: Throwable) {
            return try {
                pdfFile.inputStream().use { ins ->
                    PDDocument.load(ins).use { doc ->
                        if (pageIndex !in 0 until doc.numberOfPages) return null
                        val page = doc.getPage(pageIndex)
                        val box = page.cropBox ?: page.mediaBox
                        val ptsW = if (box != null && box.width > 0f) box.width else 612f
                        val scale = targetWidthPx.toFloat() / ptsW
                        PDFRenderer(doc).renderImage(pageIndex, min(4f, max(0.25f, scale)), ImageType.RGB)
                    }
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    /**
     * Renders thumbnails for all pages of [pdfFile] using Android [PdfRenderer].
     */
    fun renderAllPageThumbnails(pdfFile: File, thumbWidthPx: Int = 320): List<Bitmap> {
        val result = mutableListOf<Bitmap>()
        try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    for (i in 0 until renderer.pageCount) {
                        renderer.openPage(i).use { page ->
                            val ratio = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
                            val w = max(48, thumbWidthPx)
                            val h = max(48, (w * ratio).roundToInt())
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            result.add(bmp)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            // Fallback to PDFBox renderer if PdfRenderer cannot open the PDF
            try {
                pdfFile.inputStream().use { ins ->
                    PDDocument.load(ins).use { doc ->
                        val pdfRenderer = PDFRenderer(doc)
                        for (i in 0 until doc.numberOfPages) {
                            val page = doc.getPage(i)
                            val box = page.cropBox ?: page.mediaBox
                            val ptsW = if (box != null && box.width > 0f) box.width else 612f
                            val scale = (thumbWidthPx.toFloat() / ptsW).coerceIn(0.2f, 2f)
                            result.add(pdfRenderer.renderImage(i, scale, ImageType.RGB))
                        }
                    }
                }
            } catch (_: Throwable) {
                // return whatever succeeded
            }
        }
        return result
    }
}
