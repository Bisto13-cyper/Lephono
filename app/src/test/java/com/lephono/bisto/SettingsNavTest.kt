package com.lephono.bisto

import com.lephono.bisto.core.SettingsNav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsNavTest {

    @Test
    fun backFromManagerReturnsToCategoryNotClose() {
        val (stack, result) = SettingsNav.back(
            SettingsNav.Stack(category = "app", manager = "permissions")
        )
        assertEquals(SettingsNav.BackResult.POP_MANAGER, result)
        assertEquals("app", stack.category)
        assertNull(stack.manager)
    }

    @Test
    fun backFromCategoryReturnsToMainNotClose() {
        val (stack, result) = SettingsNav.back(
            SettingsNav.Stack(category = "contacts")
        )
        assertEquals(SettingsNav.BackResult.POP_CATEGORY, result)
        assertNull(stack.category)
        assertNull(stack.manager)
    }

    @Test
    fun backFromMainClosesSettingsOnly() {
        val (_, result) = SettingsNav.back(SettingsNav.Stack())
        assertEquals(SettingsNav.BackResult.CLOSE_SETTINGS, result)
    }

    @Test
    fun managerWithoutCategoryStillPopsManagerFirst() {
        // About opens from the main list with no category.
        val (stack, result) = SettingsNav.back(
            SettingsNav.Stack(manager = "about")
        )
        assertEquals(SettingsNav.BackResult.POP_MANAGER, result)
        assertNull(stack.manager)
    }

    @Test
    fun initialCategoryMapping() {
        assertEquals("contacts", SettingsNav.initialCategory("groups"))
        assertEquals("messages", SettingsNav.initialCategory("messages_groups"))
        assertEquals("phone", SettingsNav.initialCategory("phone"))
        assertNull(SettingsNav.initialCategory("app"))
        assertNull(SettingsNav.initialCategory(null))
    }
}
