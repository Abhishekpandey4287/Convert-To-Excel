package com.example.converttoexcel.screens.activity

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.example.converttoexcel.data.model.DocumentType
import com.example.converttoexcel.databinding.ActivityResultBinding
import java.io.File

class ResultActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FILE_PATH  = "extra_file_path"
        const val EXTRA_ROW_COUNT  = "extra_row_count"
        const val EXTRA_COL_COUNT  = "extra_col_count"
        const val EXTRA_PAGE_COUNT = "extra_page_count"
        const val EXTRA_DOC_TYPE   = "extra_doc_type"

        private const val EXCEL_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }

    private lateinit var binding: ActivityResultBinding
    private lateinit var fileUri: Uri
    private lateinit var fileName: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResultBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val filePath   = intent.getStringExtra(EXTRA_FILE_PATH) ?: return finish()
        val rowCount   = intent.getIntExtra(EXTRA_ROW_COUNT, 0)
        val colCount   = intent.getIntExtra(EXTRA_COL_COUNT, 0)
        val pageCount  = intent.getIntExtra(EXTRA_PAGE_COUNT, 0)
        val docType    = DocumentType.valueOf(intent.getStringExtra(EXTRA_DOC_TYPE) ?: DocumentType.INVOICE.name)

        // filePath can be either:
        //   a) "content://..." (MediaStore URI on API 29+)
        //   b) "/storage/emulated/0/Download/..." (absolute path on API <29)
        fileUri  = if (filePath.startsWith("content://")) {
            Uri.parse(filePath)
        } else {
            FileProvider.getUriForFile(this, "${packageName}.fileprovider", File(filePath))
        }
        fileName = filePath.substringAfterLast("/")

        binding.tvExcelName.text  = fileName
        binding.tvExcelInfo.text  = "${docType.displayName} • $rowCount rows • $colCount columns"
        binding.tvSavedPath.text  = "Saved to: Downloads/$fileName"
        binding.tvRowCount.text   = rowCount.toString()
        binding.tvColCount.text   = colCount.toString()
        binding.tvPageCount.text  = pageCount.toString()

        binding.btnOpenFile.setOnClickListener      { openFile() }
        binding.btnShare.setOnClickListener         { shareFile() }
        binding.btnConvertAnother.setOnClickListener { finish() }
    }

    private fun openFile() {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(fileUri, EXCEL_MIME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Open with…"))
        } catch (e: Exception) {
            shareFile()
        }
    }

    private fun shareFile() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = EXCEL_MIME
            putExtra(Intent.EXTRA_STREAM, fileUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share Excel file"))
    }
}