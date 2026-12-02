package com.openpdf.suite.engine

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

data class OcrWordBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class OcrPageResult(
    val pageNumber: Int,
    val fullText: String,
    val wordBoxes: List<OcrWordBox>,
    val imageWidth: Int,
    val imageHeight: Int
)

data class OcrDocumentResult(
    val pagesProcessed: Int,
    val totalWordsRecognized: Int,
    val extractedTextByPage: Map<Int, String>
)

data class OcrRecognitionOutput(
    val fullText: String,
    val wordBoxes: List<OcrWordBox>,
    val imageWidth: Int,
    val imageHeight: Int
)

interface PageTextRecognizer : Closeable {
    suspend fun recognize(bitmap: Bitmap): OcrRecognitionOutput
    override fun close() {}
}

/**
 * Offline bundled ML Kit Latin Text Recognizer implementation.
 * Uses the bundled model inside `com.google.mlkit:text-recognition` with zero network calls.
 */
class MlKitPageTextRecognizer : PageTextRecognizer {
    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun recognize(bitmap: Bitmap): OcrRecognitionOutput {
        val image = InputImage.fromBitmap(bitmap, 0)
        val result: Text = suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (cont.isActive) {
                        cont.resume(visionText)
                    }
                }
                .addOnFailureListener { exc ->
                    if (cont.isActive) {
                        cont.resumeWithException(exc)
                    }
                }
        }

        val words = mutableListOf<OcrWordBox>()
        for (block in result.textBlocks) {
            for (line in block.lines) {
                for (element in line.elements) {
                    val box = element.boundingBox ?: continue
                    val wordText = element.text.trim()
                    if (wordText.isNotEmpty()) {
                        words.add(
                            OcrWordBox(
                                text = wordText,
                                left = box.left.toFloat(),
                                top = box.top.toFloat(),
                                right = box.right.toFloat(),
                                bottom = box.bottom.toFloat()
                            )
                        )
                    }
                }
            }
        }

        return OcrRecognitionOutput(
            fullText = result.text,
            wordBoxes = words,
            imageWidth = bitmap.width,
            imageHeight = bitmap.height
        )
    }

    override fun close() {
        try {
            recognizer.close()
        } catch (_: Throwable) {
            // ignore
        }
    }
}

object OcrEngine {

    /**
     * Renders every page of [pdfFile] one page at a time using Android `PdfRenderer`
     * (falling back to PDFBox), runs offline OCR via [recognizer], and writes a searchable
     * PDF with an invisible `RenderingMode.NEITHER` text layer to [output].
     */
    suspend fun makeSearchablePdf(
        pdfFile: File,
        output: OutputStream,
        dpi: Int = 200,
        password: String = "",
        recognizer: PageTextRecognizer = MlKitPageTextRecognizer(),
        onProgress: ((currentPage: Int, totalPages: Int) -> Unit)? = null
    ): OcrDocumentResult {
        require(dpi > 0) { "OCR DPI must be positive, was $dpi." }

        val ocrResults = mutableListOf<OcrPageResult>()
        try {
            ConvertEngine.forEachRenderedPageSuspend(
                pdfFile = pdfFile,
                dpi = dpi,
                password = password
            ) { pageNum, total, bitmap ->
                onProgress?.invoke(pageNum, total)
                val recognized = recognizer.recognize(bitmap)
                ocrResults.add(
                    OcrPageResult(
                        pageNumber = pageNum,
                        fullText = recognized.fullText,
                        wordBoxes = recognized.wordBoxes,
                        imageWidth = recognized.imageWidth,
                        imageHeight = recognized.imageHeight
                    )
                )
            }
        } finally {
            recognizer.close()
        }

        return pdfFile.inputStream().use { inStream ->
            embedInvisibleTextLayer(
                input = inStream,
                ocrResults = ocrResults,
                output = output,
                password = password
            )
        }
    }

    /**
     * Pure-PDFBox step: embeds recognized [ocrResults] onto the corresponding pages of [input]
     * using `RenderingMode.NEITHER` so the text is invisible yet selectable and searchable.
     */
    fun embedInvisibleTextLayer(
        input: InputStream,
        ocrResults: List<OcrPageResult>,
        output: OutputStream,
        password: String = ""
    ): OcrDocumentResult {
        val doc = AssemblyEngine.loadDocument(input, password)
        val extractedByPage = linkedMapOf<Int, String>()
        var totalWords = 0

        try {
            val totalPages = doc.numberOfPages
            for (pageResult in ocrResults) {
                require(pageResult.pageNumber in 1..totalPages) {
                    "OCR pageNumber ${pageResult.pageNumber} out of bounds (1..$totalPages)."
                }
                val page = doc.getPage(pageResult.pageNumber - 1)
                embedInvisibleTextLayerOnPage(
                    document = doc,
                    page = page,
                    words = pageResult.wordBoxes,
                    imageWidth = pageResult.imageWidth,
                    imageHeight = pageResult.imageHeight
                )
                extractedByPage[pageResult.pageNumber] = pageResult.fullText
                totalWords += pageResult.wordBoxes.size
            }

            doc.save(output)
            output.flush()
            return OcrDocumentResult(
                pagesProcessed = ocrResults.size,
                totalWordsRecognized = totalWords,
                extractedTextByPage = extractedByPage
            )
        } finally {
            doc.close()
        }
    }

    /**
     * Embeds [words] (in pixel coordinates of an [imageWidth] x [imageHeight] rendered bitmap)
     * onto [page] as an invisible `RenderingMode.NEITHER` PDF text layer.
     */
    fun embedInvisibleTextLayerOnPage(
        document: PDDocument,
        page: PDPage,
        words: List<OcrWordBox>,
        imageWidth: Int,
        imageHeight: Int
    ) {
        if (words.isEmpty() || imageWidth <= 0 || imageHeight <= 0) return

        val (visW, visH, visMatrix) = EditEngine.computeVisualPageTransform(page)
        val scaleX = visW / imageWidth.toFloat()
        val scaleY = visH / imageHeight.toFloat()
        val font = PDType1Font.HELVETICA

        PDPageContentStream(
            document,
            page,
            PDPageContentStream.AppendMode.APPEND,
            true,
            true
        ).use { cs ->
            cs.saveGraphicsState()
            cs.transform(visMatrix)
            cs.setRenderingMode(RenderingMode.NEITHER)

            for (word in words) {
                val safeText = EditEngine.sanitizeWinAnsi(word.text.trim())
                if (safeText.isEmpty()) continue

                val boxW = max(1f, (word.right - word.left) * scaleX)
                val boxH = max(4f, (word.bottom - word.top) * scaleY)
                val fontSize = max(4f, boxH * 0.85f)

                val pdfX = (word.left * scaleX).coerceIn(0f, visW)
                val pdfY = ((imageHeight - word.bottom) * scaleY).coerceIn(0f, visH)

                val naturalWidth = EditEngine.measureTextWidth(font, safeText, fontSize)
                val hScale = if (naturalWidth > 0.5f) {
                    ((boxW / naturalWidth) * 100f).coerceIn(25f, 400f)
                } else {
                    100f
                }

                cs.beginText()
                cs.setFont(font, fontSize)
                cs.setHorizontalScaling(hScale)
                cs.newLineAtOffset(pdfX, pdfY)
                cs.showText(safeText)
                cs.endText()
            }

            cs.restoreGraphicsState()
        }
    }
}
