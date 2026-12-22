package com.bht.scanner.util

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

object OcrHelper {

    suspend fun extractText(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                cont.resume(visionText.text.trim())
            }
            .addOnFailureListener {
                cont.resume("")
            }
    }

    suspend fun extractTextFromFile(imagePath: String): String {
        val bmp = ImageProcessor.decodeSampledBitmapFromFile(imagePath, 1800) ?: return ""
        return try {
            extractText(bmp)
        } finally {
            bmp.recycle()
        }
    }
}
