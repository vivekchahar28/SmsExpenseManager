package com.example.expenseapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseParserTest {

    @Test
    fun testZomatoUpiRegex() {
        val sms = "Your a/c no. XXXXX345 is debited for Rs.450.00 on 12-04-2026 and a/c linked to VPA zomato@hdfc is credited."
        val result = ExpenseParser.parse(sms)
        
        assertNotNull(result)
        assertEquals(450.0, result!!.amount, 0.01)
        assertEquals("Zomato@hdfc", result.source)
        assertEquals("Food", result.ruleCategory)
        assertEquals("UPI", result.paymentType)
    }

    @Test
    fun testAmazonCreditCardRegex() {
        val sms = "INR 2,400.00 spent on your Credit Card XX1234 at Amazon Pay on 10/04/2026."
        val result = ExpenseParser.parse(sms)
        
        assertNotNull(result)
        assertEquals(2400.0, result!!.amount, 0.01)
        assertEquals("Amazon Pay", result.source)
        assertEquals("Shopping", result.ruleCategory)
        assertEquals("Credit Card", result.paymentType)
    }

    @Test
    fun testUnknownMerchantFallback() {
        val sms = "debited Rs.120 from a/c 1234 on 12/04/26."
        val result = ExpenseParser.parse(sms)
        
        assertNotNull("Should parse even without merchant", result)
        assertEquals(120.0, result!!.amount, 0.01)
        assertEquals("Unknown", result.source)
        assertEquals("Others", result.ruleCategory)
    }

    @Test
    fun testFlatCategoryDetection() {
        val sms = "Rs 3500 debited towards apartment maintenance charges for Green Heights flat."
        val result = ExpenseParser.parse(sms)

        assertNotNull(result)
        assertEquals("Flat", result!!.ruleCategory)
    }

    @Test
    fun testRealEstatePromoWithSenderPIsExcludedByDefault() {
        val sms = "5-star life is here. Presenting Tower NOVA in GOAA premium residences. 2&3 BHK @Rs.1.17Cr House of Abhinandan Lodha 02269098006 xm1.in/HOABLM/xl/0za5tq"
        assertNull(ExpenseParser.parse(sms, smsAddress = "HOABLM P"))
        val whenShown = ExpenseParser.parseIncomingSms(sms, null, "HOABLM P", showPromotionalInLedger = true)
        assertNotNull(whenShown)
        assertEquals("Promotional", whenShown!!.ruleCategory)
        assertEquals(0.0, whenShown.amount, 0.01)
        assertTrue(whenShown.isPromotional)
    }

    @Test
    fun testAddressSubstringDoesNotTriggerDebit() {
        val sms = "Your address is updated. Please visit branch for Rs 0 verification."
        assertNull(ExpenseParser.parse(sms))
    }

    @Test
    fun testTransactionalWithPromoSenderStillParsesWhenBankMarkersPresent() {
        val sms = "INR 105.00 spent using ICICI Bank Card XX3007 on 11-Apr-26 on ZEPTO MARKETPLA. Avl Limit: INR 14,95,732.00."
        val result = ExpenseParser.parse(sms, smsAddress = "HOABLM P")
        assertNotNull(result)
        assertEquals(105.0, result!!.amount, 0.01)
    }

    @Test
    fun testSbiDebitedByAmountWithoutCurrencyMarker() {
        // SBI-style SMS: "debited by" format without Rs/INR prefix
        val sms = "Dear UPI user A/C X7078 debited by 20592.22 on date 01May26 trf to CRED Refno 612166897084 If not u? call-1800111109 for other services-18001234-SBI"
        val result = ExpenseParser.parse(sms, smsAddress = "SBI")

        assertNotNull("Should parse SBI SMS with 'debited by' pattern", result)
        assertEquals(20592.22, result!!.amount, 0.01)
        assertEquals("Cred", result.source)
        assertEquals("UPI", result.paymentType)
    }
}
