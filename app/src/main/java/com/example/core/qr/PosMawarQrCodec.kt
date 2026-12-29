package com.example.core.qr

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.GlobalHistogramBinarizer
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
        decodeFromYPlane(yBytes, width, width, height)?.let { return it }

        // BitMatrix sintetis tanpa rotasi dapat memicu edge case detektor pada ~4% pola mask tertentu.
        val source = PlanarYUVLuminanceSource(yBytes, width, height, 0, 0, width, height, false)
        val pureHints = mapOf(
            DecodeHintType.CHARACTER_SET to "UTF-8",
            DecodeHintType.PURE_BARCODE to true,
        )
        return try {
            QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), pureHints).text
        } catch (_: ReaderException) {
            null
        }
    }

    private fun decodeLuminanceSource(source: LuminanceSource): String? {
        val reader = QRCodeReader()
        val hints = mapOf(
            DecodeHintType.CHARACTER_SET to "UTF-8",
            DecodeHintType.TRY_HARDER to true,
        )
        val hybridBitmap = BinaryBitmap(HybridBinarizer(source))
        val hybridResult = try {
            reader.decode(hybridBitmap, hints).text
        } catch (_: ReaderException) {
            null
        }
        if (!hybridResult.isNullOrBlank()) return hybridResult

        // Fallback ke GlobalHistogramBinarizer untuk layar HP yang silau atau pencahayaan tidak merata
        reader.reset()
        val histogramBitmap = BinaryBitmap(GlobalHistogramBinarizer(source))
        return try {
            reader.decode(histogramBitmap, hints).text
        } catch (_: ReaderException) {
            null
        }
    }
}
