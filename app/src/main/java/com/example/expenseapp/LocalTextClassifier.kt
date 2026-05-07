package com.example.expenseapp

import java.util.Locale

object LocalTextClassifier {
    // This is a naive offline Machine Learning simulation engine.
    // It predicts a category based on term frequency and NLP logic without external dependencies.
    
    private val mlCorpus = mapOf(
        "Food" to listOf("zomato", "swiggy", "eatfit", "mcdonalds", "kfc", "dominos", "starbucks", "burgerking", "pizzahut", "freshmenu", "faasos", "haldiram", "chai", "restaurant", "cafe", "baker", "behrouz", "ovenstory", "box8", "fasos", "paradise", "rameshwaram", "tiffin", "mess", "lunch", "dinner", "breakfast"),
        "Grocery" to listOf("instamart", "blinkit", "zepto", "bigbasket", "dmart", "reliance", "sahakari", "more", "spencers", "naturebasket", "milk", "vegetable", "meat", "licious", "freshtohome", "star bazaar", "star market", "bb daily", "dunzo", "supr daily", "bbdaily", "grocery", "supermarket"),
        "Leisure" to listOf("bookmyshow", "netflix", "amazon prime", "spotify", "pvr", "inox", "disney", "hotstar", "sonyliv", "zee5", "gaming", "steam", "pubg", "youtube", "gaana", "jiosaavn", "wynk", "cinepolis", "carnival", "mall", "club", "entertainment"),
        "Flat" to listOf("flat payment", "flat maint", "flat maintenance", "apartment maintenance", "housing society", "society maintenance", "maintenance charges", "society dues", "sinking fund", "monthly maintenance", "condo", "builder maintenance", "rera"),
        "Rent" to listOf("rent", "landlord", "nobroker", "housing", "pg", "hostel", "room", "stanza", "zolo", "nestaway", "stays"),
        "Bills" to listOf("airtel", "jio", "vi", "bescom", "bsnl", "act fibernet", "tata sky", "dth", "electricity", "water", "gas", "broadband", "recharge", "bill", "insurance", "lic", "policybazaar", "sbi life", "hdfc life", "icici pru", "tata aig", "postpaid", "adani gas", "mahanagar"),
        "Transport" to listOf("uber", "ola", "rapido", "namma yatri", "irctc", "makemytrip", "goibibo", "redbus", "cleartrip", "yatra", "flight", "bus", "ticket", "metro", "toll", "fastag", "fuel", "petrol", "hpcl", "bpcl", "ioc", "shell", "nayara", "indian oil", "bharat petroleum", "yulu", "vogo", "bounce"),
        "Shopping" to listOf("amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa", "tata cliq", "croma", "reliance digital", "lifestyle", "pantaloons", "max", "zara", "h&m", "decathlon", "ikea", "raymond", "fabindia", "shopperstop", "westside", "reliance trends", "reliance smart", "shopping", "store"),
        "Health" to listOf("apollo", "pharmeasy", "netmeds", "1mg", "hospital", "doctor", "clinic", "srl", "drlalpath", "diagnostics", "healthians", "practo", "medplus", "tata 1mg", "pharmacy", "medical"),
        "Investment" to listOf("zerodha", "groww", "upstox", "muthoot", "etmoney", "kuvera", "sbi mutual", "angel broking", "coin", "mutual fund", "sip", "kite", "indmoney", "smallcase", "5paisa", "paytm money", "wazirx", "coindcx", "binance"),
        "Education" to listOf("udemy", "coursera", "byjus", "unacademy", "fees", "school", "college", "tuition", "upgrad", "simplilearn", "khan academy", "edx", "vidyamandir", "fiitjee", "allen"),
        "Software" to listOf("google", "apple", "microsoft", "adobe", "github", "aws", "digitalocean", "canva", "notion", "slack", "zoom", "subscription")
    )

    fun predict(smsText: String): String {
        val textLower = smsText.lowercase(Locale.getDefault())
        val words = textLower.split(Regex("\\W+"))
        
        var bestCategory = "Unknown"
        var maxScore = 0
        
        for ((cat, tokens) in mlCorpus) {
            var score = 0
            for (word in words) {
                if (word.length > 2 && tokens.contains(word)) {
                    score += 2 // direct hit
                } else if (word.length >= 5) {
                    // Only allow partial hits when token is long enough to avoid "starting" -> "star"
                    for (token in tokens) {
                        if (token.length < 5) continue
                        if (word == token || (word.startsWith(token) && word.length <= token.length + 3)) {
                            score += 1
                        }
                    }
                }
            }
            if (score > maxScore) {
                maxScore = score
                bestCategory = cat
            }
        }
        
        return bestCategory
    }
}
