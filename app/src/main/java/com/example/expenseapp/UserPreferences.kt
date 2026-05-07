package com.example.expenseapp

import android.content.Context

/**
 * User-facing toggles for promotional SMS handling.
 * Defaults: do not show promos in ledger; never include them in totals.
 */
class UserPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var showPromotionalInLedger: Boolean
        get() = prefs.getBoolean(KEY_SHOW_PROMO_LEDGER, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_PROMO_LEDGER, value).apply()

    var includePromotionalInTotals: Boolean
        get() = prefs.getBoolean(KEY_INCLUDE_PROMO_TOTALS, false)
        set(value) = prefs.edit().putBoolean(KEY_INCLUDE_PROMO_TOTALS, value).apply()

    var isAppLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK, false)
        set(value) = prefs.edit().putBoolean(KEY_APP_LOCK, value).apply()

    fun getCategoryBudgets(): Map<String, Double> {
        val jsonString = prefs.getString(KEY_CATEGORY_BUDGETS, "{}") ?: "{}"
        val map = mutableMapOf<String, Double>()
        try {
            val jsonObject = org.json.JSONObject(jsonString)
            jsonObject.keys().forEach { key ->
                map[key] = jsonObject.getDouble(key)
            }
        } catch (_: Exception) {}
        return map
    }

    fun saveCategoryBudgets(budgets: Map<String, Double>) {
        val jsonObject = org.json.JSONObject()
        budgets.forEach { (key, value) -> jsonObject.put(key, value) }
        prefs.edit().putString(KEY_CATEGORY_BUDGETS, jsonObject.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "expense_user_prefs"
        private const val KEY_SHOW_PROMO_LEDGER = "show_promotional_in_ledger"
        private const val KEY_INCLUDE_PROMO_TOTALS = "include_promotional_in_totals"
        private const val KEY_APP_LOCK = "is_app_lock_enabled"
        private const val KEY_CATEGORY_BUDGETS = "category_monthly_budgets"
    }
}
