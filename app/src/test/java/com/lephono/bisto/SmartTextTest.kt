package com.lephono.bisto

import com.lephono.bisto.core.SmartKind
import com.lephono.bisto.core.SmartSpan
import com.lephono.bisto.core.SmartTextRecognizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun recognize(
    text: String,
    enabled: Set<SmartKind> = SmartKind.entries.toSet(),
): List<SmartSpan> = SmartTextRecognizer.recognize(text, enabled)

private fun kinds(text: String): List<SmartKind> = recognize(text).map { it.kind }

private fun only(text: String, kind: SmartKind): SmartSpan {
    val spans = recognize(text).filter { it.kind == kind }
    assertEquals("expected exactly one $kind in <$text>, got ${recognize(text)}", 1, spans.size)
    return spans.single()
}

private fun none(text: String, kind: SmartKind) {
    val spans = recognize(text).filter { it.kind == kind }
    assertTrue("expected no $kind in <$text>, got $spans", spans.isEmpty())
}

class SmartTextContractTest {

    @Test
    fun emptyAndBlankInput() {
        assertEquals(emptyList<SmartSpan>(), recognize(""))
        assertEquals(emptyList<SmartSpan>(), recognize("   \n  "))
        assertEquals(emptyList<SmartSpan>(), recognize("hello world, nothing to see"))
    }

    @Test
    fun enabledFilterIsRespected() {
        val text = "code 123456, call 01012345678, see https://example.com"
        assertEquals(
            listOf(SmartKind.PHONE),
            recognize(text, setOf(SmartKind.PHONE)).map { it.kind },
        )
        assertEquals(emptyList<SmartSpan>(), recognize(text, emptySet()))
    }

    @Test
    fun spansAreRawSlicesSortedAndNonOverlapping() {
        val text = "رمز التحقق ٤٨٢٩١٠، اتصل على 01012345678 أو زر https://example.com/pay " +
            "المبلغ ٥٠٠ جنيه بتاريخ 23.12.2026 الساعة ٥ مساءً، كود الشحن *100#"
        val spans = recognize(text)
        assertTrue(spans.isNotEmpty())
        for (span in spans) {
            assertEquals(span.text, text.substring(span.start, span.end))
            assertTrue(span.start < span.end)
        }
        assertEquals(spans.sortedBy { it.start }, spans)
        for (i in 1 until spans.size) {
            assertTrue("overlap: ${spans[i - 1]} vs ${spans[i]}", spans[i - 1].end <= spans[i].start)
        }
    }

    @Test
    fun normalizedDefaultsToText() {
        val span = SmartSpan(SmartKind.OTP, 0, 6, "123456")
        assertEquals("123456", span.normalized)
    }
}

class SmartTextOtpTest {

    @Test
    fun englishContext() {
        assertEquals("123456", only("Your verification code is 123456", SmartKind.OTP).normalized)
        assertEquals("482910", only("482910 is your OTP. Do not share it.", SmartKind.OTP).normalized)
        assertEquals("1234", only("Enter the one-time passcode: 1234", SmartKind.OTP).normalized)
        assertEquals("123456", only("Your code is 123 456", SmartKind.OTP).normalized)
        assertEquals("12345678", only("Security code 1234-5678", SmartKind.OTP).normalized)
        assertEquals("9876", only("PIN: 9876", SmartKind.OTP).normalized)
    }

    @Test
    fun arabicContextAndDigits() {
        val span = only("رمز التحقق الخاص بك هو ٤٨٢٩١٠", SmartKind.OTP)
        assertEquals("٤٨٢٩١٠", span.text) // raw slice untouched
        assertEquals("482910", span.normalized) // Arabic-Indic digits normalized
        assertEquals("123456", only("كود التأكيد: 123456", SmartKind.OTP).normalized)
        assertEquals("654321", only("الرقم السري 654321 لا تشاركه مع أحد", SmartKind.OTP).normalized)
        assertEquals("112233", only("رمز الدخول ۱۱۲۲۳۳", SmartKind.OTP).normalized)
    }

    @Test
    fun germanContext() {
        assertEquals("123456", only("Ihr Bestätigungscode lautet 123456", SmartKind.OTP).normalized)
        assertEquals("654321", only("Verifizierungscode: 654321", SmartKind.OTP).normalized)
        assertEquals("135790", only("Ihr Einmalcode ist 135790", SmartKind.OTP).normalized)
        assertEquals("2468", only("TAN: 2468", SmartKind.OTP).normalized)
    }

    @Test
    fun bareNumbersAreNotOtp() {
        none("Order total 123456 items", SmartKind.OTP)
        none("I counted 1234 sheep and 567890 stars", SmartKind.OTP)
        none("The year 2026 will be great", SmartKind.OTP)
        // Too short / too long even with context.
        none("Your code is 123", SmartKind.OTP)
        none("Your code is 123456789", SmartKind.OTP)
        // Context in a previous sentence does not bless the next one.
        none("Enter the code. The parcel 123456 shipped yesterday.", SmartKind.OTP)
    }

    @Test
    fun nonOtpCodesAreExcluded() {
        none("Use promo code 123456 for a discount", SmartKind.OTP)
        none("Coupon code: 654321", SmartKind.OTP)
        none("ZIP code 12345", SmartKind.OTP)
        none("Postal code 10115", SmartKind.OTP)
        none("Tracking code 12345678", SmartKind.OTP)
        none("Error code 4041 occurred", SmartKind.OTP)
        none("كود الخصم 123456", SmartKind.OTP)
        none("رقم تتبع الشحنة 12345678", SmartKind.OTP)
    }

    @Test
    fun phoneAndAmountAreNotOtp() {
        val spans = recognize("Your verification code was sent to 01012345678")
        assertEquals(listOf(SmartKind.PHONE), spans.map { it.kind })
        // A number touching a currency marker is an amount, even near "code".
        val amount = recognize("code: 500 EGP")
        assertEquals(listOf(SmartKind.CURRENCY), amount.map { it.kind })
        // Part of a date is not an OTP.
        none("code expires 23.12.2026", SmartKind.OTP)
    }
}

class SmartTextPhoneTest {

    @Test
    fun egyptianMobiles() {
        assertEquals("+201012345678", only("Call 01012345678 now", SmartKind.PHONE).normalized)
        assertEquals("+201112345678", only("011 1234 5678", SmartKind.PHONE).normalized)
        assertEquals("+201212345678", only("012-1234-5678", SmartKind.PHONE).normalized)
        assertEquals("+201512345678", only("(015) 1234 5678", SmartKind.PHONE).normalized)
        val arabic = only("اتصل على ٠١٠١٢٣٤٥٦٧٨", SmartKind.PHONE)
        assertEquals("٠١٠١٢٣٤٥٦٧٨", arabic.text)
        assertEquals("+201012345678", arabic.normalized)
    }

    @Test
    fun egyptianLandlines() {
        assertEquals("+20224681357", only("Cairo office 0224681357", SmartKind.PHONE).normalized)
        assertEquals("+20224681357", only("02 2468 1357", SmartKind.PHONE).normalized)
        assertEquals("+2034681357", only("Alexandria 034681357", SmartKind.PHONE).normalized)
        assertEquals("+2065246813", only("Hurghada 065246813", SmartKind.PHONE).normalized)
        assertEquals("+20224681357", only("المكتب ٠٢٢٤٦٨١٣٥٧", SmartKind.PHONE).normalized)
    }

    @Test
    fun internationalFormats() {
        assertEquals("+201012345678", only("+20 101 234 5678", SmartKind.PHONE).normalized)
        assertEquals("+201012345678", only("00201012345678", SmartKind.PHONE).normalized)
        assertEquals("+201012345678", only("20 101 234 5678", SmartKind.PHONE).normalized)
        assertEquals("+491712345678", only("+49 171 2345678", SmartKind.PHONE).normalized)
        assertEquals("+15551234567", only("+1 (555) 123-4567", SmartKind.PHONE).normalized)
        assertEquals("+15551234567", only("555-123-4567", SmartKind.PHONE).normalized)
        assertEquals("+15551234567", only("(555) 123-4567", SmartKind.PHONE).normalized)
        assertEquals("01712345678", only("0171 234 5678", SmartKind.PHONE).normalized)
    }

    @Test
    fun phoneFalsePositives() {
        none("Meeting on 23-12-2026", SmartKind.PHONE)
        none("Order 12345678901 confirmed", SmartKind.PHONE) // 11 digits, not EG mobile
        none("Room 12345", SmartKind.PHONE)
        none("Version 1.2.3 released", SmartKind.PHONE)
    }
}

class SmartTextUrlEmailTest {

    @Test
    fun urls() {
        assertEquals(
            "https://example.com/pay?id=42",
            only("Pay at https://example.com/pay?id=42 now", SmartKind.URL).normalized,
        )
        assertEquals("https://www.example.com", only("see www.example.com.", SmartKind.URL).normalized)
        assertEquals("https://example.com.eg", only("زر example.com.eg الآن", SmartKind.URL).normalized)
        assertEquals(
            "https://sub.example.co.uk/path",
            only("(sub.example.co.uk/path)", SmartKind.URL).normalized,
        )
        // Sentence punctuation is not part of the link.
        val span = only("Visit https://example.com/a.", SmartKind.URL)
        assertEquals("https://example.com/a", span.text)
    }

    @Test
    fun emails() {
        assertEquals(
            "ahmed.ali+tag@example.com",
            only("Mail Ahmed.Ali+tag@Example.COM please", SmartKind.EMAIL).normalized,
        )
        assertEquals(
            "support@company.com.eg",
            only("راسلنا على support@company.com.eg", SmartKind.EMAIL).normalized,
        )
        // The domain of an e-mail is not also a URL.
        assertEquals(
            listOf(SmartKind.EMAIL),
            kinds("contact me at ahmed@example.com today"),
        )
    }

    @Test
    fun urlFalsePositives() {
        none("Open the file report.pdf please", SmartKind.URL)
        none("We use version 1.2.3 here", SmartKind.URL)
        none("Meet me at Main.Street tomorrow", SmartKind.URL)
        none("write to ahmed@ home", SmartKind.EMAIL)
    }
}

class SmartTextTrackingTest {

    @Test
    fun knownCarrierPatterns() {
        assertEquals(
            "1Z999AA10123456784",
            only("UPS parcel 1Z999AA10123456784 shipped", SmartKind.TRACKING).normalized,
        )
        assertEquals(
            "RR123456785EG", // valid UPU S10 check digit
            only(" parcel RR123456785EG arrived", SmartKind.TRACKING).normalized,
        )
        assertEquals(
            "TBA123456789012",
            only("Amazon TBA123456789012 out for delivery", SmartKind.TRACKING).normalized,
        )
        assertEquals(
            "JD014600006281234567",
            only("JD014600006281234567", SmartKind.TRACKING).normalized,
        )
        assertEquals(
            "9400111899562123456789",
            only("9400111899562123456789", SmartKind.TRACKING).normalized,
        )
    }

    @Test
    fun contextGatedNumbers() {
        assertEquals(
            "123456789012",
            only("FedEx tracking number: 123456789012", SmartKind.TRACKING).normalized,
        )
        assertEquals(
            "1234567890",
            only("رقم تتبع الشحنة 1234567890", SmartKind.TRACKING).normalized,
        )
        assertEquals(
            "12345678901",
            only("Sendungsnummer 12345678901", SmartKind.TRACKING).normalized,
        )
        assertEquals(
            "ABC1234567",
            only("Tracking code ABC1234567", SmartKind.TRACKING).normalized,
        )
        // Phone-shaped, but explicit tracking phrasing wins.
        assertEquals(
            listOf(SmartKind.TRACKING),
            kinds("Tracking number: 01012345678"),
        )
    }

    @Test
    fun trackingFalsePositives() {
        // A phone number in a delivery message stays a phone number.
        assertEquals(
            listOf(SmartKind.PHONE),
            kinds("Your parcel arrives tomorrow, call 01012345678"),
        )
        // Bare long numbers without context or a known shape are nothing.
        none("Reference 123456789012 in the system", SmartKind.TRACKING)
        // Invalid S10 check digit and no tracking context.
        none("Code RR123456780EG noted", SmartKind.TRACKING)
        // A delivery date is a date, not a tracking number.
        val spans = recognize("Delivery date: 23-12-2026")
        assertEquals(listOf(SmartKind.DATE_TIME), spans.map { it.kind })
    }
}

class SmartTextDateTimeTest {

    @Test
    fun numericDates() {
        assertEquals("2026-12-23", only("on 2026-12-23 ok", SmartKind.DATE_TIME).normalized)
        assertEquals("2026-12-23", only("am 23.12.2026", SmartKind.DATE_TIME).normalized)
        assertEquals("2026-12-23", only("في 23/12/2026", SmartKind.DATE_TIME).normalized)
        assertEquals("2026-12-23", only("23-12-26", SmartKind.DATE_TIME).normalized)
        assertEquals("2026-12-23", only("٢٣/١٢/٢٠٢٦", SmartKind.DATE_TIME).normalized)
        assertEquals("2024-02-29", only("29.02.2024", SmartKind.DATE_TIME).normalized)
    }

    @Test
    fun monthNameDates() {
        assertEquals("2026-12-23", only("23 December 2026", SmartKind.DATE_TIME).normalized)
        assertEquals("2026-12-23", only("December 23, 2026", SmartKind.DATE_TIME).normalized)
        assertEquals("2026-12-23", only("23. Dezember 2026", SmartKind.DATE_TIME).normalized)
        assertEquals("2026-12-23", only("٢٣ ديسمبر ٢٠٢٦", SmartKind.DATE_TIME).normalized)
        assertEquals("2026-01-05", only("5 يناير 2026", SmartKind.DATE_TIME).normalized)
        assertEquals("12-23", only("on 23 Dec", SmartKind.DATE_TIME).normalized)
        assertEquals("2026-12", only("in December 2026", SmartKind.DATE_TIME).normalized)
    }

    @Test
    fun times() {
        assertEquals("14:30", only("at 14:30 sharp", SmartKind.DATE_TIME).normalized)
        assertEquals("17:30", only("at 5:30 pm", SmartKind.DATE_TIME).normalized)
        assertEquals("05:30", only("at 5:30 AM", SmartKind.DATE_TIME).normalized)
        assertEquals("00:15", only("12:15 am", SmartKind.DATE_TIME).normalized)
        assertEquals("17:00", only("5pm", SmartKind.DATE_TIME).normalized)
        assertEquals("17:30", only("الساعة ٥:٣٠ مساءً", SmartKind.DATE_TIME).normalized)
        assertEquals("17:00", only("الساعة ٥ مساءً", SmartKind.DATE_TIME).normalized)
        assertEquals("14:30", only("um 14.30 Uhr", SmartKind.DATE_TIME).normalized)
        assertEquals("14:00", only("um 14 Uhr", SmartKind.DATE_TIME).normalized)
        assertEquals("09:05:07", only("09:05:07", SmartKind.DATE_TIME).normalized)
    }

    @Test
    fun combinedDateTime() {
        val span = only("Meeting 23 December 2026, 14:30 in Cairo", SmartKind.DATE_TIME)
        assertEquals("2026-12-23T14:30", span.normalized)
        assertEquals("23 December 2026, 14:30", span.text)
        assertEquals(
            "2026-12-23T17:00",
            only("٢٣ ديسمبر ٢٠٢٦ الساعة ٥ مساءً", SmartKind.DATE_TIME).normalized,
        )
        assertEquals(
            "2026-12-23T14:30",
            only("2026-12-23T14:30", SmartKind.DATE_TIME).normalized,
        )
    }

    @Test
    fun dateTimeFalsePositives() {
        none("on 31.02.2026", SmartKind.DATE_TIME) // not a real date
        none("on 29.02.2026", SmartKind.DATE_TIME) // 2026 is not a leap year
        none("score was 90:45", SmartKind.DATE_TIME)
        none("ratio 3:2 mix", SmartKind.DATE_TIME)
        none("call at 25:70", SmartKind.DATE_TIME)
    }
}

class SmartTextCurrencyTest {

    @Test
    fun symbolsAndCodes() {
        assertEquals("1250.5 USD", only("Total $1,250.50 due", SmartKind.CURRENCY).normalized)
        assertEquals("500 EGP", only("EGP 500", SmartKind.CURRENCY).normalized)
        assertEquals("500 EGP", only("500 EGP", SmartKind.CURRENCY).normalized)
        assertEquals("500 EGP", only("500 LE", SmartKind.CURRENCY).normalized)
        assertEquals("99.99 EUR", only("99.99€", SmartKind.CURRENCY).normalized)
        assertEquals("250 GBP", only("£250", SmartKind.CURRENCY).normalized)
        assertEquals("-50 USD", only("refund -$50", SmartKind.CURRENCY).normalized)
    }

    @Test
    fun arabicCurrency() {
        val span = only("المبلغ ٥٠٠ جنيه", SmartKind.CURRENCY)
        assertEquals("٥٠٠ جنيه", span.text)
        assertEquals("500 EGP", span.normalized)
        assertEquals("1250.5 EGP", only("١٢٥٠٫٥٠ ج.م", SmartKind.CURRENCY).normalized)
        assertEquals("300 SAR", only("300 ر.س", SmartKind.CURRENCY).normalized)
        assertEquals("750 AED", only("٧٥٠ درهم", SmartKind.CURRENCY).normalized)
    }

    @Test
    fun groupingAndDecimalConventions() {
        assertEquals("1250.5 EUR", only("1.250,50 €", SmartKind.CURRENCY).normalized)
        assertEquals("12.5 EUR", only("12,50 €", SmartKind.CURRENCY).normalized)
        assertEquals("1250 EUR", only("1.250 €", SmartKind.CURRENCY).normalized)
        assertEquals("1.25 USD", only("$1.250", SmartKind.CURRENCY).normalized)
        assertEquals("1250 USD", only("$1,250", SmartKind.CURRENCY).normalized)
        assertEquals("500 EUR", only("500 Euro", SmartKind.CURRENCY).normalized)
    }

    @Test
    fun currencyFalsePositives() {
        none("battery at 85%", SmartKind.CURRENCY)
        none("temperature 30 degrees", SmartKind.CURRENCY)
        none("I have 500 apples", SmartKind.CURRENCY)
    }
}

class SmartTextUssdAddressTechTest {

    @Test
    fun ussdCodes() {
        assertEquals("*100#", only("Dial *100# for balance", SmartKind.USSD).normalized)
        assertEquals("*123*1*2#", only("اشحن بـ *123*1*2#", SmartKind.USSD).normalized)
        assertEquals("*#06#", only("*#06#", SmartKind.USSD).normalized)
        assertEquals("*#*#4636#*#*", only("*#*#4636#*#*", SmartKind.USSD).normalized)
        val arabic = only("اتصل بـ *١٠٠#", SmartKind.USSD)
        assertEquals("*١٠٠#", arabic.text)
        assertEquals("*100#", arabic.normalized)
        none("Dial *100 for balance", SmartKind.USSD) // no closing #
        none("price 100#", SmartKind.USSD)
    }

    @Test
    fun addresses() {
        assertEquals(
            "12 Main Street, Cairo",
            only("Deliver to 12 Main Street, Cairo please", SmartKind.ADDRESS).normalized,
        )
        assertEquals(
            "221B Baker Street",
            only("221B Baker Street", SmartKind.ADDRESS).normalized,
        )
        assertEquals(
            "Hauptstraße 12, 10115 Berlin",
            only("Hauptstraße 12, 10115 Berlin", SmartKind.ADDRESS).normalized,
        )
        assertEquals(
            "Berliner Straße 5",
            only("Berliner Straße 5", SmartKind.ADDRESS).normalized,
        )
        val arabic = only("العنوان: شارع التحرير رقم ٥، القاهرة", SmartKind.ADDRESS)
        assertEquals("شارع التحرير رقم ٥، القاهرة", arabic.text)
        assertEquals("شارع التحرير رقم 5، القاهرة", arabic.normalized)
        assertEquals(
            "P.O. Box 1234",
            only("Write to P.O. Box 1234", SmartKind.ADDRESS).normalized,
        )
    }

    @Test
    fun addressFalsePositives() {
        none("I walked down the street yesterday", SmartKind.ADDRESS)
        none("شارع في المدينة", SmartKind.ADDRESS)
    }

    @Test
    fun technicalCodes() {
        assertEquals(
            "490154203237518", // Luhn-valid IMEI
            only("device 490154203237518 registered", SmartKind.TECH_CODE).normalized,
        )
        assertEquals(
            "AA:BB:CC:DD:EE:FF",
            only("MAC aa-bb-cc-dd-ee-ff", SmartKind.TECH_CODE).normalized,
        )
        assertEquals("192.168.1.1", only("router 192.168.1.1", SmartKind.TECH_CODE).normalized)
        none("router 999.168.1.1", SmartKind.TECH_CODE)
        assertEquals(
            "550e8400-e29b-41d4-a716-446655440000",
            only("id 550E8400-E29B-41D4-A716-446655440000", SmartKind.TECH_CODE).normalized,
        )
        assertEquals(
            "EG380019000500000000263180002",
            only("IBAN EG38 0019 0005 0000 0000 2631 8000 2", SmartKind.TECH_CODE).normalized,
        )
        none("IBAN EG380019000500000000263180003", SmartKind.TECH_CODE) // bad mod-97
        assertEquals("v1.2.3", only("update to v1.2.3 now", SmartKind.TECH_CODE).normalized)
        assertEquals("ERR-404", only("failed with ERR_404", SmartKind.TECH_CODE).normalized)
        assertEquals("0xdead", only("value 0xDEAD", SmartKind.TECH_CODE).normalized)
        assertEquals(
            "AB-12345-CD",
            only("Serial number: AB-12345-CD", SmartKind.TECH_CODE).normalized,
        )
        assertEquals(
            "SAVE20",
            only("Use promo code SAVE20 today", SmartKind.TECH_CODE).normalized,
        )
        assertEquals(
            "#A1B2C3",
            only("color #a1b2c3 chosen", SmartKind.TECH_CODE).normalized,
        )
        none("hashtag #abcdef trending", SmartKind.TECH_CODE)
        // Alphanumeric verification codes are technical codes (OTP is digits).
        assertEquals(
            listOf(SmartKind.TECH_CODE),
            kinds("Your verification code is ABC123"),
        )
        // Numeric promo codes are technical codes, not OTP.
        assertEquals(
            listOf(SmartKind.TECH_CODE),
            kinds("Use promo code 123456 today"),
        )
        // Error-code digits are technical, not OTP.
        assertEquals(
            listOf(SmartKind.TECH_CODE),
            kinds("Error code 4041 occurred"),
        )
    }
}

class SmartTextMixedTest {

    @Test
    fun arabicBankMessage() {
        val text = "رمز التحقق 482910 لعملية بقيمة ١٥٠٠ جنيه بتاريخ 23/12/2026. " +
            "للاستفسار اتصل على 01012345678 أو زر https://bank.example.com.eg"
        assertEquals(
            listOf(
                SmartKind.OTP, SmartKind.CURRENCY, SmartKind.DATE_TIME,
                SmartKind.PHONE, SmartKind.URL,
            ),
            kinds(text),
        )
    }

    @Test
    fun englishShipmentMessage() {
        val text = "Your parcel is out for delivery. Tracking number: 123456789012. " +
            "Arriving 23 December 2026 at 5:30 pm to 12 Main Street, Cairo. " +
            "Questions? mail help@shop.example.com"
        assertEquals(
            listOf(
                SmartKind.TRACKING, SmartKind.DATE_TIME,
                SmartKind.ADDRESS, SmartKind.EMAIL,
            ),
            kinds(text),
        )
    }

    @Test
    fun germanMessage() {
        val text = "Ihr Bestätigungscode lautet 135790. Betrag: 1.250,50 €, " +
            "fällig am 23. Dezember 2026 um 14.30 Uhr. Rückfragen: +49 171 2345678"
        assertEquals(
            listOf(
                SmartKind.OTP, SmartKind.CURRENCY,
                SmartKind.DATE_TIME, SmartKind.PHONE,
            ),
            kinds(text),
        )
    }

    @Test
    fun ussdAndPhoneInOneMessage() {
        val text = "لشحن الرصيد اطلب *100# أو اتصل بخدمة العملاء على 0224681357"
        assertEquals(listOf(SmartKind.USSD, SmartKind.PHONE), kinds(text))
    }
}
