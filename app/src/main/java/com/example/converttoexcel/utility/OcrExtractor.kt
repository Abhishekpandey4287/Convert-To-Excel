package com.example.converttoexcel.utility

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

class OcrExtractor {

    // Uses the BUNDLED Latin model — 100% offline, no network call made
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /**
     * Runs ML Kit OCR on a Bitmap. Returns structured Text with bounding boxes.
     */
    suspend fun extractText(bitmap: Bitmap): Text = suspendCoroutine { continuation ->
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { text -> continuation.resume(text) }
            .addOnFailureListener { e -> continuation.resumeWithException(e) }
    }

    /**
     * Extracts text directly from an image URI (JPG/PNG/WEBP).
     */
    suspend fun extractTextFromUri(context: Context, uri: Uri): Text = suspendCoroutine { continuation ->
        try {
            val image = InputImage.fromFilePath(context, uri)
            recognizer.process(image)
                .addOnSuccessListener { text -> continuation.resume(text) }
                .addOnFailureListener { e -> continuation.resumeWithException(e) }
        } catch (e: Exception) {
            continuation.resumeWithException(e)
        }
    }

    fun close() {
        recognizer.close()
    }
}