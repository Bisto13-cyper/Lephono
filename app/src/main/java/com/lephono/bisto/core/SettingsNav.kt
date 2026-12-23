package com.lephono.bisto.core

/**
 * Settings navigation stack (1.9.17): main list -> category -> item
 * sub-screen. Back walks the stack one level at a time and only the
 * main list may close Settings; Back from a sub-screen must never
 * exit the app or restart Settings. The stack itself is hoisted in
 * MainActivity (rememberSaveable) so it survives the Settings
 * composable being disposed.
 */
object SettingsNav {

    data class Stack(val category: String? = null, val manager: String? = null)

    enum class BackResult { POP_MANAGER, POP_CATEGORY, CLOSE_SETTINGS }

    fun back(stack: Stack): Pair<Stack, BackResult> = when {
        stack.manager != null -> stack.copy(manager = null) to BackResult.POP_MANAGER
        stack.category != null -> stack.copy(category = null) to BackResult.POP_CATEGORY
        else -> stack to BackResult.CLOSE_SETTINGS
    }

    /** Category to open when Settings is entered from a tab/section. */
    fun initialCategory(section: String?): String? = when (section) {
        "groups" -> "contacts"
        "messages_groups" -> "messages"
        "contacts", "phone", "messages", "recent", "notes" -> section
        else -> null
    }
}
