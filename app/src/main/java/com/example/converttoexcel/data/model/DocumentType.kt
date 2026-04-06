package com.example.converttoexcel.data.model

enum class DocumentType(val displayName: String, val description: String) {
    INVOICE(
        "Invoice",
        "Invoice No, Date, Supplier, GST No, HSN Code, QTY, Rate, Taxable Amount, IGST, CGST, SGST, Total"
    ),
    BANK_STATEMENT(
        "Bank Statement",
        "Date, Narration, Cheque No, Debit, Credit, Balance"
    )
}