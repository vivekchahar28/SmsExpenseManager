package com.example.expenseapp

import java.text.SimpleDateFormat
import java.util.*
import java.util.regex.Pattern
import java.security.MessageDigest

data class Expense(
    val id: String,
    val amount: Double,
    val date: String,
    val source: String,
    val ruleCategory: String,
    val aiCategory: String,
    val paymentType: String,
    val raw: String,
    val smsAddress: String = "",
    val isPromotional: Boolean = false
)

object ExpenseParser {

    private val categories = mapOf(
        "Food" to listOf("zomato", "swiggy", "eatfit", "mcdonalds", "kfc", "dominos", "starbucks", "burgerking", "pizzahut", "freshmenu", "faasos", "haldiram", "chai", "restaurant", "cafe", "baker", "behrouz", "ovenstory", "box8", "fasos", "paradise", "rameshwaram", "tiffin", "mess", "lunch", "dinner", "breakfast"),
        "Grocery" to listOf("instamart", "blinkit", "zepto", "bigbasket", "dmart", "reliance", "sahakari", "more", "spencers", "naturebasket", "milk", "vegetable", "meat", "licious", "freshtohome", "star bazaar", "star market", "bb daily", "dunzo", "supr daily", "bbdaily", "grocery", "supermarket"),
        "Leisure" to listOf("bookmyshow", "netflix", "amazon prime", "spotify", "pvr", "inox", "disney", "hotstar", "sonyliv", "zee5", "gaming", "steam", "pubg", "youtube", "gaana", "jiosaavn", "wynk", "cinepolis", "carnival", "mall", "club", "entertainment"),
        "Flat" to listOf(
            "flat payment", "flat maint", "flat maintenance", "apartment maintenance", "housing society",
            "society maintenance", "maintenance charges", "society dues", "sinking fund", "monthly maintenance",
            "condo", "builder maintenance", "rera"
        ),
        "Rent" to listOf("rent", "landlord", "nobroker", "housing", "pg", "hostel", "room", "stanza", "zolo", "nestaway", "stays"),
        "Bills" to listOf("airtel", "jio", "vi", "bescom", "bsnl", "act fibernet", "tata sky", "dth", "electricity", "water", "gas", "broadband", "recharge", "bill", "insurance", "lic", "policybazaar", "sbi life", "hdfc life", "icici pru", "tata aig", "postpaid", "adani gas", "mahanagar"),
        "Transport" to listOf("uber", "ola", "rapido", "namma yatri", "irctc", "makemytrip", "goibibo", "redbus", "cleartrip", "yatra", "flight", "bus", "ticket", "metro", "toll", "fastag", "fuel", "petrol", "hpcl", "bpcl", "ioc", "shell", "nayara", "indian oil", "bharat petroleum", "yulu", "vogo", "bounce"),
        "Shopping" to listOf("amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa", "tata cliq", "croma", "reliance digital", "lifestyle", "pantaloons", "max", "zara", "h&m", "decathlon", "ikea", "raymond", "fabindia", "shopperstop", "westside", "reliance trends", "reliance smart", "shopping", "store"),
        "Health" to listOf("apollo", "pharmeasy", "netmeds", "1mg", "hospital", "doctor", "clinic", "srl", "drlalpath", "diagnostics", "healthians", "practo", "medplus", "tata 1mg", "pharmacy", "medical"),
        "Investment" to listOf("zerodha", "groww", "upstox", "muthoot", "etmoney", "kuvera", "sbi mutual", "angel broking", "coin", "mutual fund", "sip", "kite", "indmoney", "smallcase", "5paisa", "paytm money", "wazirx", "coindcx", "binance"),
        "Education" to listOf("udemy", "coursera", "byjus", "unacademy", "fees", "school", "college", "tuition", "upgrad", "simplilearn", "khan academy", "edx", "vidyamandir", "fiitjee", "allen"),
        "Software" to listOf("google", "apple", "microsoft", "adobe", "github", "aws", "digitalocean", "canva", "notion", "slack", "zoom", "subscription")
    )

    /**
     * Default [parse]: excludes promotional SMS from the ledger (same as [parseIncomingSms] with showPromotionalInLedger=false).
     */
    fun parse(smsText: String, timestampMillis: Long? = null, smsAddress: String? = null): Expense? =
        parseIncomingSms(smsText, timestampMillis, smsAddress, showPromotionalInLedger = false)

    /**
     * Full pipeline: intent router (promo vs txn) then transactional parse or optional promotional row.
     */
    fun parseIncomingSms(
        smsText: String,
        timestampMillis: Long? = null,
        smsAddress: String? = null,
        showPromotionalInLedger: Boolean
    ): Expense? {
        val intent = SmsClassificationRouter.classify(smsText, smsAddress)
        when (intent) {
            SmsIntent.PROMOTIONAL ->
                return if (showPromotionalInLedger) buildPromotionalLedgerRow(smsText, timestampMillis, smsAddress) else null
            SmsIntent.UNCERTAIN -> {
                val lower = smsText.lowercase(Locale.getDefault())
                if (!SmsClassificationRouter.hasStrongBankTransactional(lower)) {
                    return if (showPromotionalInLedger) buildPromotionalLedgerRow(smsText, timestampMillis, smsAddress) else null
                }
            }
            SmsIntent.TRANSACTIONAL -> Unit
        }
        return parseTransactionalExpense(smsText, timestampMillis, smsAddress)
    }

    private fun parseTransactionalExpense(smsText: String, timestampMillis: Long?, smsAddress: String?): Expense? {
        val textLower = smsText.lowercase(Locale.getDefault())
        if (!looksLikeBankDebitSignal(textLower)) return null

        val amount = extractAmount(textLower) ?: return null
        val paymentType = extractPaymentType(textLower)
        val source = extractSource(textLower, smsAddress)
        val ruleCategory = extractCategory(source, textLower)
        val date = extractDate(textLower, timestampMillis)
        val hashId = hashString(smsText.trim())

        val aiCategory = LocalTextClassifier.predict(smsText)
        val address = smsAddress?.trim().orEmpty()

        return Expense(
            id = hashId,
            amount = amount,
            date = date,
            source = source,
            ruleCategory = ruleCategory,
            aiCategory = aiCategory,
            paymentType = paymentType,
            raw = smsText,
            smsAddress = address,
            isPromotional = false
        )
    }

    private fun buildPromotionalLedgerRow(smsText: String, timestampMillis: Long?, smsAddress: String?): Expense {
        val textLower = smsText.lowercase(Locale.getDefault())
        val date = extractDate(textLower, timestampMillis)
        val source = extractSource(textLower, smsAddress)
        val hashId = hashString(smsText.trim())
        return Expense(
            id = hashId,
            amount = 0.0,
            date = date,
            source = source,
            ruleCategory = "Promotional",
            aiCategory = "Promotional",
            paymentType = "Marketing",
            raw = smsText,
            smsAddress = smsAddress?.trim().orEmpty(),
            isPromotional = true
        )
    }

    private fun looksLikeBankDebitSignal(textLower: String): Boolean {
        return SmsClassificationRouter.hasStrongBankTransactional(textLower)
    }

    private fun hashString(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return hashBytes.joinToString("") { "%02x".format(it) }
    }

    private fun extractAmount(text: String): Double? {
        // Pattern 1: Standard currency markers (Rs, INR)
        val currencyPattern = Pattern.compile("(?:rs\\.?|inr)\\s*([\\d,]+\\.?\\d*)|([\\d,]+\\.?\\d*)\\s*(?:rs\\.?|inr)", Pattern.CASE_INSENSITIVE)
        val currencyMatcher = currencyPattern.matcher(text)
        if (currencyMatcher.find()) {
            val amountStr = currencyMatcher.group(1) ?: currencyMatcher.group(2)
            return amountStr?.replace(",", "")?.toDoubleOrNull()
        }
        
        // Pattern 2: SBI-style "debited by [amount]" format (no currency marker)
        val sbiPattern = Pattern.compile("debited (?:by|for|with)\\s+([\\d,]+\\.?\\d*)", Pattern.CASE_INSENSITIVE)
        val sbiMatcher = sbiPattern.matcher(text)
        if (sbiMatcher.find()) {
            val amountStr = sbiMatcher.group(1)
            return amountStr?.replace(",", "")?.toDoubleOrNull()
        }
        
        // Pattern 3: "credited by [amount]" format (for income tracking)
        val creditPattern = Pattern.compile("credited (?:by|with)\\s+([\\d,]+\\.?\\d*)", Pattern.CASE_INSENSITIVE)
        val creditMatcher = creditPattern.matcher(text)
        if (creditMatcher.find()) {
            val amountStr = creditMatcher.group(1)
            return amountStr?.replace(",", "")?.toDoubleOrNull()
        }
        
        // Pattern 4: "withdrawn [amount]" / "w/d [amount]" ATM patterns
        val withdrawalPattern = Pattern.compile("(?:withdrawn|w/d|wd)\\s+(?:Rs\\.?|INR)?\\s*([\\d,]+\\.?\\d*)", Pattern.CASE_INSENSITIVE)
        val withdrawalMatcher = withdrawalPattern.matcher(text)
        if (withdrawalMatcher.find()) {
            val amountStr = withdrawalMatcher.group(1)
            return amountStr?.replace(",", "")?.toDoubleOrNull()
        }
        
        // Pattern 5: "sent [amount]" / "paid [amount]" UPI patterns without currency marker
        val sentPattern = Pattern.compile("(?:sent|paid|transferred)\\s+(?:Rs\\.?|INR)?\\s*([\\d,]+\\.?\\d*)\\s+(?:to|via|using)", Pattern.CASE_INSENSITIVE)
        val sentMatcher = sentPattern.matcher(text)
        if (sentMatcher.find()) {
            val amountStr = sentMatcher.group(1)
            return amountStr?.replace(",", "")?.toDoubleOrNull()
        }
        
        // Pattern 6: Standalone amount after "spent" (credit card format)
        val spentPattern = Pattern.compile("spent\\s+(?:Rs\\.?|INR)?\\s*([\\d,]+\\.?\\d*)", Pattern.CASE_INSENSITIVE)
        val spentMatcher = spentPattern.matcher(text)
        if (spentMatcher.find()) {
            val amountStr = spentMatcher.group(1)
            return amountStr?.replace(",", "")?.toDoubleOrNull()
        }
        
        // Pattern 7: DD-MMM-YY date format prefixed amounts (e.g., "10/05/24 08:33 Debit Rs 500")
        val datedTxnPattern = Pattern.compile("\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}.*?\\d{1,2}:\\d{2}.*?(?:debit|credit|spent|paid).*?([\\d,]+\\.\\d{2})", Pattern.CASE_INSENSITIVE)
        val datedTxnMatcher = datedTxnPattern.matcher(text)
        if (datedTxnMatcher.find()) {
            val amountStr = datedTxnMatcher.group(1)
            return amountStr?.replace(",", "")?.toDoubleOrNull()
        }
        
        return null
    }

    private fun extractDate(text: String, timestampMillis: Long?): String {
        // Pattern 1: Standard DD-MM-YYYY or DD/MM/YYYY
        val pattern = Pattern.compile("(\\d{1,2})[-/](\\d{1,2})[-/](\\d{2,4})")
        val matcher = pattern.matcher(text)
        if (matcher.find()) {
            val day = (matcher.group(1) ?: "1").toIntOrNull() ?: 1
            val month = (matcher.group(2) ?: "1").toIntOrNull() ?: 1
            var year = matcher.group(3) ?: "2026"
            if (year.length == 2) year = "20$year"
            return String.format(Locale.getDefault(), "%s-%02d-%02d", year, month, day)
        }
        
        // Pattern 2: DDMMMYY format (e.g., 01May26, 12Jan25)
        val monthNames = mapOf(
            "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
            "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12
        )
        val ddmmmyyPattern = Pattern.compile("(\\d{1,2})([a-z]{3})(\\d{2,4})", Pattern.CASE_INSENSITIVE)
        val ddmmmyyMatcher = ddmmmyyPattern.matcher(text)
        if (ddmmmyyMatcher.find()) {
            val day = (ddmmmyyMatcher.group(1) ?: "1").toIntOrNull() ?: 1
            val monthStr = (ddmmmyyMatcher.group(2) ?: "jan").lowercase()
            var year = ddmmmyyMatcher.group(3) ?: "2026"
            val month = monthNames[monthStr] ?: 1
            if (year.length == 2) year = "20$year"
            return String.format(Locale.getDefault(), "%s-%02d-%02d", year, month, day)
        }
        
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        return if (timestampMillis != null) {
            df.format(Date(timestampMillis))
        } else {
            df.format(Date())
        }
    }

    private fun extractSource(text: String, smsAddress: String?): String {
        var source = "Unknown"
        // Match "to XYZ" where we stop if we see " on ", " via ", or string end
        val toMatch = Pattern.compile("to\\s+([a-z0-9\\s@.]+?)(?=\\s+on\\b|\\s+via\\b|\\s+is\\b|\\s*\$)").matcher(text)
        val atMatch = Pattern.compile("at\\s+([a-z0-9\\s&]+?)(?=\\s+on\\b|\\s+via\\b|\\s+is\\b|\\s*\$)").matcher(text)
        val emailMatch = Pattern.compile("([a-z0-9._-]+@[a-z0-9]+)").matcher(text)

        if (toMatch.find()) {
            val matchStr = toMatch.group(1)?.trim()
            if (matchStr?.lowercase()?.startsWith("vpa") == true) {
                // Let emailMatch handle VPA
            } else {
                source = matchStr ?: "Unknown"
            }
        } 
        
        if (source == "Unknown" && atMatch.find()) {
            source = atMatch.group(1)?.trim() ?: "Unknown"
        } 
        
        if (source == "Unknown" && emailMatch.find()) {
            source = emailMatch.group(1) ?: "Unknown"
        }

        if (looksLikePhoneOrNoise(source)) {
            source = "Unknown"
        }

        if (source == "Unknown") {
            source = parseSenderAsSource(smsAddress)
        }

        if (source.length > 20) {
            source = source.substring(0, 20) + "..."
        }
        
        // Capitalize first letter of each word
        return source.split(" ").joinToString(" ") { it.replaceFirstChar { char -> if (char.isLowerCase()) char.titlecase(Locale.getDefault()) else char.toString() } }
    }

    private fun looksLikePhoneOrNoise(source: String): Boolean {
        val compact = source.lowercase(Locale.getDefault()).replace(Regex("[^a-z0-9]"), "")
        if (compact.isBlank()) return true
        if (compact.all { it.isDigit() } && compact.length >= 8) return true
        if (compact.startsWith("vpa")) return true
        return false
    }

    private fun parseSenderAsSource(smsAddress: String?): String {
        if (smsAddress.isNullOrBlank()) return "Unknown"
        val cleaned = smsAddress.trim()
            .replace(Regex("^[A-Z]{1,3}-"), "")
            .replace(Regex("[^A-Za-z0-9 ]"), " ")
            .trim()
        if (cleaned.isBlank()) return "Unknown"
        return cleaned
    }

    private fun extractCategory(source: String, text: String): String {
        val search = "$source $text".lowercase(Locale.getDefault())
        for ((cat, keywords) in categories) {
            if (keywords.any { search.contains(it) }) {
                return cat
            }
        }
        return "Others"
    }

    private fun extractPaymentType(text: String): String {
        return when {
            text.contains("upi") || text.contains("vpa") -> "UPI"
            text.contains("debit") || text.contains("dr card") -> "Debit Card"
            text.contains("credit") || text.contains("cr card") -> "Credit Card"
            text.contains("netbanking") || text.contains("w/d") -> "NetBanking"
            text.contains("wallet") || text.contains("amazon pay") || text.contains("paytm") -> "Wallet"
            else -> "Account/Unknown"
        }
    }
}
