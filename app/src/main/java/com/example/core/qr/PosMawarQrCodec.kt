package com.example.core.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

object PosMawarQrCodec {

    fun encodeQrMatrix(
        payload: String,
        size: Int = 256,
    ): BitMatrix {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 2,
        )
        return QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size, hints)
    }

    fun decodeFromYPlane(
        yBytes: ByteArray,
        rowStride: Int,
        width: Int,
        height: Int,
    ): String? {
        if (width <= 0 || height <= 0 || rowStride < width || yBytes.size < rowStride * (height - 1) + width) {
            return null
        }
        val source = PlanarYUVLuminanceSource(
            yBytes,
            rowStride,
            height,
            0,
            0,
            width,
            height,
            false,
        )
        return decodeLuminanceSource(source)
    }

    fun decodeFromBitMatrix(matrix: BitMatrix): String? {
        val width = matrix.width
        val height = matrix.height
        val yBytes = ByteArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if (matrix.get(x, y)) 0 else 255.toByte()
        }
        return decodeFromYPlane(yBytes, width, width, height)
    }

    private fun decodeLuminanceSource(source: LuminanceSource): String? {
        val reader = QRCodeReader()
        val hints = mapOf(
            DecodeHintType.CHARACTER_SET to "UTF-8",
            DecodeHintType.TRY_HARDER to true,
        )
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return try {
            reader.decode(bitmap, hints).text
        } catch (_: ReaderException) {
            null
        }
    }
}
