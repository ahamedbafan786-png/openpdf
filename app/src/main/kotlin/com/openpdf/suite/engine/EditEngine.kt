package com.openpdf.suite.engine

import android.graphics.Bitmap
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.font.encoding.WinAnsiEncoding
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.max

enum class WatermarkPosition(val label: String) {
    TOP_LEFT("Top Left"),
    TOP_CENTER("Top Center"),
    TOP_RIGHT("Top Right"),
    CENTER_LEFT("Center Left"),
    CENTER("Center"),
    CENTER_RIGHT("Center Right"),
    BOTTOM_LEFT("Bottom Left"),
    BOTTOM_CENTER("Bottom Center"),
    BOTTOM_RIGHT("Bottom Right")
}

enum class WatermarkLayer(val label: String) {
    OVER_CONTENT("Over Content"),
    UNDER_CONTENT("Under Content")
}

enum class PageNumberAnchor(val label: String) {
    TOP_LEFT("Top Left"),
    TOP_CENTER("Top Center"),
    TOP_RIGHT("Top Right"),
    BOTTOM_LEFT("Bottom Left"),
    BOTTOM_CENTER("Bottom Center"),
    BOTTOM_RIGHT("Bottom Right")
}

enum class PageNumberFormat(val label: String, val example: String) {
    NUMBER_ONLY("Number only", "1"),
    NUMBER_SLASH_TOTAL("N / Total", "1 / 5"),
    PAGE_NUMBER_OF_TOTAL("Page N of Total", "Page 1 of 5")
}

data class CropMargins(
    val leftFraction: Float = 0f,
    val topFraction: Float = 0f,
    val rightFraction: Float = 0f,
    val bottomFraction: Float = 0f
) {
    init {
        require(leftFraction in 0f..0.95f) { "leftFraction must be in 0..0.95" }
        require(topFraction in 0f..0.95f) { "topFraction must be in 0..0.95" }
        require(rightFraction in 0f..0.95f) { "rightFraction must be in 0..0.95" }
        require(bottomFraction in 0f..0.95f) { "bottomFraction must be in 0..0.95" }
        require(leftFraction + rightFraction < 0.98f) {
            "Combined horizontal crop margins must be less than 0.98."
        }
        require(topFraction + bottomFraction < 0.98f) {
            "Combined vertical crop margins must be less than 0.98."
        }
    }
}

data class WatermarkOptions(
    val text: String? = null,
    val imageBytes: ByteArray? = null,
    val fontSize: Float = 42f,
    val red: Int = 128,
    val green: Int = 128,
    val blue: Int = 128,
    val opacity: Float = 0.35f,
    val rotationDegrees: Float = 45f,
    val position: WatermarkPosition = WatermarkPosition.CENTER,
    val layer: WatermarkLayer = WatermarkLayer.OVER_CONTENT,
    val pageRangeSpec: String = "all",
    val imageWidthFraction: Float = 0.35f,
    val marginPts: Float = 36f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WatermarkOptions) return false
        return text == other.text &&
            (imageBytes contentEquals other.imageBytes) &&
            fontSize == other.fontSize &&
            red == other.red &&
            green == other.green &&
            blue == other.blue &&
            opacity == other.opacity &&
            rotationDegrees == other.rotationDegrees &&
            position == other.position &&
            layer == other.layer &&
            pageRangeSpec == other.pageRangeSpec &&
            imageWidthFraction == other.imageWidthFraction &&
            marginPts == other.marginPts
    }

    override fun hashCode(): Int {
        var result = text?.hashCode() ?: 0
        result = 31 * result + (imageBytes?.contentHashCode() ?: 0)
        result = 31 * result + fontSize.hashCode()
        result = 31 * result + opacity.hashCode()
        result = 31 * result + rotationDegrees.hashCode()
        result = 31 * result + position.hashCode()
        result = 31 * result + layer.hashCode()
        result = 31 * result + pageRangeSpec.hashCode()
        return result
    }
}

data class PageNumberOptions(
    val anchor: PageNumberAnchor = PageNumberAnchor.BOTTOM_CENTER,
    val startNumber: Int = 1,
    val marginPts: Float = 24f,
    val fontSize: Float = 11f,
    val format: PageNumberFormat = PageNumberFormat.PAGE_NUMBER_OF_TOTAL,
    val pageRangeSpec: String = "all"
)

data class SignaturePlacement(
    val pageNumber: Int = 1,
    val xFraction: Float = 0.60f,
    val yFromTopFraction: Float = 0.78f,
    val widthFraction: Float = 0.28f
)

object EditEngine {

    /**
     * Rotates pages matching [pageRangeSpec] ("all" or "1,3-5") by [angleDegrees] (multiple of 90).
     * Returns the number of pages rotated.
     */
    fun rotatePdf(
        input: InputStream,
        angleDegrees: Int,
        pageRangeSpec: String = "all",
        output: OutputStream,
        password: String = ""
    ): Int {
        require(angleDegrees % 90 == 0) {
            "Rotation angle must be a multiple of 90 degrees, was $angleDegrees."
        }
        val doc = AssemblyEngine.loadDocument(input, password)
        try {
            val totalPages = doc.numberOfPages
            val targetPages = AssemblyEngine.parsePageRangeSpec(
                rangeSpec = pageRangeSpec,
                totalPages = totalPages,
                allowAllKeyword = true
            ).toSet()

            for (pageNum in targetPages) {
                val page = doc.getPage(pageNum - 1)
                page.rotation = AssemblyEngine.normalizeRotation(page.rotation + angleDegrees)
            }
            doc.save(output)
            output.flush()
            return targetPages.size
        } finally {
            doc.close()
        }
    }

    /**
     * Crops pages matching [pageRangeSpec] using normalized visual [CropMargins] mapped accurately
     * through each page's rotation onto `PDPage.cropBox`.
     * Returns the number of pages cropped.
     */
    fun cropPdf(
        input: InputStream,
        margins: CropMargins,
        pageRangeSpec: String = "all",
        output: OutputStream,
        password: String = ""
    ): Int {
        val doc = AssemblyEngine.loadDocument(input, password)
        try {
            val totalPages = doc.numberOfPages
            val targetPages = AssemblyEngine.parsePageRangeSpec(
                rangeSpec = pageRangeSpec,
                totalPages = totalPages,
                allowAllKeyword = true
            ).toSet()

            for (pageNum in targetPages) {
                val page = doc.getPage(pageNum - 1)
                val baseBox = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
                val newBox = computeCroppedBox(baseBox, page.rotation, margins)
                page.cropBox = newBox
            }
            doc.save(output)
            output.flush()
            return targetPages.size
        } finally {
            doc.close()
        }
    }

    /**
     * Crops pages matching [pageRangeSpec] to an explicit PDF-coordinate [PDRectangle] cropBox.
     */
    fun cropPdfByBox(
        input: InputStream,
        cropBox: PDRectangle,
        pageRangeSpec: String = "all",
        output: OutputStream,
        password: String = ""
    ): Int {
        require(cropBox.width > 0f && cropBox.height > 0f) {
            "Crop box must have positive width and height."
        }
        val doc = AssemblyEngine.loadDocument(input, password)
        try {
            val targetPages = AssemblyEngine.parsePageRangeSpec(
                rangeSpec = pageRangeSpec,
                totalPages = doc.numberOfPages,
                allowAllKeyword = true
            ).toSet()

            for (pageNum in targetPages) {
                val page = doc.getPage(pageNum - 1)
                page.cropBox = PDRectangle(
                    cropBox.lowerLeftX,
                    cropBox.lowerLeftY,
                    cropBox.width,
                    cropBox.height
                )
            }
            doc.save(output)
            output.flush()
            return targetPages.size
        } finally {
            doc.close()
        }
    }

    /**
     * Maps visual crop margins (left, top, right, bottom fractions of displayed page) into PDF
     * unrotated `cropBox` coordinates taking `pageRotation` (0, 90, 180, 270) into account.
     */
    fun computeCroppedBox(
        baseBox: PDRectangle,
        pageRotation: Int,
        margins: CropMargins
    ): PDRectangle {
        val llx = baseBox.lowerLeftX
        val lly = baseBox.lowerLeftY
        val urx = baseBox.upperRightX
        val ury = baseBox.upperRightY
        val w = baseBox.width
        val h = baseBox.height

        val rot = AssemblyEngine.normalizeRotation(pageRotation)
        var newLlx = llx
        var newLly = lly
        var newUrx = urx
        var newUry = ury

        when (rot) {
            0 -> {
                newLlx = llx + margins.leftFraction * w
                newUrx = urx - margins.rightFraction * w
                newLly = lly + margins.bottomFraction * h
                newUry = ury - margins.topFraction * h
            }
            90 -> {
                newLly = lly + margins.leftFraction * h
                newUry = ury - margins.rightFraction * h
                newLlx = llx + margins.topFraction * w
                newUrx = urx - margins.bottomFraction * w
            }
            180 -> {
                newUrx = urx - margins.leftFraction * w
                newLlx = llx + margins.rightFraction * w
                newLly = lly + margins.topFraction * h
                newUry = ury - margins.bottomFraction * h
            }
            270 -> {
                newUry = ury - margins.leftFraction * h
                newLly = lly + margins.rightFraction * h
                newUrx = urx - margins.topFraction * w
                newLlx = llx + margins.bottomFraction * w
            }
        }

        val finalWidth = max(1f, newUrx - newLlx)
        val finalHeight = max(1f, newUry - newLly)
        return PDRectangle(newLlx, newLly, finalWidth, finalHeight)
    }

    /**
     * Adds a text or image watermark onto pages matching [WatermarkOptions.pageRangeSpec].
     * Supports 9-grid positions, opacity [0.0..1.0], rotation, font size, and OVER/UNDER layer.
     */
    fun addWatermark(
        input: InputStream,
        options: WatermarkOptions,
        output: OutputStream,
        password: String = ""
    ): Int {
        val hasText = !options.text.isNullOrBlank()
        val hasImage = options.imageBytes != null && options.imageBytes.isNotEmpty()
        require(hasText || hasImage) {
            "Watermark must specify either non-blank text or non-empty imageBytes."
        }
        require(options.opacity in 0.0f..1.0f) {
            "Watermark opacity must be in 0.0..1.0, was ${options.opacity}."
        }
        if (hasText) {
            require(options.fontSize > 0f) { "fontSize must be > 0, was ${options.fontSize}." }
        }

        val doc = AssemblyEngine.loadDocument(input, password)
        try {
            val targetPages = AssemblyEngine.parsePageRangeSpec(
                rangeSpec = options.pageRangeSpec,
                totalPages = doc.numberOfPages,
                allowAllKeyword = true
            ).toSet()

            val imageBytes = options.imageBytes
            val pdImage: PDImageXObject? = if (imageBytes != null && imageBytes.isNotEmpty()) {
                PdfImageSupport.createImageXObject(doc, imageBytes)
            } else {
                null
            }

            val appendMode = when (options.layer) {
                WatermarkLayer.OVER_CONTENT -> PDPageContentStream.AppendMode.APPEND
                WatermarkLayer.UNDER_CONTENT -> PDPageContentStream.AppendMode.PREPEND
            }

            val gs = PDExtendedGraphicsState().apply {
                nonStrokingAlphaConstant = options.opacity.coerceIn(0f, 1f)
                strokingAlphaConstant = options.opacity.coerceIn(0f, 1f)
            }

            val font = PDType1Font.HELVETICA_BOLD
            val sanitizedText = options.text?.let { sanitizeWinAnsi(it.trim()) }.orEmpty()

            for (pageNum in targetPages) {
                val page = doc.getPage(pageNum - 1)
                val (visW, visH, visMatrix) = computeVisualPageTransform(page)

                PDPageContentStream(doc, page, appendMode, true, true).use { cs ->
                    cs.saveGraphicsState()
                    cs.transform(visMatrix)
                    cs.setGraphicsStateParameters(gs)

                    val (cx, cy) = computeGridAnchor(
                        visW = visW,
                        visH = visH,
                        position = options.position,
                        marginPts = options.marginPts
                    )

                    if (pdImage != null) {
                        val drawW = (visW * options.imageWidthFraction.coerceIn(0.05f, 0.95f))
                        val aspect = if (pdImage.width > 0) {
                            pdImage.height.toFloat() / pdImage.width.toFloat()
                        } else 1f
                        val drawH = drawW * aspect

                        val rad = Math.toRadians(options.rotationDegrees.toDouble())
                        val transform = Matrix.getTranslateInstance(cx, cy)
                        transform.concatenate(Matrix.getRotateInstance(rad, 0f, 0f))
                        cs.transform(transform)
                        cs.drawImage(pdImage, -drawW / 2f, -drawH / 2f, drawW, drawH)
                    } else {
                        val textWidth = measureTextWidth(font, sanitizedText, options.fontSize)
                        val textHeight = options.fontSize * 0.72f
                        val rad = Math.toRadians(options.rotationDegrees.toDouble())

                        val textMatrix = Matrix.getTranslateInstance(cx, cy)
                        textMatrix.concatenate(Matrix.getRotateInstance(rad, 0f, 0f))
                        textMatrix.concatenate(Matrix.getTranslateInstance(-textWidth / 2f, -textHeight / 2f))

                        cs.beginText()
                        cs.setFont(font, options.fontSize)
                        cs.setNonStrokingColor(
                            options.red.coerceIn(0, 255) / 255f,
                            options.green.coerceIn(0, 255) / 255f,
                            options.blue.coerceIn(0, 255) / 255f
                        )
                        cs.setTextMatrix(textMatrix)
                        cs.showText(sanitizedText)
                        cs.endText()
                    }

                    cs.restoreGraphicsState()
                }
            }

            doc.save(output)
            output.flush()
            return targetPages.size
        } finally {
            doc.close()
        }
    }

    /**
     * Adds page numbers to pages matching [PageNumberOptions.pageRangeSpec] at one of the
     * 6 header/footer anchors using the selected format template.
     */
    fun addPageNumbers(
        input: InputStream,
        options: PageNumberOptions,
        output: OutputStream,
        password: String = ""
    ): Int {
        require(options.fontSize > 0f) { "fontSize must be > 0." }
        require(options.marginPts >= 0f) { "marginPts must be >= 0." }
        require(options.startNumber >= 0) { "startNumber must be >= 0." }

        val doc = AssemblyEngine.loadDocument(input, password)
        try {
            val totalPages = doc.numberOfPages
            val targetPages = AssemblyEngine.parsePageRangeSpec(
                rangeSpec = options.pageRangeSpec,
                totalPages = totalPages,
                allowAllKeyword = true
            ).distinct().sorted()

            val font = PDType1Font.HELVETICA
            val displayTotal = max(totalPages, options.startNumber + targetPages.size - 1)

            targetPages.forEachIndexed { idx, pageNum ->
                val page = doc.getPage(pageNum - 1)
                val (visW, visH, visMatrix) = computeVisualPageTransform(page)
                val displayNumber = options.startNumber + idx
                val label = formatPageNumber(displayNumber, displayTotal, options.format)
                val textWidth = measureTextWidth(font, label, options.fontSize)
                val margin = options.marginPts.coerceAtMost(minOf(visW, visH) * 0.4f)

                val x = when (options.anchor) {
                    PageNumberAnchor.TOP_LEFT, PageNumberAnchor.BOTTOM_LEFT -> margin
                    PageNumberAnchor.TOP_CENTER, PageNumberAnchor.BOTTOM_CENTER -> (visW - textWidth) / 2f
                    PageNumberAnchor.TOP_RIGHT, PageNumberAnchor.BOTTOM_RIGHT -> max(margin, visW - margin - textWidth)
                }

                val y = when (options.anchor) {
                    PageNumberAnchor.TOP_LEFT, PageNumberAnchor.TOP_CENTER, PageNumberAnchor.TOP_RIGHT ->
                        max(margin, visH - margin - options.fontSize * 0.75f)
                    PageNumberAnchor.BOTTOM_LEFT, PageNumberAnchor.BOTTOM_CENTER, PageNumberAnchor.BOTTOM_RIGHT ->
                        margin
                }

                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.saveGraphicsState()
                    cs.transform(visMatrix)
                    cs.beginText()
                    cs.setFont(font, options.fontSize)
                    cs.setNonStrokingColor(40f / 255f, 40f / 255f, 40f / 255f)
                    cs.newLineAtOffset(x, y)
                    cs.showText(label)
                    cs.endText()
                    cs.restoreGraphicsState()
                }
            }

            doc.save(output)
            output.flush()
            return targetPages.size
        } finally {
            doc.close()
        }
    }

    fun formatPageNumber(current: Int, total: Int, format: PageNumberFormat): String {
        return when (format) {
            PageNumberFormat.NUMBER_ONLY -> "$current"
            PageNumberFormat.NUMBER_SLASH_TOTAL -> "$current / $total"
            PageNumberFormat.PAGE_NUMBER_OF_TOTAL -> "Page $current of $total"
        }
    }

    /**
     * Stamps a transparent PNG/JPEG signature image onto [SignaturePlacement.pageNumber].
     */
    fun signPdf(
        input: InputStream,
        signatureImageBytes: ByteArray,
        placement: SignaturePlacement,
        output: OutputStream,
        password: String = ""
    ): Int {
        require(signatureImageBytes.isNotEmpty()) { "Signature image bytes cannot be empty." }
        val doc = AssemblyEngine.loadDocument(input, password)
        try {
            val pdImage = PdfImageSupport.createImageXObject(doc, signatureImageBytes)
            stampSignatureXObject(doc, pdImage, placement)
            doc.save(output)
            output.flush()
            return 1
        } finally {
            doc.close()
        }
    }

    /**
     * Stamps an Android [Bitmap] signature (preserving alpha transparency via [LosslessFactory])
     * onto [SignaturePlacement.pageNumber].
     */
    fun signPdf(
        input: InputStream,
        signatureBitmap: Bitmap,
        placement: SignaturePlacement,
        output: OutputStream,
        password: String = ""
    ): Int {
        val doc = AssemblyEngine.loadDocument(input, password)
        try {
            val pdImage = LosslessFactory.createFromImage(doc, signatureBitmap)
            stampSignatureXObject(doc, pdImage, placement)
            doc.save(output)
            output.flush()
            return 1
        } finally {
            doc.close()
        }
    }

    private fun stampSignatureXObject(
        doc: PDDocument,
        pdImage: PDImageXObject,
        placement: SignaturePlacement
    ) {
        val totalPages = doc.numberOfPages
        require(placement.pageNumber in 1..totalPages) {
            "Signature pageNumber ${placement.pageNumber} is out of bounds (1..$totalPages)."
        }
        require(placement.widthFraction in 0.02f..1.0f) {
            "Signature widthFraction must be in 0.02..1.0, was ${placement.widthFraction}."
        }

        val page = doc.getPage(placement.pageNumber - 1)
        val (visW, visH, visMatrix) = computeVisualPageTransform(page)

        val drawW = visW * placement.widthFraction
        val aspect = if (pdImage.width > 0) pdImage.height.toFloat() / pdImage.width.toFloat() else 0.4f
        val drawH = drawW * aspect

        val maxX = max(0f, visW - drawW)
        val maxY = max(0f, visH - drawH)
        val drawX = (placement.xFraction.coerceIn(0f, 1f) * visW).coerceIn(0f, maxX)
        // Convert top-down yFromTopFraction to bottom-up visual Y
        val topY = placement.yFromTopFraction.coerceIn(0f, 1f) * visH
        val drawY = (visH - topY - drawH).coerceIn(0f, maxY)

        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.saveGraphicsState()
            cs.transform(visMatrix)
            cs.drawImage(pdImage, drawX, drawY, drawW, drawH)
            cs.restoreGraphicsState()
        }
    }

    /**
     * Computes `(visualWidth, visualHeight, visualToPdfMatrix)` mapping upright visual coordinates
     * `[0..visW] x [0..visH]` (bottom-left origin) into the page's unrotated PDF `cropBox`.
     */
    internal fun computeVisualPageTransform(page: PDPage): Triple<Float, Float, Matrix> {
        val box = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
        val llx = box.lowerLeftX
        val lly = box.lowerLeftY
        val urx = box.upperRightX
        val ury = box.upperRightY
        val w = box.width
        val h = box.height

        return when (AssemblyEngine.normalizeRotation(page.rotation)) {
            90 -> Triple(h, w, Matrix(0f, 1f, -1f, 0f, urx, lly))
            180 -> Triple(w, h, Matrix(-1f, 0f, 0f, -1f, urx, ury))
            270 -> Triple(h, w, Matrix(0f, -1f, 1f, 0f, llx, ury))
            else -> Triple(w, h, Matrix(1f, 0f, 0f, 1f, llx, lly))
        }
    }

    internal fun computeGridAnchor(
        visW: Float,
        visH: Float,
        position: WatermarkPosition,
        marginPts: Float
    ): Pair<Float, Float> {
        val mX = marginPts.coerceIn(0f, visW * 0.4f)
        val mY = marginPts.coerceIn(0f, visH * 0.4f)
        val x = when (position) {
            WatermarkPosition.TOP_LEFT, WatermarkPosition.CENTER_LEFT, WatermarkPosition.BOTTOM_LEFT ->
                mX + visW * 0.12f
            WatermarkPosition.TOP_CENTER, WatermarkPosition.CENTER, WatermarkPosition.BOTTOM_CENTER ->
                visW / 2f
            WatermarkPosition.TOP_RIGHT, WatermarkPosition.CENTER_RIGHT, WatermarkPosition.BOTTOM_RIGHT ->
                visW - mX - visW * 0.12f
        }
        val y = when (position) {
            WatermarkPosition.TOP_LEFT, WatermarkPosition.TOP_CENTER, WatermarkPosition.TOP_RIGHT ->
                visH - mY - visH * 0.08f
            WatermarkPosition.CENTER_LEFT, WatermarkPosition.CENTER, WatermarkPosition.CENTER_RIGHT ->
                visH / 2f
            WatermarkPosition.BOTTOM_LEFT, WatermarkPosition.BOTTOM_CENTER, WatermarkPosition.BOTTOM_RIGHT ->
                mY + visH * 0.08f
        }
        return Pair(x, y)
    }

    internal fun measureTextWidth(font: PDFont, text: String, fontSize: Float): Float {
        return try {
            (font.getStringWidth(text) / 1000f) * fontSize
        } catch (_: Throwable) {
            text.length * fontSize * 0.55f
        }
    }

    internal fun sanitizeWinAnsi(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '\u2018', '\u2019', '\u201A' -> sb.append('\'')
                '\u201C', '\u201D', '\u201E' -> sb.append('"')
                '\u2013', '\u2014', '\u2212' -> sb.append('-')
                '\u2026' -> sb.append("...")
                '\u00A0', '\t', '\n', '\r' -> sb.append(' ')
                '\u00AD' -> { /* skip soft hyphen */ }
                '\u2022' -> sb.append('*')
                else -> {
                    val code = ch.code
                    if ((code in 32..126 || (code in 161..255 && WinAnsiEncoding.INSTANCE.contains(code))) &&
                        canEncodeWinAnsi(ch)
                    ) {
                        sb.append(ch)
                    } else {
                        sb.append('?')
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun canEncodeWinAnsi(ch: Char): Boolean {
        return try {
            PDType1Font.HELVETICA.encode(ch.toString())
            true
        } catch (_: Throwable) {
            false
        }
    }
}
