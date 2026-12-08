package com.shan.labelscan

import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

object Scanner {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val barcodes by lazy { BarcodeScanning.getClient() }

    /**
     * Đọc 1 khung hình camera (chữ + QR). Luôn đóng [proxy] và gọi [onResult] đúng 1 lần
     * (null nếu khung này đọc lỗi). [onResult] chạy trên luồng chính.
     */
    @OptIn(ExperimentalGetImage::class)
    fun analyze(proxy: ImageProxy, onResult: (ParsedLabel?) -> Unit) {
        val media = proxy.image
        if (media == null) {
            proxy.close()
            onResult(null)
            return
        }
        val img = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        val tText = recognizer.process(img)
        val tCode = barcodes.process(img)
        Tasks.whenAllComplete(tText, tCode).addOnCompleteListener {
            var result: ParsedLabel? = null
            try {
                if (tText.isSuccessful) {
                    val qr = if (tCode.isSuccessful) tCode.result.mapNotNull { b -> b.rawValue } else emptyList()
                    result = LabelParser.parse(tText.result, qr)
                }
            } catch (_: Exception) {
            } finally {
                proxy.close()
            }
            onResult(result)
        }
    }
}
