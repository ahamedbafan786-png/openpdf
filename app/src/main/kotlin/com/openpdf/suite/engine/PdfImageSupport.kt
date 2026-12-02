package com.openpdf.suite.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream

internal object PdfImageSupport {

    fun isJpeg(bytes: ByteArray): Boolean {
        return bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
    }

    /**
     * Decodes encoded image bytes (JPEG, PNG, WebP, etc.) into a [PDImageXObject].
     * Uses [JPEGFactory] for JPEGs, [LosslessFactory] via Android [BitmapFactory] at runtime,
     * and falls back to JDK ImageIO + FlateDecode XObject construction in pure-JVM test environments.
     */
    fun createImageXObject(document: PDDocument, imageBytes: ByteArray): PDImageXObject {
        require(imageBytes.isNotEmpty()) { "Image byte array cannot be empty." }

        if (isJpeg(imageBytes)) {
            val jpegXObj = JPEGFactory.createFromByteArray(document, imageBytes)
            if (jpegXObj.width <= 0 || jpegXObj.height <= 0) {
                val dims = parseJpegDimensions(imageBytes)
                if (dims != null) {
                    jpegXObj.width = dims.first
                    jpegXObj.height = dims.second
                }
            }
            return jpegXObj
        }

        val bitmap: Bitmap? = try {
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
        } catch (_: Throwable) {
            null
        }

        if (bitmap != null) {
            return try {
                LosslessFactory.createFromImage(document, bitmap)
            } finally {
                bitmap.recycle()
            }
        }

        return createImageXObjectViaJvmImageIo(document, imageBytes)
    }

    /**
     * Parses width and height from JPEG SOF markers (pure Kotlin fallback when Android
     * BitmapFactory.Options is stubbed in JVM unit tests).
     */
    internal fun parseJpegDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (!isJpeg(bytes)) return null
        var i = 2
        while (i + 3 < bytes.size) {
            if ((bytes[i].toInt() and 0xFF) != 0xFF) {
                i++
                continue
            }
            while (i < bytes.size && (bytes[i].toInt() and 0xFF) == 0xFF) {
                i++
            }
            if (i >= bytes.size) break
            val marker = bytes[i].toInt() and 0xFF
            i++

            // Standalone markers without length
            if (marker == 0xD8 || marker == 0xD9 || marker == 0x01 || marker in 0xD0..0xD7) {
                continue
            }
            if (i + 1 >= bytes.size) break
            val segmentLength = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
            if (segmentLength < 2 || i + segmentLength > bytes.size) break

            // SOF0..SOF3, SOF5..SOF7, SOF9..SOF11, SOF13..SOF15
            val isSof = (marker in 0xC0..0xC3) ||
                (marker in 0xC5..0xC7) ||
                (marker in 0xC9..0xCB) ||
                (marker in 0xCD..0xCF)
            if (isSof && i + 6 < bytes.size) {
                val height = ((bytes[i + 3].toInt() and 0xFF) shl 8) or (bytes[i + 4].toInt() and 0xFF)
                val width = ((bytes[i + 5].toInt() and 0xFF) shl 8) or (bytes[i + 6].toInt() and 0xFF)
                if (width > 0 && height > 0) {
                    return Pair(width, height)
                }
            }
            i += segmentLength
        }
        return null
    }

    private fun createImageXObjectViaJvmImageIo(
        document: PDDocument,
        imageBytes: ByteArray
    ): PDImageXObject {
        val imageIoClass = try {
            Class.forName("javax.imageio.ImageIO")
        } catch (t: Throwable) {
            throw IllegalStateException("Unable to decode image bytes on this platform.", t)
        }

        val readMethod = imageIoClass.getMethod("read", java.io.InputStream::class.java)
        val bufferedImage = readMethod.invoke(null, ByteArrayInputStream(imageBytes))
            ?: throw IllegalArgumentException("Unsupported or corrupt image data.")

        val biClass = bufferedImage.javaClass
        val width = biClass.getMethod("getWidth").invoke(bufferedImage) as Int
        val height = biClass.getMethod("getHeight").invoke(bufferedImage) as Int
        val getRgb = biClass.getMethod("getRGB", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)

        val rgbData = ByteArray(width * height * 3)
        val alphaData = ByteArray(width * height)
        var hasTransparency = false
        var rgbIdx = 0
        var alphaIdx = 0

        for (y in 0 until height) {
            for (x in 0 until width) {
                val argb = getRgb.invoke(bufferedImage, x, y) as Int
                val a = (argb ushr 24) and 0xFF
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF

                rgbData[rgbIdx++] = r.toByte()
                rgbData[rgbIdx++] = g.toByte()
                rgbData[rgbIdx++] = b.toByte()
                alphaData[alphaIdx++] = a.toByte()
                if (a != 255) {
                    hasTransparency = true
                }
            }
        }

        val compressedRgb = deflate(rgbData)
        val imageXObject = PDImageXObject(
            document,
            ByteArrayInputStream(compressedRgb),
            COSName.FLATE_DECODE,
            width,
            height,
            8,
            PDDeviceRGB.INSTANCE
        )

        if (hasTransparency) {
            val compressedAlpha = deflate(alphaData)
            val smask = PDImageXObject(
                document,
                ByteArrayInputStream(compressedAlpha),
                COSName.FLATE_DECODE,
                width,
                height,
                8,
                PDDeviceGray.INSTANCE
            )
            imageXObject.cosObject.setItem(COSName.SMASK, smask.cosObject)
        }

        return imageXObject
    }

    private fun deflate(raw: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        DeflaterOutputStream(baos).use { dos ->
            dos.write(raw)
        }
        return baos.toByteArray()
    }
}
