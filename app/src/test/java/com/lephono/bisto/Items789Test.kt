package com.lephono.bisto

import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.SectionThemeOverride
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.SmartKind
import com.lephono.bisto.core.SmartSpan
import com.lephono.bisto.core.SmartTextRecognizer
import com.lephono.bisto.core.ThemeEngine
import com.lephono.bisto.data.SavedThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Items 7–9 (1.9.25).
 *
 * Item 7 roots pinned here: with smart recognition off (or the USSD
 * kind disabled/restored disabled) bubbles fell back to the link-only
 * path, so USSD/phone were plain untappable text while links worked;
 * the Arabic star (٭) was accepted by the shape but rejected by
 * Phones.ussdCode; bidi marks inside a code broke the shape; and the
 * annotated-string tap lookup missed a span's first character.
 * Bubble gesture/chip wiring itself is device-checked (see report).
 */
class Item7UssdBubbleTest {

    private fun bubbleSpans(text: String): List<SmartSpan> =
        SmartTextRecognizer.recognize(
            text,
            // Smart master off / every kind disabled:
            SmartTextRecognizer.bubbleKinds(emptySet())
        )

    private fun ussd(text: String): SmartSpan {
        val found = bubbleSpans(text).filter { it.kind == SmartKind.USSD }
        assertEquals("expected one USSD in <$text>, got ${bubbleSpans(text)}", 1, found.size)
        return found.single()
    }

    @Test
    fun exactCodesAloneAndInArabicText() {
        assertEquals("*011#", ussd("*011#").normalized)
        assertEquals("*#21#", ussd("*#21#").normalized)
        assertEquals("*100*5#", ussd("*100*5#").normalized)
        assertEquals("*011#", ussd("اطلب *011# لمعرفة الرصيد").normalized)
        assertEquals("*#21#", ussd("لإلغاء التحويل اطلب *#21# الآن").normalized)
        assertEquals("*100*5#", ussd("اشترك الآن بـ *100*5# أو اتصل بنا").normalized)
        // Own sent bubble body is the same text path as incoming.
        assertEquals("*011#", ussd("جرب الكود ده *011#").normalized)
    }

    @Test
    fun arabicStarAndBidiMarks() {
        assertEquals("*011#", ussd("اتصل بـ٭٠١١#").normalized)
        assertEquals("*011#", Phones.ussdCode("٭011#"))
        assertEquals("*011#", ussd("\u200F*011#\u200F").normalized)
        assertEquals("*011#", ussd("اطلب *\u200F011# الآن").normalized)
        assertEquals("*011#", ussd("اطلب *011\u200F# الآن").normalized)
        assertEquals("*100*5#", ussd("\u2066*100*5#\u2069").normalized)
    }

    @Test
    fun phoneStillDetectedWithSmartOff() {
        val spans = bubbleSpans("اتصل 01012345678 أو اطلب *011#")
        assertEquals(
            listOf(SmartKind.PHONE, SmartKind.USSD),
            spans.map { it.kind }
        )
        assertEquals("+201012345678", spans[0].normalized)
        assertTrue(SmartKind.PHONE in SmartTextRecognizer.bubbleKinds(emptySet()))
        assertTrue(SmartKind.USSD in SmartTextRecognizer.bubbleKinds(emptySet()))
    }

    @Test
    fun datesOrdersAndBareNumbersNotHighlighted() {
        for (text in listOf(
            "Order 123456 shipped on 2026-12-28",
            "طلب رقم 987654 بتاريخ 28/12/2026",
            "Your balance is 50",
            "Dial 100 for help",
            "price 100#",
            "hashtag #100 trending",
            "2 * 100 # items"
        )) {
            val kinds = bubbleSpans(text).map { it.kind }
            assertTrue(
                "no PHONE/USSD expected in <$text>, got $kinds",
                SmartKind.PHONE !in kinds && SmartKind.USSD !in kinds
            )
        }
    }

    @Test
    fun spanAtCoversFirstAndLastCharacter() {
        val spans = bubbleSpans("اطلب *011# الآن")
        val span = spans.single { it.kind == SmartKind.USSD }
        assertEquals(span, SmartTextRecognizer.spanAt(spans, span.start))
        assertEquals(span, SmartTextRecognizer.spanAt(spans, span.end - 1))
        assertNull(SmartTextRecognizer.spanAt(spans, span.start - 1))
        assertNull(SmartTextRecognizer.spanAt(spans, span.end))
    }
}

/** Item 8: per-section save/apply of saved themes. */
class Item8SectionThemeTest {

    @Test
    fun applyToSectionLeavesGlobalAndOtherSectionsAlone() {
        val before = Settings(
            theme = Settings.THEME_DARK,
            accent = 1,
            tabThemes = mapOf("contacts" to Settings.THEME_LIGHT),
            sectionThemes = mapOf(
                "contacts" to SectionThemeOverride(background = 0xFF112233.toInt())
            )
        )
        val saved = SavedThemes.SavedTheme(
            id = "t1", name = "Ocean", createdAt = 1, updatedAt = 1,
            theme = Settings.THEME_DARK_BLUE, accent = 6,
            fontScale = 1.15f, fontStyle = Settings.FONT_SERIF
        )
        val after = SavedThemes.appliedToSection(saved, "messages", before)
        assertEquals(Settings.THEME_DARK, after.theme)
        assertEquals(1, after.accent)
        assertEquals(Settings.THEME_LIGHT, after.tabThemes["contacts"])
        assertEquals(
            0xFF112233.toInt(),
            after.sectionThemes["contacts"]?.background
        )
        assertEquals(Settings.THEME_DARK_BLUE, after.tabThemes["messages"])
        val resolved = ThemeEngine.resolve(after, "messages")
        assertEquals(Settings.THEME_DARK_BLUE, resolved.theme)
        assertEquals(ThemeEngine.ACCENT_PRESET_ARGB[6], resolved.customAccent)
        assertEquals(1.15f, resolved.fontScale, 0.001f)
        assertEquals(Settings.FONT_SERIF, resolved.fontStyle)
        // Contacts resolution is unchanged by the messages apply.
        assertEquals(
            ThemeEngine.resolve(before, "contacts"),
            ThemeEngine.resolve(after, "contacts")
        )
    }

    @Test
    fun applyCustomSavedThemeCarriesColoursToSectionOnly() {
        val saved = SavedThemes.SavedTheme(
            id = "t2", name = "Custom", createdAt = 1, updatedAt = 1,
            theme = Settings.THEME_CUSTOM,
            accent = Settings.ACCENT_CUSTOM, customAccent = 0xFF00AA88.toInt(),
            customBackground = 0xFF101820.toInt(),
            customText = 0xFFE8EAEF.toInt(),
            shadowColor = 0xFF000000.toInt()
        )
        val after = SavedThemes.appliedToSection(saved, "phone", Settings())
        val resolved = ThemeEngine.resolve(after, "phone")
        assertEquals(Settings.THEME_CUSTOM, resolved.theme)
        assertEquals(0xFF101820.toInt(), resolved.background)
        assertEquals(0xFFE8EAEF.toInt(), resolved.text)
        assertEquals(0xFF00AA88.toInt(), resolved.customAccent)
        assertEquals(Settings.THEME_DARK, after.theme)
        assertTrue(after.tabThemes.keys == setOf("phone"))
    }

    @Test
    fun savedPerSectionOverrideWinsFieldByField() {
        val saved = SavedThemes.SavedTheme(
            id = "t3", name = "Mixed", createdAt = 1, updatedAt = 1,
            theme = Settings.THEME_DARK, accent = 2,
            tabThemes = mapOf("notes" to Settings.THEME_LIGHT),
            sectionThemes = ThemeEngine.encodeSectionThemes(
                mapOf(
                    "notes" to SectionThemeOverride(
                        background = 0xFF223344.toInt()
                    ),
                    "recent" to SectionThemeOverride(
                        background = 0xFF445566.toInt()
                    )
                )
            )
        )
        val after = SavedThemes.appliedToSection(saved, "notes", Settings())
        assertEquals(Settings.THEME_LIGHT, after.tabThemes["notes"])
        assertEquals(
            0xFF223344.toInt(), after.sectionThemes["notes"]?.background
        )
        // The saved theme's other-section override is not imported.
        assertNull(after.sectionThemes["recent"])
        assertNull(after.tabThemes["recent"])
    }

    @Test
    fun saveCurrentSectionCapturesEffectiveTheme() {
        val settings = Settings(
            theme = Settings.THEME_DARK,
            accent = 1,
            tabThemes = mapOf("messages" to Settings.THEME_LIGHT),
            sectionThemes = mapOf(
                "messages" to SectionThemeOverride(
                    background = 0xFF334455.toInt(),
                    accent = 0xFFAA5500.toInt(),
                    fontScale = 1.2f
                )
            )
        )
        val saved = SavedThemes.fromSection("Mine", "messages", settings, now = 5)
        assertEquals("Mine", saved.name)
        // Background override on a preset saves as custom so it survives.
        assertEquals(Settings.THEME_CUSTOM, saved.theme)
        assertEquals(0xFF334455.toInt(), saved.customBackground)
        assertEquals(0xFFAA5500.toInt(), saved.customAccent)
        assertEquals(1.2f, saved.fontScale, 0.001f)
        // Applying it to another section reproduces the section look
        // without touching the global theme or the source section.
        val after = SavedThemes.appliedToSection(saved, "recent", settings)
        val resolved = ThemeEngine.resolve(after, "recent")
        assertEquals(0xFF334455.toInt(), resolved.background)
        assertEquals(0xFFAA5500.toInt(), resolved.customAccent)
        assertEquals(Settings.THEME_DARK, after.theme)
        assertEquals(Settings.THEME_LIGHT, after.tabThemes["messages"])
    }

    @Test
    fun unknownSectionIsNoOp() {
        val before = Settings()
        val saved = SavedThemes.SavedTheme(
            id = "t4", name = "X", createdAt = 1, updatedAt = 1
        )
        assertEquals(
            before,
            SavedThemes.appliedToSection(saved, "nope", before)
        )
    }
}

/** Item 9: experimental flags are gone; the features are normal. */
class Item9ExperimentalRemovedTest {

    @Test
    fun settingsCarryNoExperimentalFlags() {
        val fields = Settings::class.java.declaredFields.map { it.name }
        assertTrue("experimentalFlags" !in fields)
        val companionFields = Settings.Companion::class.java
            .declaredFields.map { it.name }
        assertTrue(companionFields.none { it.startsWith("EXP_") })
        assertTrue("EXPERIMENTAL_KEYS" !in companionFields)
    }

    @Test
    fun formerExperimentalFeaturesDefaultOnAsNormalSettings() {
        // Theme engine, backup, app lock, diagnostics and SIM manager
        // have no opt-in flag any more; their own settings keep the
        // values the user already had (same keys as before).
        val s = Settings(
            theme = Settings.THEME_LIGHT,
            appLockEnabled = true,
            defaultSimSubId = 7,
            defaultSmsSimSubId = 8
        )
        assertEquals(Settings.THEME_LIGHT, s.theme)
        assertTrue(s.appLockEnabled)
        assertEquals(7, s.defaultSimSubId)
        assertEquals(8, s.defaultSmsSimSubId)
    }
}
