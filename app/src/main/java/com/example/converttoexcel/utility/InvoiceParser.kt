package com.example.converttoexcel.utility

import android.graphics.Rect
import com.google.mlkit.vision.text.Text

/**
 * Invoice columns:
 * Invoice No | Date | Supplier | GST No | HSN Code | QTY | Rate | Taxable Amount | IGST | CGST | SGST | Total
 *
 * Strategy:
 * 1. Extract header fields (invoice no, date, supplier, GST) from the full page text once.
 * 2. Locate the item table by finding the header row (S.N. / Description / HSN).
 * 3. Parse each item line below the table header using X-position column buckets.
 * 4. Extract tax fields (CGST, SGST, IGST, Taxable, Total) from the footer region.
 * 5. Produce one Excel row per line item, carrying the invoice-level fields across all items.
 */
class InvoiceParser {

    companion object {
        val HEADERS = listOf(
            "Invoice No", "Date", "Supplier", "GST No",
            "HSN Code", "QTY", "Rate", "Taxable Amount",
            "IGST", "CGST", "SGST", "Total"
        )

        // ── Header-level patterns ──────────────────────────────────────────
        private val INVOICE_NO = Regex(
            """(?:invoice\s*(?:no|number|#|num)?[\s:.\-]*)([\w\-/]+)""",
            RegexOption.IGNORE_CASE
        )
        private val DATE_PAT = Regex(
            """(\d{1,2}[/\-.]\d{1,2}[/\-.]\d{2,4}|\d{4}[/\-.]\d{1,2}[/\-.]\d{1,2})"""
        )
        private val GST_PAT = Regex(
            """(\d{2}[A-Z]{5}\d{4}[A-Z][A-Z\d]Z[A-Z\d])"""
        )

        // ── Tax-line patterns (footer area) ───────────────────────────────
        private val IGST_PAT  = Regex("""igst[\s@%\d.]*?([\d,]+\.\d{1,2})""", RegexOption.IGNORE_CASE)
        private val CGST_PAT  = Regex("""cgst[\s@%\d.]*?([\d,]+\.\d{1,2})""", RegexOption.IGNORE_CASE)
        private val SGST_PAT  = Regex("""sgst[\s@%\d.]*?([\d,]+\.\d{1,2})""", RegexOption.IGNORE_CASE)
        private val TAXABLE_PAT = Regex("""taxable\s*(?:amt|amount)?[\s:.\-]*([\d,]+\.\d{1,2})""", RegexOption.IGNORE_CASE)
        private val TOTAL_PAT = Regex("""(?:grand\s*)?total[\s:`\-]*([\d,]+\.\d{0,2})""", RegexOption.IGNORE_CASE)

        // ── Item table column header keywords ─────────────────────────────
        private val TABLE_HEADER_WORDS = setOf("s.n", "sn", "sr", "description", "goods", "hsn", "qty", "unit", "price", "amount")

        // ── Amount pattern used in item rows ──────────────────────────────
        private val AMOUNT_PAT = Regex("""[\d,]+\.\d{2}""")
        private val INT_PAT    = Regex("""^\d+(\.\d+)?$""")
    }

    fun parse(ocrPages: List<Text>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        for (page in ocrPages) {
            rows.addAll(parsePage(page))
        }
        return rows
    }

    // ─────────────────────────────────────────────────────────────────────
    private fun parsePage(page: Text): List<List<String>> {
        val fullText = page.text

        // 1. Extract invoice-level header fields
        val invoiceNo = INVOICE_NO.find(fullText)?.groupValues?.getOrNull(1)?.trim() ?: ""
        val date      = DATE_PAT.find(fullText)?.value ?: ""
        val supplier  = extractSupplier(fullText)

        // There can be two GST numbers (supplier + buyer). Take the first one as supplier GST.
        val gstNos    = GST_PAT.findAll(fullText).map { it.value }.toList()
        val supplierGst = gstNos.firstOrNull() ?: ""

        // 2. Extract tax summary values from the footer (last 30% of text)
        val lines = fullText.lines()
        val footerText = lines.takeLast((lines.size * 0.4).toInt().coerceAtLeast(10)).joinToString("\n")
        val taxable = TAXABLE_PAT.find(footerText)?.groupValues?.getOrNull(1) ?: ""
        val igst    = IGST_PAT.find(footerText)?.groupValues?.getOrNull(1) ?: ""
        val cgst    = CGST_PAT.find(footerText)?.groupValues?.getOrNull(1) ?: ""
        val sgst    = SGST_PAT.find(footerText)?.groupValues?.getOrNull(1) ?: ""
        val total   = TOTAL_PAT.find(footerText)?.groupValues?.getOrNull(1) ?: ""

        // 3. Find item rows from the bounding-box layout
        val items = extractItemRows(page)

        return if (items.isEmpty()) {
            // Fallback: produce a single summary row if no line items found
            listOf(listOf(invoiceNo, date, supplier, supplierGst, "", "", "", taxable, igst, cgst, sgst, total))
        } else {
            items.mapIndexed { idx, item ->
                listOf(
                    if (idx == 0) invoiceNo else "",   // Invoice No only on first row
                    if (idx == 0) date else "",
                    if (idx == 0) supplier else "",
                    if (idx == 0) supplierGst else "",
                    item.hsn,
                    item.qty,
                    item.rate,
                    if (idx == items.size - 1) taxable else item.amount,  // last row gets total taxable
                    if (idx == items.size - 1) igst else "",
                    if (idx == items.size - 1) cgst else "",
                    if (idx == items.size - 1) sgst else "",
                    if (idx == items.size - 1) total else item.amount
                )
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────
    private data class ItemRow(val description: String, val hsn: String, val qty: String, val rate: String, val amount: String)

    /**
     * Uses bounding boxes to detect the item table.
     * Steps:
     *  a) Collect all word boxes, sort by Y then X.
     *  b) Find the table header line (contains "hsn" or "description" keywords).
     *  c) Below the header, identify item lines until we hit a tax/total line.
     *  d) For each item line, assign words to columns by X-position relative to header columns.
     */
    private fun extractItemRows(page: Text): List<ItemRow> {
        data class WordBox(val text: String, val rect: Rect)

        // Collect every word with its bounding box
        val words = mutableListOf<WordBox>()
        for (block in page.textBlocks) {
            for (line in block.lines) {
                for (el in line.elements) {
                    el.boundingBox?.let { words.add(WordBox(el.text, it)) }
                }
            }
        }
        if (words.isEmpty()) return emptyList()

        // Group into visual lines by Y proximity (within 18px = same line)
        words.sortWith(compareBy({ it.rect.centerY() }, { it.rect.centerX() }))
        val visualLines = mutableListOf<MutableList<WordBox>>()
        for (w in words) {
            val last = visualLines.lastOrNull()
            if (last == null || kotlin.math.abs(w.rect.centerY() - last[0].rect.centerY()) > 18) {
                visualLines.add(mutableListOf(w))
            } else {
                last.add(w)
            }
        }

        // Find the table header line index
        val headerLineIdx = visualLines.indexOfFirst { line ->
            val joined = line.joinToString(" ") { it.text }.lowercase()
            TABLE_HEADER_WORDS.count { joined.contains(it) } >= 2
        }
        if (headerLineIdx < 0) return emptyList()

        // Detect column X boundaries from the header line
        // Expected columns: S.N | Description | HSN | QTY | Unit | Price | Amount
        // We care about: HSN (col 2), QTY (col 3), Price (col 5), Amount (col 6)
        val headerLine  = visualLines[headerLineIdx]
        val pageWidth   = words.maxOf { it.rect.right }.toFloat().coerceAtLeast(1f)

        // Derive approximate column splits from header word X positions
        val hsnX    = headerLine.firstOrNull { it.text.equals("HSN", ignoreCase = true) || it.text.equals("HSN/SAC", ignoreCase = true) }?.rect?.centerX()?.toFloat()
        val qtyX    = headerLine.firstOrNull { it.text.equals("Qty.", ignoreCase = true) || it.text.equals("QTY", ignoreCase = true) }?.rect?.centerX()?.toFloat()
        val priceX  = headerLine.firstOrNull { it.text.equals("Price", ignoreCase = true) || it.text.equals("Rate", ignoreCase = true) }?.rect?.centerX()?.toFloat()
        val amtX    = headerLine.firstOrNull { it.text.equals("Amount", ignoreCase = true) }?.rect?.centerX()?.toFloat()

        // Fallback to percentage-based splits if header words not found
        val hsnBoundary   = hsnX   ?: (pageWidth * 0.42f)
        val qtyBoundary   = qtyX   ?: (pageWidth * 0.55f)
        val unitBoundary  = qtyBoundary + (pageWidth * 0.06f)
        val priceBoundary = priceX ?: (pageWidth * 0.70f)
        val amtBoundary   = amtX   ?: (pageWidth * 0.82f)

        // Footer marker: stop parsing items when we see tax/total keywords
        val stopWords = setOf("cgst", "sgst", "igst", "total", "tax", "rupees", "bank", "terms", "grand")

        val items = mutableListOf<ItemRow>()

        for (i in (headerLineIdx + 1) until visualLines.size) {
            val line = visualLines[i]
            val lineText = line.joinToString(" ") { it.text }.trim()
            val lower = lineText.lowercase()

            // Stop at footer
            if (stopWords.any { lower.startsWith(it) } || lower.contains("add :")) break

            // Skip empty or very short lines
            if (lineText.length < 3) continue

            // A valid item line must contain at least one number
            if (!lineText.any { it.isDigit() }) continue

            // Bucket words into columns by X centre
            val descWords   = mutableListOf<String>()
            val hsnWords    = mutableListOf<String>()
            val qtyWords    = mutableListOf<String>()
            val priceWords  = mutableListOf<String>()
            val amtWords    = mutableListOf<String>()

            for (w in line.sortedBy { it.rect.centerX() }) {
                val cx = w.rect.centerX().toFloat()
                when {
                    cx < hsnBoundary   -> descWords.add(w.text)
                    cx < qtyBoundary   -> hsnWords.add(w.text)
                    cx < unitBoundary  -> qtyWords.add(w.text)   // QTY
                    // skip "Unit" column (Pcs.)
                    cx < priceBoundary -> { /* unit — skip */ }
                    cx < amtBoundary   -> priceWords.add(w.text)
                    else               -> amtWords.add(w.text)
                }
            }

            val hsnVal   = hsnWords.joinToString("").trim()
            val qtyVal   = qtyWords.firstOrNull { INT_PAT.matches(it) } ?: qtyWords.joinToString("").trim()
            val rateVal  = AMOUNT_PAT.find(priceWords.joinToString(""))?.value ?: priceWords.joinToString("").trim()
            val amtVal   = AMOUNT_PAT.find(amtWords.joinToString(""))?.value ?: amtWords.joinToString("").trim()
            val descVal  = descWords.drop(1).joinToString(" ").trim() // drop the S.N. number

            // Only include rows that have at least an HSN or amount
            if (hsnVal.isEmpty() && amtVal.isEmpty()) continue

            items.add(ItemRow(descVal, hsnVal, qtyVal, rateVal, amtVal))
        }

        return items
    }

    // ─────────────────────────────────────────────────────────────────────
    private fun extractSupplier(text: String): String {
        // Try "M/s." prefix pattern
        val msPattern = Regex(
            """m[/\\]?s\.?\s*([A-Za-z][A-Za-z\s&.,]+?)(?:\n|gst|gstin|${'$'})""",
            RegexOption.IGNORE_CASE
        )
        msPattern.find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }

        // Fallback: the first ALL-CAPS line that isn't "TAX INVOICE" is usually the company name
        for (line in text.lines()) {
            val trimmed = line.trim()
            if (trimmed.length > 4 &&
                trimmed == trimmed.uppercase() &&
                !trimmed.contains("INVOICE") &&
                !trimmed.contains("GSTIN") &&
                !trimmed.contains("COPY")) {
                return trimmed
            }
        }
        return ""
    }

}