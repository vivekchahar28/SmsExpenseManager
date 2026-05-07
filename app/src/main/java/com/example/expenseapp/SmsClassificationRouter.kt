package com.example.expenseapp

import java.util.Locale

enum class SmsIntent {
    TRANSACTIONAL,
    PROMOTIONAL,
    UNCERTAIN
}

/**
 * Routes SMS into transactional vs promotional before amount parsing (heuristics only).
 * A bundled TFLite model can be reintroduced later when [assets/intent_classifier.tflite] exists.
 */
object SmsClassificationRouter {

    fun classify(body: String, smsAddress: String?): SmsIntent {
        return classifyHeuristic(body, smsAddress)
    }

    fun classifyHeuristic(body: String, smsAddress: String?): SmsIntent {
        val lower = body.lowercase(Locale.getDefault())
        if (hasStrongBankTransactional(lower)) return SmsIntent.TRANSACTIONAL

        if (PromotionalDetector.senderLooksPromotional(smsAddress)) return SmsIntent.PROMOTIONAL
        if (PromotionalDetector.isLikelyPromotional(body, smsAddress)) return SmsIntent.PROMOTIONAL
        if (hasStrongMarketingOnly(lower)) return SmsIntent.PROMOTIONAL

        return SmsIntent.UNCERTAIN
    }

    fun hasStrongBankTransactional(lower: String): Boolean {
        if (Regex("\\bdebited\\b").containsMatchIn(lower)) return true
        if (Regex("\\bcredited\\b").containsMatchIn(lower) && Regex("a/c|account|card|upi").containsMatchIn(lower)) return true
        if (Regex("\\bdeducted\\b").containsMatchIn(lower)) return true
        if (Regex("\\bspent\\b").containsMatchIn(lower) && Regex("card|bank|a/c|account|upi|inr\\s").containsMatchIn(lower)) return true
        if (Regex("\\bsent\\b").containsMatchIn(lower) && Regex("upi|vpa|transfer|inr\\s").containsMatchIn(lower)) return true
        if (Regex("\\bpaid\\b").containsMatchIn(lower) && Regex("rs\\.?|inr|card|order|merchant|upi").containsMatchIn(lower)) return true
        if (Regex("\\butr\\b|\\brrn\\b|txn\\s*id|reference\\s*no").containsMatchIn(lower)) return true
        if (Regex("avl\\.?\\s*limit|available\\s*balance|available\\s*limit").containsMatchIn(lower)) return true
        if (Regex("if not you|sms block|wrong transaction").containsMatchIn(lower)) return true
        if (Regex("\\bdr\\.?\\s*card|\\bdr/\\s*cr|\\bac\\s*debited").containsMatchIn(lower)) return true
        if (Regex("\\btransfer\\b|\\btransferred\\b|\\badded\\b|\\bfunds?\\b").containsMatchIn(lower) && Regex("zerodha|groww|upstox|mutual\\s*fund|investment|sip").containsMatchIn(lower)) return true
        return false
    }

    private fun hasStrongMarketingOnly(lower: String): Boolean {
        val markers = listOf(
            "book now", "presenting", "premium land", "premium residences", "bhk", "unlock",
            "legacy address", "wa.link", "http://", "https://", "www.", "lodha", "tower ",
            "residences", "starting rs", "starting inr", "xm1.in", "click ", "sms to",
            "5-star", "five star", "abhinandan"
        )
        val hits = markers.count { lower.contains(it) }
        return hits >= 2 || (hits >= 1 && !hasStrongBankTransactional(lower))
    }
}
