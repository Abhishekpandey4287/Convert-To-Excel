package com.example.converttoexcel.data.model

data class ConversionResult(
    val excelFilePath: String,
    val rowCount: Int,
    val columnCount: Int,
    val pageCount: Int,
    val documentType: DocumentType  // Fixed: was incorrectly importing org.w3c.dom.DocumentType
)