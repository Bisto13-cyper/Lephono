package com.lephono.bisto

import com.lephono.bisto.core.SmartKind
import com.lephono.bisto.core.SmartSpan
import com.lephono.bisto.core.SmartTextRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 10 (1.9.23): phone / USSD detection in messages.
 *
 * Regression roots pinned here:
 *  - an OTP fragment stole a grouped phone number ("code sent to
 *    010 1234 5678" surfaced OTP "1234 5678" and no phone at all);
 *  - a promo/discount word nearby reclassified a phone number as a
 *    technical code, losing its underline and Call action;
 *  - common hotline labels (خدمة العملاء, "Customer service:") were not
 *    recognised contexts, so 19999-style numbers stayed plain text.
 */
private fun spans10(text: String): List<SmartSpan> =
    SmartTextRecognizer.recognize(text)

private fun phone10(text: String): SmartSpan {
    val found = spans10(text).filter { it.kind == SmartKind.PHONE }
    assertEquals("expected one PHONE in <$text>, got ${spans10(text)}", 1, found.size)
    return found.single()
}

private fun ussd10(text: String): SmartSpan {
    val found = spans10(text).filter { it.kind == SmartKind.USSD }
    assertEquals("expected one USSD in <$text>, got ${spans10(text)}", 1, found.size)
    return found.single()
}

private fun noKind10(text: String, kind: SmartKind) {
    val found = spans10(text).filter { it.kind == kind }
    assertTrue("expected no $kind in <$text>, got $found", found.isEmpty())
}

class PhoneUssd10DetectionTest {

    @Test
    fun localEgyptianFormats() {
        assertEquals("+201012345678", phone10("Call 01012345678").normalized)
        assertEquals("+201012345678", phone10("010 1234 5678").normalized)
        assertEquals("+201012345678", phone10("010-1234-5678").normalized)
        assertEquals("+201012345678", phone10("010.1234.5678").normalized)
        assertEquals("+201012345678", phone10("010/1234/5678").normalized)
        assertEquals("+201012345678", phone10("(010) 1234 5678").normalized)
        assertEquals("+201112345678", phone10("0111 234 5678").normalized)
        assertEquals("+201512345678", phone10("01512345678").normalized)
        assertEquals("+20224681357", phone10("02 2468 1357").normalized)
        assertEquals("+20224681357", phone10("0224681357").normalized)
    }

    @Test
    fun internationalFormats() {
        assertEquals("+201012345678", phone10("+201012345678").normalized)
        assertEquals("+201012345678", phone10("+20 101 234 5678").normalized)
        assertEquals("+201012345678", phone10("00201012345678").normalized)
        assertEquals("+201012345678", phone10("0020 101 234 5678").normalized)
        assertEquals("+201012345678", phone10("(+20) 101 234 5678").normalized)
        assertEquals("+201012345678", phone10("+20 (0)101 234 5678").normalized)
        // Country code without '+' or separators (item 10).
        assertEquals("+201012345678", phone10("201012345678").normalized)
        assertEquals("+491712345678", phone10("+49 171 2345678").normalized)
        assertEquals("+33612345678", phone10("+33 6 12 34 56 78").normalized)
        assertEquals("+15551234567", phone10("+1 (555) 123-4567").normalized)
    }

    @Test
    fun contiguousNationalFormats() {
        // German mobile / service numbers without separators (item 10).
        assertEquals("01712345678", phone10("01712345678").normalized)
        assertEquals("01601234567", phone10("01601234567").normalized)
        assertEquals("0800123456", phone10("Kundenservice 0800123456").normalized)
        // 05x mobile (Saudi/UAE style); national form is kept, no invented
        // country code.
        assertEquals("0531234567", phone10("0531234567").normalized)
        // An Egyptian-landline reading of the same span still wins.
        assertEquals("+20501234567", phone10("0501234567").normalized)
    }

    @Test
    fun arabicTextAndDigits() {
        val arabic = phone10("اتصل على ٠١٠١٢٣٤٥٦٧٨ للمزيد")
        assertEquals("٠١٠١٢٣٤٥٦٧٨", arabic.text) // raw slice, unaltered
        assertEquals("+201012345678", arabic.normalized)
        assertEquals(
            "+201012345678",
            phone10("للاستفسار اتصل 0101 234 5678").normalized,
        )
        assertEquals(
            "+201012345678",
            phone10("رقمي:01012345678").normalized,
        )
        assertEquals(
            "+201012345678",
            phone10("01012345678، شكرا").normalized,
        )
        // Bidi marks glued around the number by carrier SMS.
        assertEquals(
            "+201012345678",
            phone10("اتصل ‏01012345678‏ الآن").normalized,
        )
        val two = spans10("اتصل على: 01012345678 أو 01112345678")
            .filter { it.kind == SmartKind.PHONE }
        assertEquals(2, two.size)
    }

    @Test
    fun hotlinesWithLabels() {
        assertEquals("19999", phone10("Hotline: 19999").normalized)
        assertEquals("19999", phone10("Customer service: 19999").normalized)
        assertEquals("19999", phone10("Customer support 19999").normalized)
        assertEquals("19999", phone10("For inquiries: 19999").normalized)
        assertEquals("16333", phone10("Support 16333").normalized)
        assertEquals("19999", phone10("Helpline 19999").normalized)
        assertEquals("19999", phone10("خدمة العملاء: 19999").normalized)
        assertEquals("19999", phone10("للاستفسار 19999").normalized)
        assertEquals("19999", phone10("للتواصل معنا 19999").normalized)
        assertEquals("16333", phone10("الدعم الفني 16333").normalized)
        assertEquals("19666", phone10("مركز الاتصال 19666").normalized)
        assertEquals("19999", phone10("الخط الساخن 19999").normalized)
        // Grouped hotline writing.
        assertEquals("19999", phone10("Hotline 19 999").normalized)
        assertEquals("19999", phone10("خدمة العملاء 19 999").normalized)
        assertEquals(
            "19999",
            phone10("المبلغ المستحق 250 جنيه للاستفسار 19999").normalized,
        )
    }

    @Test
    fun ussdFormats() {
        assertEquals("*100#", ussd10("Dial *100# for balance").normalized)
        assertEquals("*100#", ussd10("اطلب *100# لمعرفة الرصيد").normalized)
        assertEquals("*123*1*2#", ussd10("اشحن بـ *123*1*2#").normalized)
        assertEquals(
            "*123*01012345678#",
            ussd10("كود الشحن *123*01012345678#").normalized,
        )
        assertEquals("*858*2#", ussd10("اشحن من خلال *858*2#").normalized)
        assertEquals("#100#", ussd10("#100#").normalized)
        assertEquals("##002#", ussd10("##002#").normalized)
        assertEquals("*#21#", ussd10("*#21#").normalized)
        assertEquals("*#06#", ussd10("*#06#").normalized)
        assertEquals("**21*+201012345678#", ussd10("**21*+201012345678#").normalized)
        // Spaced carrier printing and Arabic-Indic digits; raw text kept.
        val spaced = ussd10("اطلب * 100 # الآن")
        assertEquals("* 100 #", spaced.text)
        assertEquals("*100#", spaced.normalized)
        val arabic = ussd10("اتصل بـ *١٠٠#")
        assertEquals("*١٠٠#", arabic.text)
        assertEquals("*100#", arabic.normalized)
        assertEquals("*100#", ussd10("(*100#)").normalized)
        assertEquals("*100#", ussd10("*100#.").normalized)
        val two = spans10("اطلب *100# أو *200#")
            .filter { it.kind == SmartKind.USSD }
        assertEquals(2, two.size)
    }

    @Test
    fun phoneAndUssdTogether() {
        val kinds = spans10("اشترك الآن بـ *100*5# أو اتصل 19999").map { it.kind }
        assertEquals(listOf(SmartKind.USSD, SmartKind.PHONE), kinds)
        val kinds2 = spans10("لشحن الرصيد اطلب *100# أو اتصل على 0224681357")
            .map { it.kind }
        assertEquals(listOf(SmartKind.USSD, SmartKind.PHONE), kinds2)
    }
}

class PhoneUssd10RegressionTest {

    @Test
    fun otpFragmentDoesNotStealGroupedPhone() {
        // The exact 1.9.21 failure: OTP "1234 5678", phone gone.
        val en = spans10("Your verification code was sent to 010 1234 5678")
        assertEquals(listOf(SmartKind.PHONE), en.map { it.kind })
        assertEquals("+201012345678", en.single().normalized)
        val ar = spans10("رمز التحقق أرسل إلى 010 1234 5678")
        assertEquals(listOf(SmartKind.PHONE), ar.map { it.kind })
        // A real grouped OTP still works.
        assertEquals(
            listOf(SmartKind.OTP),
            spans10("Your code is 1234 5678").map { it.kind },
        )
        assertEquals(
            listOf(SmartKind.OTP),
            spans10("رمز التحقق 123 456").map { it.kind },
        )
        // OTP and phone in one message both survive.
        val both = spans10("Your OTP is 123456. Helpline 19999")
        assertEquals(
            listOf(SmartKind.OTP, SmartKind.PHONE), both.map { it.kind },
        )
        val both2 = spans10("code 123456, call 01012345678")
        assertEquals(
            listOf(SmartKind.OTP, SmartKind.PHONE), both2.map { it.kind },
        )
    }

    @Test
    fun promoContextDoesNotStealPhone() {
        // Carrier-offer wording used to turn the number into TECH_CODE.
        assertEquals(
            "+201012345678",
            phone10("خصم 50% اتصل 01012345678").normalized,
        )
        assertEquals(
            "+201012345678",
            phone10("عرض خاص! للاشتراك اتصل 01012345678 كود خصم SAVE50")
                .normalized,
        )
        assertEquals(
            "+201012345678",
            phone10("كود الخصم 123456 اتصل 01012345678").normalized,
        )
        // An explicit technical label right before the digits still wins.
        assertEquals(
            listOf(SmartKind.TECH_CODE),
            spans10("Serial number: 01012345678").map { it.kind },
        )
        assertEquals(
            listOf(SmartKind.TECH_CODE),
            spans10("الموديل 01012345678").map { it.kind },
        )
        // Numeric promo codes remain technical codes, not phones/OTP.
        noKind10("Use promo code 123456 today", SmartKind.PHONE)
        noKind10("Use promo code 123456 today", SmartKind.OTP)
    }
}

class PhoneUssd10NonDetectionTest {

    @Test
    fun plainNumbersDatesAndOrdersStayPlain() {
        noKind10("12345", SmartKind.PHONE)
        noKind10("19999", SmartKind.PHONE) // bare hotline shape, no label
        noKind10("Room 1012", SmartKind.PHONE)
        noKind10("Meeting on 23-12-2026", SmartKind.PHONE)
        noKind10("بتاريخ 23/12/2026", SmartKind.PHONE)
        noKind10("Date 2026-12-26", SmartKind.PHONE)
        noKind10("Order 12345678901 confirmed", SmartKind.PHONE)
        noKind10("Order number: 01012345678", SmartKind.PHONE)
        noKind10("رقم الطلب 01012345678", SmartKind.PHONE)
        noKind10("رقم الطلب: 12345678901", SmartKind.PHONE)
        // Labelled look-alikes of the new contiguous shapes stay plain.
        noKind10("Order number: 01712345678", SmartKind.PHONE)
        noKind10("رقم الطلب 0531234567", SmartKind.PHONE)
        noKind10("01312345678", SmartKind.PHONE) // not a real EG prefix
        noKind10("0101234567", SmartKind.PHONE) // 10 digits, mobile is 11
        noKind10("010123456789", SmartKind.PHONE) // 12 digits, not a mobile
        noKind10("Version 1.2.3 released", SmartKind.PHONE)
        noKind10("Price 19999 EGP", SmartKind.PHONE)
        noKind10("السعر 19999 جنيه", SmartKind.PHONE)
        noKind10("a01012345678", SmartKind.PHONE) // glued to a letter
        // A number inside a URL belongs to the URL.
        noKind10("https://example.com/01012345678", SmartKind.PHONE)
    }

    @Test
    fun incompleteOrFakeUssdStaysPlain() {
        noKind10("Dial *100 for balance", SmartKind.USSD) // no closing #
        noKind10("price 100#", SmartKind.USSD)
        noKind10("2 * 100 # items", SmartKind.USSD) // arithmetic
        noKind10("hashtag #100 trending", SmartKind.USSD)
        noKind10("Call 01012345678", SmartKind.USSD)
    }

    @Test
    fun rawTextIsNeverAltered() {
        val text = "رمز التحقق ٤٨٢٩١٠، اتصل على 010 1234 5678 أو اطلب *١٠٠# " +
            "بتاريخ 23.12.2026، المبلغ ٥٠٠ جنيه"
        val found = spans10(text)
        assertTrue(found.isNotEmpty())
        for (span in found) {
            assertEquals(span.text, text.substring(span.start, span.end))
        }
        assertEquals(found.sortedBy { it.start }, found)
        for (i in 1 until found.size) {
            assertTrue(found[i - 1].end <= found[i].start)
        }
        assertTrue(found.any { it.kind == SmartKind.PHONE })
        assertTrue(found.any { it.kind == SmartKind.USSD })
    }
}
