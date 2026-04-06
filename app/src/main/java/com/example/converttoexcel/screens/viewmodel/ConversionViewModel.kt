package com.example.converttoexcel.screens.viewmodel

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.converttoexcel.data.model.ConversionProgress
import com.example.converttoexcel.data.model.ConversionProgress.Step
import com.example.converttoexcel.data.model.ConversionResult
import com.example.converttoexcel.data.model.DocumentType
import com.example.converttoexcel.utility.BankStatementParser
import com.example.converttoexcel.utility.ExcelWriter
import com.example.converttoexcel.utility.InvoiceParser
import com.example.converttoexcel.utility.OcrExtractor
import com.example.converttoexcel.utility.PdfExtractor
import com.google.mlkit.vision.text.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ConversionViewModel : ViewModel() {

    private val _progress = MutableLiveData<ConversionProgress>()
    val progress: LiveData<ConversionProgress> = _progress

    // Use a flag to avoid re-delivering result/error on rotation
    private val _result = MutableLiveData<ConversionResult?>()
    val result: LiveData<ConversionResult?> = _result

    private val _error = MutableLiveData<String?>()
    val error: LiveData<String?> = _error

    private val ocrExtractor = OcrExtractor()
    private val excelWriter   = ExcelWriter()

    fun clearResult() { _result.value = null }
    fun clearError()  { _error.value  = null }

    fun convert(context: Context, uri: Uri, documentType: DocumentType, mimeType: String) {
        viewModelScope.launch {
            try {
                _error.value  = null
                _result.value = null

                val isPdf = mimeType == "application/pdf"

                // ── STEP 1: Read file ────────────────────────────────────────
                emit(Step.READING, 10, if (isPdf) "Reading PDF pages…" else "Loading image…")

                val bitmaps: List<Bitmap> = withContext(Dispatchers.IO) {
                    if (isPdf) {
                        PdfExtractor(context).extractBitmaps(uri)
                    } else {
                        val stream = context.contentResolver.openInputStream(uri)
                        val bitmap = BitmapFactory.decodeStream(stream)
                            ?: throw IllegalArgumentException("Failed to decode image")
                        stream?.close()
                        listOf(bitmap)
                    }
                }

                val pageCount = bitmaps.size
                emit(Step.READING, 20, "Loaded $pageCount page(s)")

                // ── STEP 2: OCR ─────────────────────────────────────────────
                emit(Step.OCR, 25, "Running OCR… (offline)")

                val ocrResults = mutableListOf<Text>()
                bitmaps.forEachIndexed { idx, bitmap ->
                    val pct = 25 + ((idx + 1).toFloat() / pageCount * 40).toInt()
                    emit(Step.OCR, pct, "OCR page ${idx + 1} of $pageCount…")
                    ocrResults.add(ocrExtractor.extractText(bitmap))
                    bitmap.recycle()
                }

                emit(Step.OCR, 65, "OCR complete — ${ocrResults.size} page(s) processed")

                // ── STEP 3: Parse ────────────────────────────────────────────
                emit(Step.PARSING, 70, "Detecting ${documentType.displayName} structure…")

                val rows = withContext(Dispatchers.Default) {
                    when (documentType) {
                        DocumentType.INVOICE        -> InvoiceParser().parse(ocrResults)
                        DocumentType.BANK_STATEMENT -> BankStatementParser().parse(ocrResults)
                    }
                }

                val colCount = when (documentType) {
                    DocumentType.INVOICE        -> InvoiceParser.HEADERS.size
                    DocumentType.BANK_STATEMENT -> BankStatementParser.HEADERS.size
                }

                emit(Step.PARSING, 80, "Parsed ${rows.size} row(s)")

                // ── STEP 4: Write Excel ──────────────────────────────────────
                emit(Step.WRITING, 85, "Generating Excel file…")

                val sourceFileName = getFileName(context, uri)
                val timestamp      = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val prefix         = if (documentType == DocumentType.INVOICE) "Invoice" else "BankStatement"
                val fileName       = "${prefix}_${timestamp}.xlsx"

                val outFilePath = withContext(Dispatchers.IO) {
                    val excelBytes = excelWriter.writeToBytes(rows, documentType, sourceFileName)
                    saveToDownloads(context, fileName, excelBytes)
                }

                emit(Step.DONE, 100, "Saved to Downloads!")

                _result.postValue(
                    ConversionResult(
                        excelFilePath = outFilePath,
                        rowCount      = rows.size,
                        columnCount   = colCount,
                        pageCount     = pageCount,
                        documentType  = documentType
                    )
                )

            } catch (e: Exception) {
                e.printStackTrace()
                _error.postValue(e.message ?: "Conversion failed. Please try again.")
                emit(Step.ERROR, 0, "Error: ${e.message}")
            }
        }
    }

    /**
     * Saves Excel bytes to the Downloads folder using MediaStore on Android 10+
     * and direct FileOutputStream on Android 9 and below.
     * Returns the absolute file path.
     */
    private fun saveToDownloads(context: Context, fileName: String, bytes: ByteArray): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Android 10+ — use MediaStore (no WRITE_EXTERNAL_STORAGE needed)
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE,
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore insert failed")

            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IllegalStateException("Cannot open output stream")

            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)

            // Return a content URI string as path (used for FileProvider in ResultActivity)
            uri.toString()
        } else {
            // Android 9 and below — direct file write
            val dir  = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val file = File(dir, fileName)
            FileOutputStream(file).use { it.write(bytes) }
            file.absolutePath
        }
    }

    private fun emit(step: Step, progress: Int, message: String) {
        _progress.postValue(ConversionProgress(step, progress, message))
    }

    private fun getFileName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use {
                val idx = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                it.moveToFirst(); it.getString(idx)
            } ?: uri.lastPathSegment ?: "document"
        } catch (e: Exception) {
            uri.lastPathSegment ?: "document"
        }
    }

    override fun onCleared() {
        super.onCleared()
        ocrExtractor.close()
    }
}