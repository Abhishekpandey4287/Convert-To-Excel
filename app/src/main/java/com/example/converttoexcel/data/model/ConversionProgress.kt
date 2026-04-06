package com.example.converttoexcel.data.model

data class ConversionProgress(
    val step: Step,
    val progress: Int,
    val message: String
) {
    enum class Step { READING, OCR, PARSING, WRITING, DONE, ERROR }
}