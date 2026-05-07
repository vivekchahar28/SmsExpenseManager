package com.example.expenseapp

import java.util.Locale

object PromotionalDetector {

    private val strongPromoPhrases = listOf(
        "special package",
        "exclusive offer",
        "limited time",
        "limited period",
        "festive offer",
        "grab now",
        "act now",
        "click here",
        "pre-approved",
        "pre approved",
        "you have won",
        "you've won",
        "congratulations",
        "cashback up to",
        "cashback upto",
        "upgrade to",
        "free trial",
        "personal loan offer",
        "credit card offer",
        "apply now",
        "don't miss",
        "dont miss",
        "last chance",
        "special deal",
        "promotional",
        "marketing",
        "unsubscribe",
        "stop to",
        "sms pack",
        "data pack",
        "recharge now",
        "extra benefits",
        "just for you",
        "selected customers",
        "premium residences",
        "premium land",
        "book now",
        "presenting tower",
        "unlock",
        "legacy address",
        "starting rs",
        "starting inr",
        "bhk @",
        "2&3 bhk",
        "abhinandan lodha",
        "house of abhinandan"
    )

    private val weakPromoPhrases = listOf(
        "offer", "deal", "sale", "discount", "coupon", "cashback", "reward", "win", "winner", "promo"
    )

    private val transactionalMarkers = listOf(
        "debited", "credited", "spent", "paid", "txn", "transaction", "a/c", "card", "upi", "utr",
        "available balance", "avl bal", "if not you", "call", "sms block", "alert", "bank"
    )

    /**
     * Heuristic: strong promo language in the body, and/or sender patterns that often
     * indicate marketing headers (e.g. hyphenated IDs with a promotional segment).
     */
    fun isLikelyPromotional(body: String, smsAddress: String?): Boolean {
        val lower = body.lowercase(Locale.getDefault())
        val strongHits = strongPromoPhrases.count { lower.contains(it) }
        val weakHits = weakPromoPhrases.count { lower.contains(it) }
        val txnHits = transactionalMarkers.count { lower.contains(it) }
        val senderPromo = senderLooksPromotional(smsAddress)

        if (strongHits >= 2) return true
        if (strongHits >= 1 && txnHits <= 1) return true
        if (senderPromo && (strongHits >= 1 || weakHits >= 2) && txnHits <= 2) return true
        if (senderPromo && txnHits == 0) return true
        return false
    }

    fun senderLooksPromotional(address: String?): Boolean {
        if (address.isNullOrBlank()) return false
        val u = address.uppercase(Locale.getDefault()).trim()
        // DLT marketing: trailing space + P (e.g. HOABLM P, HOABLI P)
        if (Regex("\\sP\\.?$").containsMatchIn(u)) return true
        if (u.endsWith(" P") || u.endsWith(" P.")) return true
        // Examples seen on DLT headers: AD-XXXX, PM-XXXX; "P" segment after operator prefix.
        if (Regex("^[A-Z]{1,3}-P[A-Z0-9]").containsMatchIn(u)) return true
        if (u.startsWith("P-")) return true
        if (Regex("-P[A-Z]{2,}").containsMatchIn(u)) return true
        if (Regex("(PROMO|OFFER|DEAL|SALE)").containsMatchIn(u)) return true
        return false
    }
}
