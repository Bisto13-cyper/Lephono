package com.lephono.bisto.core

/**
 * Pure navigation history for MainActivity (1.9.23 item 2).
 *
 * Root cause this replaces: destinations were independent booleans
 * (openContact / openThread / showSettings / showFamilyTree / ...) with a
 * fixed rendering precedence and a BackHandler that cleared flags in that
 * same fixed order. Nothing recorded where the user actually came from, so
 * e.g. FamilyTree -> contact -> Back landed on whatever tab happened to be
 * selected underneath (often Phone, the default) instead of the tree, tab
 * switches left no history at all (Back exited the app), and a flag whose
 * screen was not even visible (a deleted contact id) could swallow a Back
 * press meant for the visible screen.
 *
 * The stack holds whole destinations, oldest first; [current] is what is
 * on screen. Navigating to a destination already in the stack truncates
 * back to it instead of pushing a second copy, so A -> B -> A -> B can
 * never grow a duplicate loop, and consecutive duplicates are ignored.
 * Back pops exactly one destination and reveals the actual previous one;
 * at the root there is nothing to pop and the system may exit.
 */
class NavStack<T>(root: T) {

    private val stack = ArrayList<T>().apply { add(root) }

    /** Oldest first, current last. A copy; mutating it changes nothing. */
    val entries: List<T> get() = stack.toList()

    val current: T get() = stack.last()

    val canGoBack: Boolean get() = stack.size > 1

    /**
     * Go to [destination]. Returns false when it is already current.
     * When it already exists deeper in the stack, everything above it is
     * dropped (returning to a known place, not stacking a copy of it).
     */
    fun navigate(destination: T): Boolean {
        if (destination == current) return false
        val existing = stack.indexOf(destination)
        if (existing >= 0) {
            while (stack.size > existing + 1) stack.removeAt(stack.lastIndex)
        } else {
            stack.add(destination)
        }
        return true
    }

    /** Back one step; returns the destination now current, or null at root. */
    fun back(): T? {
        if (!canGoBack) return null
        stack.removeAt(stack.lastIndex)
        return current
    }

    /**
     * Rewrite the current destination in place without touching history:
     * for state that belongs to the current screen but is not itself a
     * place the user navigated to (e.g. a consumed open-note request).
     */
    fun replaceCurrent(destination: T) {
        stack[stack.lastIndex] = destination
    }
}

/**
 * One whole MainActivity destination: the selected tab plus at most one
 * overlay on top of it. Normalising to a single overlay is deliberate —
 * the old independent flags could stack invisibly and Back then cleared
 * them in precedence order rather than visit order. Settings category /
 * manager deliberately live outside this snapshot (hoisted saveable state
 * in MainActivity), so returning to a Settings destination restores the
 * exact sub-screen that was left.
 */
data class NavDestination(
    val tabKey: String,
    val overlay: String = OVERLAY_NONE,
    val contactId: Long = -1L,
    val threadId: Long = -1L,
    val threadTitle: String = "",
    val threadAddress: String = "",
    val threadHighlight: Long = -1L,
    val contactsGroups: Boolean = false,
    val messagesGroups: Boolean = false,
    val openNoteId: String = ""
) {
    /** This destination with every overlay argument cleared. */
    fun plain(): NavDestination = copy(
        overlay = OVERLAY_NONE,
        contactId = -1L,
        threadId = -1L,
        threadTitle = "",
        threadAddress = "",
        threadHighlight = -1L
    )

    fun withOverlay(overlay: String): NavDestination =
        plain().copy(overlay = overlay)

    /**
     * Single-line encoding for rememberSaveable, so the back stack (and
     * therefore the current destination) survives activity recreation
     * such as the in-app language change. Free-text fields are escaped
     * for the separator, the escape character itself and newlines.
     */
    fun encode(): String = listOf(
        tabKey,
        overlay,
        contactId.toString(),
        threadId.toString(),
        escape(threadTitle),
        escape(threadAddress),
        threadHighlight.toString(),
        if (contactsGroups) "1" else "0",
        if (messagesGroups) "1" else "0",
        escape(openNoteId)
    ).joinToString(SEPARATOR)

    companion object {
        const val OVERLAY_NONE = "none"
        const val OVERLAY_CONTACT = "contact"
        const val OVERLAY_THREAD = "thread"
        const val OVERLAY_ADDING_CONTACT = "adding_contact"
        const val OVERLAY_CODES = "codes"
        const val OVERLAY_BLOCKED = "blocked"
        const val OVERLAY_FAMILY_TREE = "family_tree"
        const val OVERLAY_SETTINGS = "settings"

        private const val SEPARATOR = "|"

        private fun escape(value: String): String = value
            .replace("%", "%25")
            .replace(SEPARATOR, "%7C")
            .replace("\n", "%0A")
            .replace("\r", "%0D")

        private fun unescape(value: String): String = value
            .replace("%7C", SEPARATOR)
            .replace("%0A", "\n")
            .replace("%0D", "\r")
            .replace("%25", "%")

        /** Null for anything malformed; callers fall back to the root tab. */
        fun decode(encoded: String): NavDestination? {
            val parts = encoded.split(SEPARATOR)
            if (parts.size != 10 || parts[0].isBlank()) return null
            return NavDestination(
                tabKey = parts[0],
                overlay = parts[1].ifBlank { OVERLAY_NONE },
                contactId = parts[2].toLongOrNull() ?: return null,
                threadId = parts[3].toLongOrNull() ?: return null,
                threadTitle = unescape(parts[4]),
                threadAddress = unescape(parts[5]),
                threadHighlight = parts[6].toLongOrNull() ?: return null,
                contactsGroups = parts[7] == "1",
                messagesGroups = parts[8] == "1",
                openNoteId = unescape(parts[9])
            )
        }

        /** Whole stack, one destination per line, oldest first. */
        fun encodeStack(entries: List<NavDestination>): String =
            entries.joinToString("\n") { it.encode() }

        fun decodeStack(encoded: String): List<NavDestination> =
            encoded.split("\n").mapNotNull { decode(it.trim()) }
    }
}
