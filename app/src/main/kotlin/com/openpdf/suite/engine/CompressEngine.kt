package com.openpdf.suite.engine

import android.graphics.Bitmap
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CompressionPreset(
    val title: String,
    val targetDpi: Float,
    val jpegQuality: Int,
    val estimatedSavings: String
) {
    EXTREME("Extreme", 75.0f, 70, "~70% savings"),
    RECOMMENDED("Recommended", 150.0f, 60, "~50% savings"),
    LOW("Low", 0.0f, 80, "~20% savings")
}

data class CompressionResult(
    val originalSizeBytes: Long,
    val compressedSizeBytes: Long,
    val bytesSaved: Long,
    val reductionPercentage: Float,
    val imagesProcessed: Int
)

object CompressEngine {

    /**
     * Compresses a PDF document from an InputStream according to the specified preset.
     * Writes the compressed PDF to outputStream and returns compression statistics.
     */
    fun compressPdf(
        input: InputStream,
        output: OutputStream,
        preset: CompressionPreset = CompressionPreset.RECOMMENDED
    ): CompressionResult {
        val inputBytes = input.readBytes()
        val originalSize = inputBytes.size.toLong()

        val document = PDDocument.load(ByteArrayInputStream(inputBytes))
        var imagesProcessed = 0

        try {
            // Normalize /Producer metadata to "OpenPDF Suite"
            if (document.documentInformation == null) {
                document.documentInformation = PDDocumentInformation()
            }
            document.documentInformation.producer = "OpenPDF Suite"

            val processedStreams = mutableSetOf<COSStream>()
            val pageCount = document.numberOfPages

            for (pageIndex in 0 until pageCount) {
                val page = document.getPage(pageIndex)
                val resources = page.resources ?: continue

                // Bounding page size in points (72 points = 1 inch)
                val cropBox = page.cropBox ?: page.mediaBox
                val pagePtsW = if (cropBox != null && cropBox.width > 0f) cropBox.width else 612f
                val pagePtsH = if (cropBox != null && cropBox.height > 0f) cropBox.height else 792f

                imagesProcessed += processResources(
                    resources = resources,
                    document = document,
                    preset = preset,
                    pagePtsW = pagePtsW,
                    pagePtsH = pagePtsH,
                    processedStreams = processedStreams
                )
            }

            // Stream re-compression: compress uncompressed streams with FlateDecode
            recompressStreams(document)

            // Save document with stream compression
            val tempOutput = ByteArrayOutputStream()
            document.save(tempOutput)
            val outputBytes = tempOutput.toByteArray()
            output.write(outputBytes)
            output.flush()

            val compressedSize = outputBytes.size.toLong()
            val bytesSaved = max(0L, originalSize - compressedSize)
            val reductionPercentage = if (originalSize > 0) {
                (bytesSaved.toFloat() / originalSize.toFloat()) * 100.0f
            } else 0.0f

            return CompressionResult(
                originalSizeBytes = originalSize,
                compressedSizeBytes = compressedSize,
                bytesSaved = bytesSaved,
                reductionPercentage = reductionPercentage,
                imagesProcessed = imagesProcessed
            )
        } finally {
            document.close()
        }
    }

    private fun processResources(
        resources: PDResources,
        document: PDDocument,
        preset: CompressionPreset,
        pagePtsW: Float,
        pagePtsH: Float,
        processedStreams: MutableSet<COSStream>
    ): Int {
        var count = 0
        val xObjectNames = resources.xObjectNames?.toList() ?: return 0

        for (name in xObjectNames) {
            if (resources.isImageXObject(name)) {
                val xObject = try {
                    resources.getXObject(name) as? PDImageXObject
                } catch (t: Throwable) {
                    null
                } ?: continue

                val stream = xObject.cosStream ?: continue
                if (!processedStreams.add(stream)) {
                    continue // Already processed this shared image
                }

                val origWidth = xObject.width
                val origHeight = xObject.height
                if (origWidth <= 0 || origHeight <= 0) continue

                // Calculate effective DPI assuming display bounds up to page dimensions
                val pageInchesW = max(0.5f, pagePtsW / 72.0f)
                val pageInchesH = max(0.5f, pagePtsH / 72.0f)
                val effDpi = max(origWidth.toFloat() / pageInchesW, origHeight.toFloat() / pageInchesH)

                val targetDpi = preset.targetDpi
                val shouldDownsample = targetDpi > 0.0f && effDpi > targetDpi

                val (targetW, targetH) = if (shouldDownsample) {
                    val scale = min(1.0f, targetDpi / effDpi)
                    val w = max(1, (origWidth * scale).roundToInt())
                    val h = max(1, (origHeight * scale).roundToInt())
                    Pair(w, h)
                } else {
                    Pair(origWidth, origHeight)
                }

                // Decode bitmap safely, using subsampling if downsampling significantly
                val origBitmap: Bitmap? = try {
                    if (shouldDownsample) {
                        val subsampling = max(1, (1.0f / (targetDpi / effDpi)).toInt())
                        if (subsampling > 1) {
                            try {
                                xObject.getImage(null, subsampling)
                            } catch (t: Throwable) {
                                xObject.image
                            }
                        } else {
                            xObject.image
                        }
                    } else {
                        xObject.image
                    }
                } catch (t: Throwable) {
                    null
                }

                if (origBitmap != null) {
                    try {
                        val processedBitmap = if (origBitmap.width != targetW || origBitmap.height != targetH) {
                            Bitmap.createScaledBitmap(origBitmap, targetW, targetH, true)
                        } else {
                            origBitmap
                        }

                        val jpegQuality = preset.jpegQuality
                        val outStream = ByteArrayOutputStream()
                        processedBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, outStream)
                        val compressedJpegBytes = outStream.toByteArray()

                        val origStreamLength = try {
                            xObject.cosStream.length
                        } catch (t: Throwable) {
                            -1L
                        }

                        if (origStreamLength <= 0 || compressedJpegBytes.size < origStreamLength) {
                            val newXObject = JPEGFactory.createFromByteArray(
                                document,
                                compressedJpegBytes
                            )
                            // Preserve soft mask (transparency) if present
                            val smask = try {
                                xObject.cosObject.getDictionaryObject(COSName.SMASK)
                            } catch (t: Throwable) {
                                null
                            }
                            if (smask != null) {
                                newXObject.cosObject.setItem(COSName.SMASK, smask)
                            }

                            resources.put(name, newXObject)
                            count++
                        }

                        if (processedBitmap !== origBitmap) {
                            processedBitmap.recycle()
                        }
                    } catch (t: Throwable) {
                        // Skip single image failure rather than failing whole compression
                    } finally {
                        origBitmap.recycle()
                    }
                }
            } else {
                // Check if this is a Form XObject containing nested resources
                val formObj = try {
                    resources.getXObject(name) as? PDFormXObject
                } catch (t: Throwable) {
                    null
                }
                val formResources = formObj?.resources
                if (formResources != null) {
                    count += processResources(
                        resources = formResources,
                        document = document,
                        preset = preset,
                        pagePtsW = pagePtsW,
                        pagePtsH = pagePtsH,
                        processedStreams = processedStreams
                    )
                }
            }
        }
        return count
    }

    /**
     * Re-compresses uncompressed COS streams in the document with FlateDecode.
     */
    private fun recompressStreams(document: PDDocument) {
        val cosDoc = document.document ?: return
        val objects = try {
            cosDoc.objects
        } catch (t: Throwable) {
            return
        }

        for (cosObj in objects) {
            val base = cosObj.getObject()
            if (base is COSStream) {
                // If stream has no filter, apply FlateDecode compression
                if (base.filters == null) {
                    try {
                        val rawData = base.createRawInputStream().use { it.readBytes() }
                        if (rawData.isNotEmpty()) {
                            base.createOutputStream(COSName.FLATE_DECODE).use { out ->
                                out.write(rawData)
                            }
                        }
                    } catch (t: Throwable) {
                        // Retain original stream if compression fails
                    }
                }
            }
        }
    }
}
