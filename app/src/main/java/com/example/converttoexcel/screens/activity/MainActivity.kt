package com.example.converttoexcel.screens.activity

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.example.converttoexcel.R
import com.example.converttoexcel.data.model.ConversionProgress.Step
import com.example.converttoexcel.data.model.DocumentType
import com.example.converttoexcel.databinding.ActivityMainBinding
import com.example.converttoexcel.screens.viewmodel.ConversionViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val vm: ConversionViewModel by viewModels()

    private var selectedUri: Uri? = null
    private var selectedMime: String = ""
    private var selectedDocType: DocumentType = DocumentType.INVOICE

    // GetContent does NOT need WRITE/READ_EXTERNAL_STORAGE — the system picker grants
    // URI-level access automatically on all API levels.
    private val pickFile = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri ?: return@registerForActivityResult
        handleFileSelected(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupDocTypeSelector()
        setupStepLabels()
        setupClickListeners()
        observeViewModel()
    }

    private fun setupDocTypeSelector() {
        selectDocType(DocumentType.INVOICE)
        binding.btnTypeInvoice.setOnClickListener      { selectDocType(DocumentType.INVOICE) }
        binding.btnTypeBankStatement.setOnClickListener { selectDocType(DocumentType.BANK_STATEMENT) }
    }

    private fun selectDocType(type: DocumentType) {
        selectedDocType = type
        val invoiceSelected = type == DocumentType.INVOICE
        binding.btnTypeInvoice.isSelected      = invoiceSelected
        binding.btnTypeBankStatement.isSelected = !invoiceSelected
        binding.tvDocTypeDesc.text = type.description

        val accent   = ContextCompat.getColor(this, R.color.accent)
        val inactive = ContextCompat.getColor(this, R.color.surface_light)
        binding.btnTypeInvoice.setBackgroundColor(if (invoiceSelected) accent else inactive)
        binding.btnTypeBankStatement.setBackgroundColor(if (!invoiceSelected) accent else inactive)
    }

    private fun setupStepLabels() {
        setStep(binding.step1.root, "📄", "Read File",      "Pending")
        setStep(binding.step2.root, "🔍", "OCR Extraction", "Pending")
        setStep(binding.step3.root, "📊", "Generate Excel", "Pending")
    }

    private fun setupClickListeners() {
        // No permission check needed — GetContent uses the system picker
        binding.cardPickFile.setOnClickListener { pickFile.launch("*/*") }

        binding.btnConvert.setOnClickListener {
            val uri = selectedUri ?: return@setOnClickListener
            if (selectedMime.isEmpty()) return@setOnClickListener
            binding.btnConvert.isEnabled = false
            vm.convert(this, uri, selectedDocType, selectedMime)
        }
    }

    private fun observeViewModel() {
        vm.progress.observe(this) { progress ->
            binding.layoutProgress.visibility = View.VISIBLE
            binding.progressBar.progress = progress.progress
            binding.tvStatus.text = progress.message

            when (progress.step) {
                Step.READING -> {
                    setStep(binding.step1.root, "⏳", "Read File",      "Processing…", true)
                    setStep(binding.step2.root, "🔍", "OCR Extraction", "Pending")
                    setStep(binding.step3.root, "📊", "Generate Excel", "Pending")
                }
                Step.OCR -> {
                    setStep(binding.step1.root, "✅", "Read File",      "Done")
                    setStep(binding.step2.root, "⏳", "OCR Extraction", "Processing…", true)
                    setStep(binding.step3.root, "📊", "Generate Excel", "Pending")
                }
                Step.PARSING, Step.WRITING -> {
                    setStep(binding.step1.root, "✅", "Read File",      "Done")
                    setStep(binding.step2.root, "✅", "OCR Extraction", "Done")
                    setStep(binding.step3.root, "⏳", "Generate Excel", "Processing…", true)
                }
                Step.DONE -> {
                    setStep(binding.step1.root, "✅", "Read File",      "Done")
                    setStep(binding.step2.root, "✅", "OCR Extraction", "Done")
                    setStep(binding.step3.root, "✅", "Generate Excel", "Done")
                }
                Step.ERROR -> {
                    binding.btnConvert.isEnabled = selectedUri != null
                }
            }
        }

        vm.result.observe(this) { result ->
            result ?: return@observe
            vm.clearResult()   // prevent re-delivery on rotation

            val intent = Intent(this, ResultActivity::class.java).apply {
                putExtra(ResultActivity.EXTRA_FILE_PATH,  result.excelFilePath)
                putExtra(ResultActivity.EXTRA_ROW_COUNT,  result.rowCount)
                putExtra(ResultActivity.EXTRA_COL_COUNT,  result.columnCount)
                putExtra(ResultActivity.EXTRA_PAGE_COUNT, result.pageCount)
                putExtra(ResultActivity.EXTRA_DOC_TYPE,   result.documentType.name)
            }
            startActivity(intent)
            binding.btnConvert.isEnabled = true
            binding.layoutProgress.visibility = View.GONE
            setupStepLabels()
        }

        vm.error.observe(this) { error ->
            error ?: return@observe
            vm.clearError()

            binding.btnConvert.isEnabled = selectedUri != null
            MaterialAlertDialogBuilder(this)
                .setTitle("Conversion Error")
                .setMessage(error)
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun handleFileSelected(uri: Uri) {
        val mime = contentResolver.getType(uri) ?: ""
        if (!mime.startsWith("image/") && mime != "application/pdf") {
            showSnackbar("Please select a PDF or image file.")
            return
        }
        selectedUri  = uri
        selectedMime = mime

        val cursor = contentResolver.query(uri, null, null, null, null)
        val name = cursor?.use {
            val idx = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            it.moveToFirst(); it.getString(idx)
        } ?: uri.lastPathSegment ?: "Selected file"

        binding.tvFileName.text = name
        binding.tvFileType.text = if (mime == "application/pdf") "PDF Document" else "Image File"

        if (mime.startsWith("image/")) {
            binding.ivPreview.setImageResource(R.drawable.ic_document)
        }else{
            binding.ivPreview.setImageResource(R.drawable.ic_pdf)
        }

        binding.btnConvert.isEnabled = true
        binding.layoutProgress.visibility = View.GONE
        setupStepLabels()
    }

    private fun setStep(view: View, icon: String, label: String, status: String, active: Boolean = false) {
        view.findViewById<TextView>(R.id.ivStepIcon)?.text  = icon
        view.findViewById<TextView>(R.id.tvStepLabel)?.text = label
        view.findViewById<TextView>(R.id.tvStepStatus)?.text = status

        val color = when {
            status == "Done" -> ContextCompat.getColor(this, R.color.accent)
            active           -> ContextCompat.getColor(this, R.color.white)
            else             -> ContextCompat.getColor(this, R.color.text_secondary)
        }
        view.findViewById<TextView>(R.id.tvStepLabel)?.setTextColor(color)
        view.findViewById<TextView>(R.id.tvStepStatus)?.setTextColor(color)
    }

    private fun showSnackbar(msg: String) {
        Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG).show()
    }
}