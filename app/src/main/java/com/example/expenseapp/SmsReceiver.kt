package com.example.expenseapp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            val repository = ExpenseRepository(context)
            val prefs = UserPreferences(context)

            for (sms in messages) {
                val msgBody = sms.displayMessageBody
                if (!msgBody.isNullOrBlank()) {
                    Log.d("SmsReceiver", "Received SMS: \$msgBody")
                    AppDebugLog.d("SmsReceiver", "SMS received from ${sms.originatingAddress ?: "Unknown"}")
                    
                    val parsedExpense = ExpenseParser.parseIncomingSms(
                        msgBody,
                        sms.timestampMillis,
                        sms.originatingAddress,
                        prefs.showPromotionalInLedger
                    )
                    if (parsedExpense != null) {
                        Log.d("SmsReceiver", "Valid Expense Parsed! Saving to DB.")
                        val saved = repository.saveExpense(parsedExpense)
                        if (!saved) {
                            AppDebugLog.d("SmsReceiver", "SMS skipped/merged as duplicate")
                        }
                    }
                }
            }
        }
    }
}
