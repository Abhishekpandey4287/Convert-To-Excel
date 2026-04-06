package com.example.converttoexcel.utility

import android.graphics.Rect
import com.google.mlkit.vision.text.Text

/**
 * Bank Statement columns:
 * Date | Narration | Cheque No | Debit | Credit | Balance
 */
class BankStatementParser {

    companion object {
        val HEADERS = listOf("Date", "Narration", "Cheque No", "Debit", "Credit", "Balance")

        private val DATE_PATTERN = Regex(
            """(\d{1,2}[/\-\.]\d{1,2}[/\-\.]\d{2,4}|\d{4}[/\-\.]\d{1,2}[/\-\.]\d{1,2}|\d{1,2}\s+(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\s+\d{2,4})""",
            RegexOption.IGNORE_CASE
        )
        private val AMOUNT_PATTERN = Regex("""[\d,]+\.\d{2}""")
        private val CHEQUE_PATTERN = Regex(
            """(?:chq?\.?|cheque[\s#:]*|clg[\s#:]*)([\d]{5,12})""", RegexOption.IGNORE_CASE
        )

        private val HEADER_KEYWORDS = setOf(
            "date", "narration", "particulars", "description",
            "cheque", "debit", "credit", "balance", "dr", "cr",
            "transaction", "details", "amount", "chq", "ref"
        )
    }

    fun parse(ocrPages: List<Text>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var runningBalance = 0.0

        for (pageText in ocrPages) {
            val pageRows = extractTableRows(pageText, runningBalance)
            rows.addAll(pageRows.first)
            runningBalance = pageRows.second
        }

        return rows
    }

    private fun extractTableRows(pageText: Text, initialBalance: Double): Pair<List<List<String>>, Double> {
        data class WordBox(val text: String, val bounds: Rect)

        val allWords = mutableListOf<WordBox>()
        for (block in pageText.textBlocks) {
            for (line in block.lines) {
                for (element in line.elements) {
                    element.boundingBox?.let {
                        allWords.add(WordBox(element.text, it))
                    }
                }
            }
        }

        if (allWords.isEmpty()) return Pair(emptyList(), initialBalance)

        allWords.sortWith(compareBy({ it.bounds.centerY() }, { it.bounds.centerX() }))

        val pageWidth = allWords.maxOf { it.bounds.right }.toFloat()

        fun getColumnIndex(x: Int): Int {
            val pct = x / pageWidth
            return when {
                pct < 0.12f -> 0  // Date
                pct < 0.55f -> 1  // Narration
                pct < 0.68f -> 2  // Cheque No
                pct < 0.78f -> 3  // Debit
                pct < 0.88f -> 4  // Credit
                else -> 5         // Balance
            }
        }

        val lineGroups = mutableListOf<MutableList<WordBox>>()
        for (word in allWords) {
            val lastGroup = lineGroups.lastOrNull()
            if (lastGroup == null || kotlin.math.abs(word.bounds.centerY() - lastGroup[0].bounds.centerY()) > 25) {
                lineGroups.add(mutableListOf(word))
            } else {
                lastGroup.add(word)
            }
        }

        val rows = mutableListOf<List<String>>()
        var balance = initialBalance

        for (lineGroup in lineGroups) {
            val lineText = lineGroup.joinToString(" ") { it.text }
            val lowerLine = lineText.lowercase()

            // Skip header rows
            if (HEADER_KEYWORDS.any { lowerLine.contains(it) } &&
                !DATE_PATTERN.containsMatchIn(lineText)) continue

            // Must have a date to be a transaction row
            DATE_PATTERN.find(lineText) ?: continue

            val columnBuffers = Array(6) { StringBuilder() }
            for (word in lineGroup.sortedBy { it.bounds.centerX() }) {
                val col = getColumnIndex(word.bounds.centerX())
                if (columnBuffers[col].isNotEmpty()) columnBuffers[col].append(" ")
                columnBuffers[col].append(word.text)
            }

            val cols = Array(6) { "" }
            cols[0] = columnBuffers[0].toString().let { t ->
                DATE_PATTERN.find(t)?.value ?: t
            }
            cols[1] = columnBuffers[1].toString().trim()
            cols[2] = columnBuffers[2].toString().let { t ->
                CHEQUE_PATTERN.find(t)?.groupValues?.getOrNull(1)
                    ?: AMOUNT_PATTERN.find(t)?.value?.replace(".", "")?.takeLast(10)
                    ?: t.trim()
            }
            cols[3] = columnBuffers[3].toString().let { AMOUNT_PATTERN.find(it)?.value ?: "" }
            cols[4] = columnBuffers[4].toString().let { AMOUNT_PATTERN.find(it)?.value ?: "" }
            cols[5] = columnBuffers[5].toString().let { t ->
                val found = AMOUNT_PATTERN.find(t)?.value
                if (found != null) {
                    balance = found.replace(",", "").toDoubleOrNull() ?: balance
                    found
                } else {
                    val debit = cols[3].replace(",", "").toDoubleOrNull() ?: 0.0
                    val credit = cols[4].replace(",", "").toDoubleOrNull() ?: 0.0
                    balance = balance - debit + credit
                    if (balance != 0.0) String.format("%.2f", balance) else ""
                }
            }

            if (cols[0].isNotEmpty() || cols[1].isNotEmpty()) {
                rows.add(cols.toList())
            }
        }

        return Pair(rows, balance)
    }

        private fun cleanBalance(raw: String): String {
        // Remove ₹ symbol, leading/trailing spaces
        val cleaned = raw.replace("₹", "").replace("\u20B9", "").trim()
        // Extract the amount pattern
        val match = AMOUNT_PATTERN.find(cleaned)
        return match?.value ?: cleaned
    }
}
