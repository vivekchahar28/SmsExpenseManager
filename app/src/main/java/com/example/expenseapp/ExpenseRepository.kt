package com.example.expenseapp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import java.text.SimpleDateFormat
import java.util.Locale

class ExpenseRepository(private val context: Context) {
    private val fileName = "expenses_db.json"
    private val rulesFileName = "expense_rules.json"
    private val categoryRules: MutableMap<String, String> by lazy { loadCategoryRules() }
    private val metaPrefs = context.getSharedPreferences("expense_repo_meta", Context.MODE_PRIVATE)
    private val dataSchemaVersion = 3

    fun getExpenses(): List<Expense> {
        val file = File(context.filesDir, fileName)
        if (!file.exists()) return emptyList()

        val jsonString = file.readText()
        if (jsonString.isBlank()) return emptyList()

        val list = mutableListOf<Expense>()
        try {
            val jsonArray = JSONArray(jsonString)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    Expense(
                        id = obj.getString("id"),
                        amount = obj.getDouble("amount"),
                        date = obj.getString("date"),
                        source = obj.getString("source"),
                        ruleCategory = obj.getString("ruleCategory"),
                        aiCategory = obj.optString("aiCategory", "Unknown"),
                        paymentType = obj.getString("paymentType"),
                        raw = obj.getString("raw"),
                        smsAddress = obj.optString("smsAddress", ""),
                        isPromotional = obj.optBoolean("isPromotional", false)
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        if (isMigrationRequired()) {
            AppDebugLog.i("ExpenseRepository", "Migration started for ${list.size} rows")
            return try {
                val stripped = stripPromotionalMisentries(list)
                val migrated = compactSyncDuplicates(migrateOldData(stripped))
                saveAll(migrated)
                markMigrationDone()
                AppDebugLog.i("ExpenseRepository", "Migration completed: ${migrated.size} rows")
                migrated
            } catch (e: Exception) {
                AppDebugLog.e("ExpenseRepository", "Migration failed", e)
                list
            }
        }
        return list
    }

    fun saveExpense(expense: Expense): Boolean {
        return try {
            val prefs = UserPreferences(context)
            if (expense.ruleCategory == "Promotional" && !prefs.showPromotionalInLedger) {
                AppDebugLog.d("ExpenseRepository", "Skipped promotional row (show in ledger is off)")
                return false
            }
            val current = getExpenses().toMutableList()
            val normalizedIncoming = applyLearnedCategory(expense)
            val candidates = recentCandidatesForDedup(current, normalizedIncoming)
            // Anti-duplicate: stable id + sync-level near-exact duplicates.
            val existingIndex = candidates.indexOfFirst { isSameSyncedTransaction(it, normalizedIncoming) }
            if (existingIndex != -1) {
                val existing = candidates[existingIndex]
                val merged = resolveDuplicate(existing, normalizedIncoming)
                if (merged != existing) {
                    val indexInCurrent = current.indexOfFirst { it.id == existing.id }
                    if (indexInCurrent != -1) {
                        current[indexInCurrent] = merged
                    }
                    saveAll(current)
                }
                AppDebugLog.d("ExpenseRepository", "Duplicate merged/skipped for id=${normalizedIncoming.id.take(8)}")
                return false
            }
            
            current.add(0, normalizedIncoming) // Add to top
            saveAll(compactSyncDuplicates(current))
            true
        } catch (e: Exception) {
            AppDebugLog.e("ExpenseRepository", "saveExpense failed", e)
            false
        }
    }

    fun deleteExpense(id: String) {
        try {
            val current = getExpenses().toMutableList()
            val didRemove = current.removeAll { it.id == id }
            if (didRemove) {
                saveAll(current)
                AppDebugLog.i("ExpenseRepository", "Deleted expense id=${id.take(8)}")
            } else {
                AppDebugLog.w("ExpenseRepository", "Delete requested for missing id=${id.take(8)}")
            }
        } catch (e: Exception) {
            AppDebugLog.e("ExpenseRepository", "deleteExpense failed", e)
        }
    }

    fun updateExpenseCategory(id: String, newCategory: String) {
        try {
            val current = getExpenses().toMutableList()
            val index = current.indexOfFirst { it.id == id }
            if (index != -1) {
                val anchor = current[index]
                val key = learningKey(anchor)
                if (key != "unknown") {
                    categoryRules[key] = newCategory
                    saveCategoryRules(categoryRules)
                }
                var touched = 0
                for (i in current.indices) {
                    val exp = current[i]
                    if (exp.id == id) {
                        if (exp.ruleCategory != newCategory) touched++
                        current[i] = exp.copy(ruleCategory = newCategory)
                    }
                }
                saveAll(current)
                AppDebugLog.i("ExpenseRepository", "Category updated to $newCategory for $touched related rows")
            } else {
                AppDebugLog.w("ExpenseRepository", "Category update skipped; id not found=${id.take(8)}")
            }
        } catch (e: Exception) {
            AppDebugLog.e("ExpenseRepository", "updateExpenseCategory failed", e)
        }
    }

    private fun saveAll(list: List<Expense>) {
        val jsonArray = JSONArray()
        for (e in list) {
            val obj = JSONObject().apply {
                put("id", e.id)
                put("amount", e.amount)
                put("date", e.date)
                put("source", e.source)
                put("ruleCategory", e.ruleCategory)
                put("aiCategory", e.aiCategory)
                put("paymentType", e.paymentType)
                put("raw", e.raw)
                put("smsAddress", e.smsAddress)
                put("isPromotional", e.isPromotional)
            }
            jsonArray.put(obj)
        }
        context.openFileOutput(fileName, Context.MODE_PRIVATE).use {
            it.write(jsonArray.toString().toByteArray())
        }
    }

    private fun compactSyncDuplicates(list: List<Expense>): List<Expense> {
        val unique = mutableListOf<Expense>()
        for (expense in list) {
            val existingIdx = unique.indexOfFirst { isSameSyncedTransaction(it, expense) }
            if (existingIdx == -1) {
                unique.add(expense)
            } else {
                unique[existingIdx] = resolveDuplicate(unique[existingIdx], expense)
            }
        }
        return unique
    }

    private fun recentCandidatesForDedup(current: List<Expense>, incoming: Expense): List<Expense> {
        val incomingDate = parseDateToMillis(incoming.date) ?: return current.take(250)
        return current
            .asSequence()
            .filter {
                val d = parseDateToMillis(it.date) ?: return@filter false
                val dayDiff = (abs(d - incomingDate) / (24L * 60 * 60 * 1000)).toInt()
                dayDiff <= 5
            }
            .take(500)
            .toList()
    }

    private fun isSameSyncedTransaction(a: Expense, b: Expense): Boolean {
        if (a.id == b.id) return true
        val dayDiff = dayDifference(a.date, b.date) ?: return false
        if (dayDiff > 5) return false
        if (!DuplicateExpenseDetector.amountsSimilar(a.amount, b.amount)) return false
        if (hasDifferentTxnReferences(a.raw, b.raw)) return false
        val sameParty = canonicalParty(a) == canonicalParty(b) && canonicalParty(a) != "unknown"
        if (sameParty && isLifecyclePair(a.raw, b.raw)) return true

        val bodyA = normalizeText(a.raw)
        val bodyB = normalizeText(b.raw)
        if (sameParty && DuplicateExpenseDetector.textsSimilar(bodyA, bodyB)) return true
        if (bodyA.isNotBlank() && bodyA == bodyB && dayDiff <= 1) return true

        return dayDiff <= 1 &&
            normalizeText(a.source) == normalizeText(b.source) &&
            normalizeText(a.paymentType) == normalizeText(b.paymentType)
    }

    private fun normalizeText(input: String): String {
        return input
            .lowercase()
            .replace(Regex("\\s+"), " ")
            .replace(Regex("[^a-z0-9 ]"), "")
            .trim()
    }

    private fun mergeBest(old: Expense, fresh: Expense): Expense {
        val betterSource = if (old.source == "Unknown" && fresh.source != "Unknown") fresh.source else old.source
        val betterAddress = if (old.smsAddress.isBlank() && fresh.smsAddress.isNotBlank()) fresh.smsAddress else old.smsAddress
        return old.copy(
            source = betterSource,
            smsAddress = betterAddress,
            isPromotional = old.isPromotional || fresh.isPromotional
        )
    }

    private fun resolveDuplicate(existing: Expense, incoming: Expense): Expense {
        val merged = mergeBest(existing, incoming)
        val existingStage = transactionStage(existing.raw)
        val incomingStage = transactionStage(incoming.raw)
        return when {
            existingStage == TransactionStage.PROVISIONAL && incomingStage == TransactionStage.CONFIRMED ->
                incoming.copy(id = existing.id, ruleCategory = merged.ruleCategory)
            existingStage == TransactionStage.CONFIRMED && incomingStage == TransactionStage.PROVISIONAL ->
                existing.copy(source = merged.source, smsAddress = merged.smsAddress, isPromotional = merged.isPromotional)
            else -> existing.copy(source = merged.source, smsAddress = merged.smsAddress, isPromotional = merged.isPromotional)
        }
    }

    private fun stripPromotionalMisentries(list: List<Expense>): List<Expense> {
        return list.filterNot { row ->
            val intent = SmsClassificationRouter.classify(row.raw, row.smsAddress.ifBlank { null })
            intent == SmsIntent.PROMOTIONAL &&
                !SmsClassificationRouter.hasStrongBankTransactional(row.raw.lowercase(Locale.getDefault()))
        }
    }

    private fun migrateOldData(oldList: List<Expense>): List<Expense> {
        val migrated = oldList.map { old ->
            val reparsed = ExpenseParser.parse(
                smsText = old.raw,
                timestampMillis = parseDateToMillis(old.date),
                smsAddress = old.smsAddress.ifBlank { null }
            )
            val enriched = old.copy(
                source = pickBetterSource(old.source, reparsed?.source ?: "Unknown"),
                aiCategory = if (old.aiCategory == "Unknown" && reparsed != null) reparsed.aiCategory else old.aiCategory,
                paymentType = if (old.paymentType == "Account/Unknown" && reparsed != null) reparsed.paymentType else old.paymentType,
                smsAddress = old.smsAddress.ifBlank { reparsed?.smsAddress ?: "" },
                isPromotional = old.isPromotional || PromotionalDetector.isLikelyPromotional(old.raw, old.smsAddress.ifBlank { null }),
                ruleCategory = applyLearnedCategory(old).ruleCategory
            )
            applyLearnedCategory(enriched)
        }
        return compactSyncDuplicates(migrated)
    }

    private fun applyLearnedCategory(expense: Expense): Expense {
        val learned = categoryRules[learningKey(expense)] ?: return expense
        return expense.copy(ruleCategory = learned)
    }

    private fun isSimilarForLearning(anchor: Expense, candidate: Expense): Boolean {
        val anchorKey = learningKey(anchor)
        val candidateKey = learningKey(candidate)
        return anchorKey != "unknown" && anchorKey == candidateKey
    }

    private fun learningKey(expense: Expense): String {
        val party = canonicalParty(expense)
        if (party == "unknown") return "unknown"
        return party
    }

    private fun canonicalParty(expense: Expense): String {
        val sourceNorm = normalizeText(expense.source)
        if (sourceNorm.isNotBlank() && sourceNorm != "unknown" && !sourceNorm.all { it.isDigit() }) {
            return sourceNorm
        }
        val addr = normalizeText(
            expense.smsAddress
                .uppercase(Locale.getDefault())
                .replace(Regex("^[A-Z]{1,3}-"), "")
        )
        return if (addr.isBlank()) "unknown" else addr
    }

    private fun pickBetterSource(existing: String, reparsed: String): String {
        if (normalizeText(existing) == "unknown" && normalizeText(reparsed) != "unknown") return reparsed
        if (existing.all { it.isDigit() } && normalizeText(reparsed) != "unknown") return reparsed
        return existing
    }

    private fun dayDifference(a: String, b: String): Int? {
        val da = parseDateToMillis(a) ?: return null
        val db = parseDateToMillis(b) ?: return null
        return (abs(db - da) / (24L * 60 * 60 * 1000)).toInt()
    }

    private fun parseDateToMillis(date: String): Long? {
        return try {
            SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).parse(date)?.time
        } catch (_: Exception) {
            null
        }
    }

    private enum class TransactionStage { PROVISIONAL, CONFIRMED, UNKNOWN }

    private fun transactionStage(text: String): TransactionStage {
        val t = text.lowercase(Locale.getDefault())
        return when {
            Regex("will\\s+be\\s+(debited|billed|charged)|to\\s+be\\s+(debited|charged)|preauth|authorization hold|lien amount|blocked").containsMatchIn(t) ->
                TransactionStage.PROVISIONAL
            Regex("debited|spent|paid|deducted|txn\\s+done|transaction\\s+successful|transfer|transferred|added|funds").containsMatchIn(t) ->
                TransactionStage.CONFIRMED
            else -> TransactionStage.UNKNOWN
        }
    }

    private fun isLifecyclePair(a: String, b: String): Boolean {
        val ta = transactionStage(a)
        val tb = transactionStage(b)
        return (ta == TransactionStage.PROVISIONAL && tb == TransactionStage.CONFIRMED) ||
            (tb == TransactionStage.PROVISIONAL && ta == TransactionStage.CONFIRMED)
    }

    private fun hasDifferentTxnReferences(a: String, b: String): Boolean {
        val ra = extractTxnReference(a)
        val rb = extractTxnReference(b)
        if (ra.isNullOrBlank() || rb.isNullOrBlank()) return false
        return ra != rb
    }

    private fun extractTxnReference(text: String): String? {
        val lower = text.lowercase(Locale.getDefault())
        val patterns = listOf(
            Regex("(?:utr|rrn|txn(?:\\s*id)?|ref(?:erence)?(?:\\s*no)?)[\\s:.-]*([a-z0-9]{6,})"),
            Regex("\\b([0-9]{10,})\\b")
        )
        for (pattern in patterns) {
            val match = pattern.find(lower)
            val ref = match?.groupValues?.getOrNull(1)
            if (!ref.isNullOrBlank()) return ref
        }
        return null
    }

    private fun loadCategoryRules(): MutableMap<String, String> {
        val file = File(context.filesDir, rulesFileName)
        if (!file.exists()) return mutableMapOf()
        val content = file.readText()
        if (content.isBlank()) return mutableMapOf()
        return try {
            val arr = JSONArray(content)
            val map = mutableMapOf<String, String>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                map[obj.getString("key")] = obj.getString("category")
            }
            map
        } catch (_: Exception) {
            mutableMapOf()
        }
    }

    private fun saveCategoryRules(rules: Map<String, String>) {
        val arr = JSONArray()
        rules.forEach { (key, category) ->
            arr.put(
                JSONObject().apply {
                    put("key", key)
                    put("category", category)
                }
            )
        }
        context.openFileOutput(rulesFileName, Context.MODE_PRIVATE).use {
            it.write(arr.toString().toByteArray())
        }
    }

    private fun isMigrationRequired(): Boolean {
        return metaPrefs.getInt("data_schema_version", 0) < dataSchemaVersion
    }

    private fun markMigrationDone() {
        metaPrefs.edit().putInt("data_schema_version", dataSchemaVersion).apply()
    }

    fun clearAll() {
        val file = File(context.filesDir, fileName)
        if (file.exists()) {
            file.delete()
        }
    }
}
