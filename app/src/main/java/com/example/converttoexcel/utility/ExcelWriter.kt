package com.example.converttoexcel.utility

import com.example.converttoexcel.data.model.DocumentType
import org.apache.poi.ss.usermodel.*
import org.apache.poi.ss.util.CellRangeAddress
import org.apache.poi.xssf.usermodel.*
import java.text.SimpleDateFormat
import java.util.*

class ExcelWriter {

    /**
     * Builds the workbook and returns the raw bytes.
     * Saving to disk is handled by the ViewModel (which chooses MediaStore vs File
     * depending on API level).
     */
    fun writeToBytes(
        rows: List<List<String>>,
        documentType: DocumentType,
        sourceFileName: String
    ): ByteArray {
        val workbook = XSSFWorkbook()
        when (documentType) {
            DocumentType.INVOICE        -> writeInvoice(workbook, rows, sourceFileName)
            DocumentType.BANK_STATEMENT -> writeBankStatement(workbook, rows, sourceFileName)
        }
        val out = java.io.ByteArrayOutputStream()
        workbook.write(out)
        workbook.close()
        return out.toByteArray()
    }

    // ─────────────────────────────────────────────────────────────────────
    // INVOICE SHEET
    // ─────────────────────────────────────────────────────────────────────
    private fun writeInvoice(wb: XSSFWorkbook, rows: List<List<String>>, sourceFile: String) {
        val sheet = wb.createSheet("Invoice Data")
        val lastCol = InvoiceParser.HEADERS.size - 1

        // Title
        val titleStyle = makeTitleStyle(wb, IndexedColors.DARK_TEAL)
        sheet.createRow(0).also { r ->
            r.heightInPoints = 28f
            r.createCell(0).also { c ->
                c.setCellValue("INVOICE REGISTER")
                c.cellStyle = titleStyle
            }
        }
        sheet.addMergedRegion(CellRangeAddress(0, 0, 0, lastCol))

        // Sub-title
        val subStyle = makeSubTitleStyle(wb)
        sheet.createRow(1).also { r ->
            r.heightInPoints = 18f
            r.createCell(0).also { c ->
                c.setCellValue("Source: $sourceFile  |  Generated: ${stamp()}")
                c.cellStyle = subStyle
            }
        }
        sheet.addMergedRegion(CellRangeAddress(1, 1, 0, lastCol))

        sheet.createRow(2).heightInPoints = 6f

        // Header row
        val headerStyle = makeHeaderStyle(wb, IndexedColors.TEAL)
        sheet.createRow(3).also { r ->
            r.heightInPoints = 22f
            InvoiceParser.HEADERS.forEachIndexed { col, h ->
                r.createCell(col).also { c ->
                    c.setCellValue(h)
                    c.cellStyle = headerStyle
                }
            }
        }

        // Numeric columns: QTY(5), Rate(6), Taxable(7), IGST(8), CGST(9), SGST(10), Total(11)
        val numericCols = setOf(5, 6, 7, 8, 9, 10, 11)
        val evenStyle = makeDataStyle(wb, false)
        val oddStyle  = makeDataStyle(wb, true)
        val amtEven   = makeAmountStyle(wb, false)
        val amtOdd    = makeAmountStyle(wb, true)

        rows.forEachIndexed { rowIdx, rowData ->
            val excelRow = sheet.createRow(4 + rowIdx)
            excelRow.heightInPoints = 18f
            val odd = rowIdx % 2 == 1
            InvoiceParser.HEADERS.indices.forEach { col ->
                val cell  = excelRow.createCell(col)
                val value = rowData.getOrElse(col) { "" }
                if (col in numericCols && value.isNotEmpty()) {
                    val num = value.replace(",", "").toDoubleOrNull()
                    if (num != null) {
                        cell.setCellValue(num)
                        cell.cellStyle = if (odd) amtOdd else amtEven
                    } else {
                        cell.setCellValue(value)
                        cell.cellStyle = if (odd) oddStyle else evenStyle
                    }
                } else {
                    cell.setCellValue(value)
                    cell.cellStyle = if (odd) oddStyle else evenStyle
                }
            }
        }

        // Totals row
        if (rows.isNotEmpty()) {
            val totalRowIdx = 4 + rows.size
            val totalRow    = sheet.createRow(totalRowIdx)
            totalRow.heightInPoints = 20f
            val lblStyle = makeTotalLabelStyle(wb)
            val valStyle = makeTotalValueStyle(wb)

            totalRow.createCell(0).also { c ->
                c.setCellValue("TOTAL")
                c.cellStyle = lblStyle
            }
            sheet.addMergedRegion(CellRangeAddress(totalRowIdx, totalRowIdx, 0, 6))

            val dataStart = 5   // Excel row 5 (1-indexed)
            val dataEnd   = 4 + rows.size
            listOf(7, 8, 9, 10, 11).forEach { col ->
                totalRow.createCell(col).also { c ->
                    c.setCellFormula("SUM(${colLetter(col)}${dataStart}:${colLetter(col)}${dataEnd})")
                    c.cellStyle = valStyle
                }
            }
        }

        // Column widths
        intArrayOf(4000, 3500, 7000, 5500, 3500, 2500, 3500, 5000, 4000, 4000, 4000, 4500)
            .forEachIndexed { col, w -> sheet.setColumnWidth(col, w) }

        sheet.createFreezePane(0, 4)
    }

    // ─────────────────────────────────────────────────────────────────────
    // BANK STATEMENT SHEET
    // ─────────────────────────────────────────────────────────────────────
    private fun writeBankStatement(wb: XSSFWorkbook, rows: List<List<String>>, sourceFile: String) {
        val sheet   = wb.createSheet("Bank Statement")
        val lastCol = BankStatementParser.HEADERS.size - 1

        // Title
        val titleStyle = makeTitleStyle(wb, IndexedColors.DARK_BLUE)
        sheet.createRow(0).also { r ->
            r.heightInPoints = 28f
            r.createCell(0).also { c ->
                c.setCellValue("BANK STATEMENT")
                c.cellStyle = titleStyle
            }
        }
        sheet.addMergedRegion(CellRangeAddress(0, 0, 0, lastCol))

        // Sub-title
        val subStyle = makeSubTitleStyle(wb)
        sheet.createRow(1).also { r ->
            r.heightInPoints = 18f
            r.createCell(0).also { c ->
                c.setCellValue("Source: $sourceFile  |  Generated: ${stamp()}")
                c.cellStyle = subStyle
            }
        }
        sheet.addMergedRegion(CellRangeAddress(1, 1, 0, lastCol))

        sheet.createRow(2).heightInPoints = 6f

        // Header row
        val headerStyle = makeHeaderStyle(wb, IndexedColors.DARK_BLUE)
        sheet.createRow(3).also { r ->
            r.heightInPoints = 22f
            BankStatementParser.HEADERS.forEachIndexed { col, h ->
                r.createCell(col).also { c ->
                    c.setCellValue(h)
                    c.cellStyle = headerStyle
                }
            }
        }

        val evenStyle     = makeDataStyle(wb, false)
        val oddStyle      = makeDataStyle(wb, true)
        val amtEven       = makeAmountStyle(wb, false)
        val amtOdd        = makeAmountStyle(wb, true)
        val debitEven     = makeDebitStyle(wb, false)
        val debitOdd      = makeDebitStyle(wb, true)
        val creditEven    = makeCreditStyle(wb, false)
        val creditOdd     = makeCreditStyle(wb, true)

        rows.forEachIndexed { rowIdx, rowData ->
            val excelRow = sheet.createRow(4 + rowIdx)
            excelRow.heightInPoints = 18f
            val odd = rowIdx % 2 == 1

            BankStatementParser.HEADERS.indices.forEach { col ->
                val cell  = excelRow.createCell(col)
                val value = rowData.getOrElse(col) { "" }

                when (col) {
                    3 -> { // Debit — red tint
                        val num = value.replace(",", "").toDoubleOrNull()
                        if (num != null && num > 0) {
                            cell.setCellValue(num)
                            cell.cellStyle = if (odd) debitOdd else debitEven
                        } else {
                            cell.setCellValue(value)
                            cell.cellStyle = if (odd) oddStyle else evenStyle
                        }
                    }
                    4 -> { // Credit — green tint
                        val num = value.replace(",", "").toDoubleOrNull()
                        if (num != null && num > 0) {
                            cell.setCellValue(num)
                            cell.cellStyle = if (odd) creditOdd else creditEven
                        } else {
                            cell.setCellValue(value)
                            cell.cellStyle = if (odd) oddStyle else evenStyle
                        }
                    }
                    5 -> { // Balance
                        val num = value.replace(",", "").toDoubleOrNull()
                        if (num != null) {
                            cell.setCellValue(num)
                            cell.cellStyle = if (odd) amtOdd else amtEven
                        } else {
                            cell.setCellValue(value)
                            cell.cellStyle = if (odd) oddStyle else evenStyle
                        }
                    }
                    else -> {
                        cell.setCellValue(value)
                        cell.cellStyle = if (odd) oddStyle else evenStyle
                    }
                }
            }
        }

        // Totals row — use colLetter() everywhere, no hardcoded "D"/"E"/"F"
        if (rows.isNotEmpty()) {
            val totalRowIdx = 4 + rows.size
            val totalRow    = sheet.createRow(totalRowIdx)
            totalRow.heightInPoints = 20f
            val lblStyle = makeTotalLabelStyle(wb)
            val valStyle = makeTotalValueStyle(wb)

            totalRow.createCell(0).also { c ->
                c.setCellValue("TOTAL")
                c.cellStyle = lblStyle
            }
            sheet.addMergedRegion(CellRangeAddress(totalRowIdx, totalRowIdx, 0, 2))

            val dataStart = 5
            val dataEnd   = 4 + rows.size

            // Debit total (col 3 = D)
            totalRow.createCell(3).also { c ->
                c.setCellFormula("SUM(${colLetter(3)}${dataStart}:${colLetter(3)}${dataEnd})")
                c.cellStyle = valStyle
            }
            // Credit total (col 4 = E)
            totalRow.createCell(4).also { c ->
                c.setCellFormula("SUM(${colLetter(4)}${dataStart}:${colLetter(4)}${dataEnd})")
                c.cellStyle = valStyle
            }
            // Closing balance = last balance cell (col 5 = F)
            totalRow.createCell(5).also { c ->
                c.setCellFormula("${colLetter(5)}${dataEnd}")
                c.cellStyle = valStyle
            }
        }

        // Column widths
        intArrayOf(3500, 9000, 4000, 4500, 4500, 4500)
            .forEachIndexed { col, w -> sheet.setColumnWidth(col, w) }

        sheet.createFreezePane(0, 4)
    }

    // ─────────────────────────────────────────────────────────────────────
    // STYLE HELPERS (unchanged from original)
    // ─────────────────────────────────────────────────────────────────────

    private fun stamp() = SimpleDateFormat("dd-MMM-yyyy HH:mm", Locale.getDefault()).format(Date())

    private fun makeTitleStyle(wb: XSSFWorkbook, bgColor: IndexedColors): XSSFCellStyle {
        val style = wb.createCellStyle()
        style.fillForegroundColor = bgColor.index
        style.fillPattern = FillPatternType.SOLID_FOREGROUND
        style.alignment = HorizontalAlignment.CENTER
        style.verticalAlignment = VerticalAlignment.CENTER
        val font = wb.createFont(); font.bold = true; font.color = IndexedColors.WHITE.index; font.fontHeightInPoints = 16
        style.setFont(font)
        return style
    }

    private fun makeSubTitleStyle(wb: XSSFWorkbook): XSSFCellStyle {
        val style = wb.createCellStyle()
        style.fillForegroundColor = IndexedColors.GREY_25_PERCENT.index
        style.fillPattern = FillPatternType.SOLID_FOREGROUND
        style.alignment = HorizontalAlignment.CENTER
        val font = wb.createFont(); font.italic = true; font.fontHeightInPoints = 9; font.color = IndexedColors.DARK_BLUE.index
        style.setFont(font)
        return style
    }

    private fun makeHeaderStyle(wb: XSSFWorkbook, bgColor: IndexedColors): XSSFCellStyle {
        val style = wb.createCellStyle()
        style.fillForegroundColor = bgColor.index
        style.fillPattern = FillPatternType.SOLID_FOREGROUND
        style.alignment = HorizontalAlignment.CENTER
        style.verticalAlignment = VerticalAlignment.CENTER
        style.wrapText = true
        val font = wb.createFont(); font.bold = true; font.color = IndexedColors.WHITE.index; font.fontHeightInPoints = 11
        style.setFont(font)
        setBorder(style, BorderStyle.THIN, IndexedColors.WHITE)
        return style
    }

    private fun makeDataStyle(wb: XSSFWorkbook, odd: Boolean): XSSFCellStyle {
        val style = wb.createCellStyle()
        if (odd) { style.fillForegroundColor = IndexedColors.LIGHT_TURQUOISE.index; style.fillPattern = FillPatternType.SOLID_FOREGROUND }
        style.alignment = HorizontalAlignment.LEFT
        style.verticalAlignment = VerticalAlignment.CENTER
        val font = wb.createFont(); font.fontHeightInPoints = 10; style.setFont(font)
        setBorder(style, BorderStyle.THIN, IndexedColors.GREY_25_PERCENT)
        return style
    }

    private fun makeAmountStyle(wb: XSSFWorkbook, odd: Boolean): XSSFCellStyle {
        val style = makeDataStyle(wb, odd)
        style.alignment = HorizontalAlignment.RIGHT
        style.dataFormat = wb.createDataFormat().getFormat("#,##0.00")
        return style
    }

    private fun makeDebitStyle(wb: XSSFWorkbook, odd: Boolean): XSSFCellStyle {
        val style = makeAmountStyle(wb, odd)
        val font = wb.createFont(); font.color = IndexedColors.RED.index; font.fontHeightInPoints = 10; style.setFont(font)
        return style
    }

    private fun makeCreditStyle(wb: XSSFWorkbook, odd: Boolean): XSSFCellStyle {
        val style = makeAmountStyle(wb, odd)
        val font = wb.createFont(); font.color = IndexedColors.DARK_GREEN.index; font.fontHeightInPoints = 10; style.setFont(font)
        return style
    }

    private fun makeTotalLabelStyle(wb: XSSFWorkbook): XSSFCellStyle {
        val style = wb.createCellStyle()
        style.fillForegroundColor = IndexedColors.GREY_50_PERCENT.index
        style.fillPattern = FillPatternType.SOLID_FOREGROUND
        style.alignment = HorizontalAlignment.RIGHT
        val font = wb.createFont(); font.bold = true; font.color = IndexedColors.WHITE.index; font.fontHeightInPoints = 11; style.setFont(font)
        setBorder(style, BorderStyle.MEDIUM, IndexedColors.BLACK)
        return style
    }

    private fun makeTotalValueStyle(wb: XSSFWorkbook): XSSFCellStyle {
        val style = wb.createCellStyle()
        style.fillForegroundColor = IndexedColors.GREY_50_PERCENT.index
        style.fillPattern = FillPatternType.SOLID_FOREGROUND
        style.alignment = HorizontalAlignment.RIGHT
        style.dataFormat = wb.createDataFormat().getFormat("#,##0.00")
        val font = wb.createFont(); font.bold = true; font.color = IndexedColors.WHITE.index; font.fontHeightInPoints = 11; style.setFont(font)
        setBorder(style, BorderStyle.MEDIUM, IndexedColors.BLACK)
        return style
    }

    private fun setBorder(style: XSSFCellStyle, border: BorderStyle, color: IndexedColors) {
        style.borderTop = border; style.borderBottom = border
        style.borderLeft = border; style.borderRight = border
        style.topBorderColor = color.index; style.bottomBorderColor = color.index
        style.leftBorderColor = color.index; style.rightBorderColor = color.index
    }

    private fun colLetter(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) { val r = (n - 1) % 26; sb.insert(0, 'A' + r); n = (n - 1) / 26 }
        return sb.toString()
    }
}