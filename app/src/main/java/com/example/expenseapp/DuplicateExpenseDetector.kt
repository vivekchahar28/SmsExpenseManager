package com.example.expenseapp

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Flags expense pairs that look like the same underlying charge (e.g. "will be billed"
 * followed by the actual debit SMS) using date proximity, amount similarity, and text overlap.
 */
object DuplicateExpenseDetector {

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

    fun duplicateReviewIds(expenses: List<Expense>): Set<String> {
        if (expenses.size < 2) return emptySet()
        val sorted = expenses.sortedBy { parseDateMillis(it.date) ?: Long.MAX_VALUE }
        val flagged = mutableSetOf<String>()

        for (i in sorted.indices) {
            var j = i + 1
            while (j < sorted.size) {
                val dayDiff = calendarDaysBetween(sorted[i].date, sorted[j].date) ?: break
                if (dayDiff > 1) break

                if (amountsSimilar(sorted[i].amount, sorted[j].amount) &&
                    dayDiff in 0..1 &&
                    textsSimilar(sorted[i].raw, sorted[j].raw)
                ) {
                    flagged.add(sorted[i].id)
                    flagged.add(sorted[j].id)
                }
                j++
            }
        }
        return flagged
    }

    private fun parseDateMillis(dateStr: String): Long? =
        try {
            dateFormat.parse(dateStr)?.time
        } catch (_: Exception) {
            null
        }

    private fun calendarDaysBetween(a: String, b: String): Int? {
        val ma = parseDateMillis(a) ?: return null
        val mb = parseDateMillis(b) ?: return null
        val diffMs = kotlin.math.abs(mb - ma)
        return (diffMs / (24L * 60 * 60 * 1000)).toInt()
    }

    fun amountsSimilar(a: Double, b: Double): Boolean {
        if (a <= 0 || b <= 0) return false
        val diff = kotlin.math.abs(a - b)
        val rel = diff / maxOf(a, b)
        return rel <= 0.02 || diff <= 10.0
    }

    fun textsSimilar(a: String, b: String): Boolean {
        val ta = tokenize(a)
        val tb = tokenize(b)
        if (ta.isEmpty() || tb.isEmpty()) return false
        val inter = ta.intersect(tb.toSet()).size
        val union = ta.union(tb).size
        val jaccard = inter.toDouble() / union.toDouble()
        if (jaccard >= 0.35) return true
        val na = normalizeForContain(a)
        val nb = normalizeForContain(b)
        return na.length >= 24 && nb.length >= 24 && (na.contains(nb) || nb.contains(na))
    }

    private fun tokenize(s: String): List<String> {
        return s.lowercase(Locale.getDefault())
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.length > 2 }
            .filter { it !in STOPWORDS }
    }

    private fun normalizeForContain(s: String): String {
        return s.lowercase(Locale.getDefault())
            .replace(Regex("\\s+"), " ")
            .replace(Regex("[^a-z0-9 ]"), "")
            .trim()
    }

    private val STOPWORDS = setOf(
        "the", "and", "for", "you", "your", "has", "been", "with", "from", "this", "that",
        "are", "was", "will", "not", "our", "any", "may", "can", "its", "inc", "ltd"
    )
}
