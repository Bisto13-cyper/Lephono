package com.lephono.bisto

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lephono.bisto.platform.Dialer
import com.lephono.bisto.platform.Role
import com.lephono.bisto.ui.LephonoTheme
import com.lephono.bisto.data.PostCall
import com.lephono.bisto.ui.PermissionCard
import com.lephono.bisto.ui.PostCallBarOverlay
import com.lephono.bisto.ui.screens.BlockedScreen
import com.lephono.bisto.ui.screens.CodesScreen
import com.lephono.bisto.ui.screens.ContactDetailScreen
import com.lephono.bisto.ui.screens.ContactEditScreen
import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.core.NavDestination
import com.lephono.bisto.core.NavStack
import com.lephono.bisto.data.ActivityLogStore
import com.lephono.bisto.ui.screens.ContactsScreen
import com.lephono.bisto.ui.screens.FamilyTreeScreen
import com.lephono.bisto.ui.screens.MessagesScreen
import com.lephono.bisto.ui.screens.NotesScreen
import com.lephono.bisto.ui.screens.PhoneScreen
import com.lephono.bisto.ui.screens.RecentScreen
import com.lephono.bisto.ui.screens.SettingsScreen
import com.lephono.bisto.ui.screens.ThreadScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.lephono.bisto.ui.lephonoActionIcon

private enum class Tab(val label: Int, val icon: ImageVector, val key: String) {
    Contacts(R.string.tab_contacts, Icons.Filled.Person, "contacts"),
    Phone(R.string.tab_phone, Icons.Filled.Call, "phone"),
    Messages(R.string.tab_messages, Icons.Filled.Email, "messages"),
    Recent(R.string.tab_recent, Icons.Filled.List, "recent"),
    Notes(R.string.tab_notes, Icons.Filled.Edit, "notes")
}

class MainActivity : ComponentActivity() {

    companion object {
        /** Widget / bubble navigation extras (see platform/widgets, SmsBubbles). */
        const val EXTRA_OPEN_TAB = "lephono_open_tab"
        const val EXTRA_OPEN_THREAD_ID = "lephono_open_thread_id"
        const val EXTRA_OPEN_THREAD_TITLE = "lephono_open_thread_title"
        const val EXTRA_OPEN_THREAD_ADDRESS = "lephono_open_thread_address"
        /** Specific message to scroll to/highlight (1.9.26 item 1.1). */
        const val EXTRA_OPEN_MESSAGE_ID = "lephono_open_message_id"
        /** Identifies one notification post; dedupes taps/recreation. */
        const val EXTRA_NAV_TOKEN = "lephono_nav_token"
        private const val STATE_HANDLED_NAV_TOKEN = "lephono_handled_nav_token"
    }

    /**
     * One-shot navigation request from a widget tap, notification or
     * chat bubble. [target] is the parsed core/NotificationNav target:
     * a conversation is identified by thread id OR address, with the
     * specific message and post token carried through.
     */
    data class NavRequest(
        val target: com.lephono.bisto.core.NotificationNav.Target
    )

    private val model: AppModel by viewModels()

    /**
     * The in-app language (Settings.language) is applied by wrapping the base
     * context before any resources load. "system" — and anything unrecognised —
     * leaves the phone's locale alone. Changing it in Settings recreates the
     * activity, which re-runs this with the new value.
     */
    override fun attachBaseContext(newBase: android.content.Context) {
        val language = com.lephono.bisto.core.Settings.sanitizedLanguage(
            newBase.getSharedPreferences("lephono", android.content.Context.MODE_PRIVATE)
                .getString("language", com.lephono.bisto.core.Settings.LANG_SYSTEM)
        )
        if (language == com.lephono.bisto.core.Settings.LANG_SYSTEM) {
            super.attachBaseContext(newBase)
            return
        }
        val locale = java.util.Locale.forLanguageTag(language)
        java.util.Locale.setDefault(locale)
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    private val dialPrefill = androidx.compose.runtime.mutableStateOf<String?>(null)
    private val navRequest = androidx.compose.runtime.mutableStateOf<NavRequest?>(null)

    /**
     * Token of the last notification post already navigated to.
     * Saved across recreation so the retained launch intent cannot
     * replay the same tap (1.9.26 item 1.1); a new message carries a
     * new token and still navigates.
     */
    private var handledNavToken: String = ""

    /** True when this instance is the expanded chat-bubble window. */
    private fun launchedFromBubble(): Boolean =
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R &&
            try {
                isLaunchedFromBubble
            } catch (t: Throwable) {
                false
            }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.lephono.bisto.platform.Diagnostics.installCrashHandler(this)
        handledNavToken =
            savedInstanceState?.getString(STATE_HANDLED_NAV_TOKEN).orEmpty()
        dialPrefill.value = telFromIntent(intent)
        navRequest.value = navFromIntent(intent)
        setContent {
            AppRoot(
                model = model,
                dialPrefill = dialPrefill.value,
                navRequest = navRequest.value,
                handledNavToken = handledNavToken,
                inBubbleWindow = launchedFromBubble(),
                onNavConsumed = { token ->
                    if (token.isNotEmpty()) handledNavToken = token
                    navRequest.value = null
                    // Strip the one-shot extras so nothing downstream
                    // (recreation, intent re-read) can replay them.
                    try {
                        intent?.removeExtra(EXTRA_OPEN_TAB)
                        intent?.removeExtra(EXTRA_OPEN_THREAD_ID)
                        intent?.removeExtra(EXTRA_OPEN_THREAD_TITLE)
                        intent?.removeExtra(EXTRA_OPEN_THREAD_ADDRESS)
                        intent?.removeExtra(EXTRA_OPEN_MESSAGE_ID)
                        intent?.removeExtra(EXTRA_NAV_TOKEN)
                    } catch (t: Throwable) {
                    }
                }
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_HANDLED_NAV_TOKEN, handledNavToken)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dialPrefill.value = telFromIntent(intent)
        // Repeated tap on the same post while it is still pending (or
        // already handled) must not queue a second navigation.
        val next = navFromIntent(intent)
        if (next != null && next.target.token.isNotEmpty() &&
            (next.target.token == handledNavToken ||
                next.target.token == navRequest.value?.target?.token)
        ) {
            return
        }
        navRequest.value = next
    }

    private fun navFromIntent(intent: android.content.Intent?): NavRequest? {
        if (intent == null) return null
        val target = com.lephono.bisto.core.NotificationNav.parse(
            tabKey = intent.getStringExtra(EXTRA_OPEN_TAB),
            threadId = intent.getLongExtra(EXTRA_OPEN_THREAD_ID, -1L),
            threadTitle = intent.getStringExtra(EXTRA_OPEN_THREAD_TITLE),
            threadAddress = intent.getStringExtra(EXTRA_OPEN_THREAD_ADDRESS),
            messageId = intent.getLongExtra(EXTRA_OPEN_MESSAGE_ID, -1L),
            token = intent.getStringExtra(EXTRA_NAV_TOKEN)
        ) ?: return null
        // Recreation replaying the retained launch intent.
        if (target.token.isNotEmpty() && target.token == handledNavToken) {
            return null
        }
        return NavRequest(target)
    }

    private fun telFromIntent(intent: android.content.Intent?): String? {
        val data = intent?.data ?: return null
        if (data.scheme != "tel" && data.scheme != "voicemail") return null
        val raw = android.net.Uri.decode(data.schemeSpecificPart ?: return null)
        return raw.takeIf { it.isNotBlank() }
    }

    override fun onResume() {
        super.onResume()
        model.refreshRole()
        // 1.9.28: automatic day/night theme switch when due (device
        // clock, checked on resume; manual changes stay until the
        // next switch time), upcoming-events widget refresh, and
        // scheduled-SMS / activity-report reconcile so overdue items
        // fire even if the boot receiver has not run yet.
        try {
            com.lephono.bisto.data.AutoThemeStore
                .applyIfDue(this, model.settings.value)
                ?.let { applied -> model.updateSettings { applied } }
        } catch (t: Throwable) {
        }
        try {
            com.lephono.bisto.platform.widgets.EventsWidget.refresh(this)
        } catch (t: Throwable) {
        }
        Thread {
            try {
                com.lephono.bisto.data.ScheduledSmsStore.reconcile(this)
            } catch (t: Throwable) {
            }
            try {
                com.lephono.bisto.data.ActivityReportStore.reconcile(this)
            } catch (t: Throwable) {
            }
        }.start()
    }

    override fun onStop() {
        super.onStop()
        // App lock re-locks when the app leaves the foreground; unlock
        // state is in-memory only. Without this, one unlock lasted
        // until process death and the lock was decorative.
        com.lephono.bisto.data.AppLock.lockAll()
    }
}

@Composable
private fun AppRoot(
    model: AppModel,
    dialPrefill: String? = null,
    navRequest: MainActivity.NavRequest? = null,
    handledNavToken: String = "",
    inBubbleWindow: Boolean = false,
    onNavConsumed: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val settings = model.settings.collectAsState().value

    // 1.9.30: automation slot boundaries while the app stays open
    // (resume is checked in onResume). Wakes at the next boundary,
    // capped at a minute so clock changes are picked up too; the
    // apply itself is a no-op unless the effective theme changed.
    LaunchedEffect(Unit) {
        while (true) {
            // Wake just after the next minute starts, so a slot
            // boundary applies on time; also catches clock changes.
            val now = java.time.LocalDateTime.now()
            delay(
                (60 - now.second) * 1000L -
                    now.nano / 1_000_000L + 500L
            )
            try {
                com.lephono.bisto.data.AutoThemeStore
                    .applyIfDue(context, model.settings.value)
                    ?.let { applied ->
                        model.updateSettings { applied }
                    }
            } catch (t: Throwable) {
            }
        }
    }

    // Saveable so a language change (which recreates the activity) lands back
    // on the settings screen instead of dropping to the Phone tab.
    var showSettings by rememberSaveable { mutableStateOf(false) }
    // 1.9.23 item 2: one explicit back stack of whole destinations (see
    // core/NavStack.kt for the root cause it replaces). Encoded saveable
    // so recreation restores both the current destination and where Back
    // goes from it. The vars below are rendering state for the current
    // destination only; every navigation goes through navigate()/goBack()
    // which keep stack and vars in step. Nothing else may set them.
    var navHistoryEncoded by rememberSaveable { mutableStateOf("") }
    val navStack = remember {
        val restored = NavDestination.decodeStack(navHistoryEncoded)
        val stack = NavStack(
            restored.firstOrNull() ?: NavDestination(Tab.Phone.key)
        )
        restored.drop(1).forEach { stack.navigate(it) }
        if (restored.isEmpty() && showSettings) {
            // First run after the update, recreated inside Settings by a
            // language change: Settings sits above the Phone root, as the
            // old flag-based Back behaved, instead of Back exiting.
            stack.navigate(
                NavDestination(Tab.Phone.key)
                    .withOverlay(NavDestination.OVERLAY_SETTINGS)
            )
        }
        stack
    }
    var navTick by remember { mutableStateOf(0) }
    val initialDest = remember { navStack.current }
    fun tabForKey(key: String): Tab =
        Tab.values().firstOrNull { it.key == key } ?: Tab.Phone
    var tab by remember { mutableStateOf(tabForKey(initialDest.tabKey)) }
    var openContact by remember {
        mutableStateOf(
            initialDest.contactId.takeIf {
                initialDest.overlay == NavDestination.OVERLAY_CONTACT && it >= 0
            }
        )
    }
    var openThread by remember {
        mutableStateOf(
            if (initialDest.overlay == NavDestination.OVERLAY_THREAD) {
                Triple(
                    initialDest.threadId,
                    initialDest.threadTitle,
                    initialDest.threadAddress
                )
            } else {
                null
            }
        )
    }
    // Message to jump to/highlight in the open thread (search hit tap).
    var openThreadHighlight by remember {
        mutableStateOf(initialDest.threadHighlight)
    }
    var addingContact by remember {
        mutableStateOf(
            initialDest.overlay == NavDestination.OVERLAY_ADDING_CONTACT
        )
    }
    var showCodes by remember {
        mutableStateOf(initialDest.overlay == NavDestination.OVERLAY_CODES)
    }
    var showBlocked by remember {
        mutableStateOf(initialDest.overlay == NavDestination.OVERLAY_BLOCKED)
    }
    var showFamilyTree by remember {
        mutableStateOf(
            initialDest.overlay == NavDestination.OVERLAY_FAMILY_TREE
        )
    }
    var openNoteId by remember {
        mutableStateOf(initialDest.openNoteId.ifBlank { null })
    }
    var phonePrefill by remember { mutableStateOf(dialPrefill) }
    var phonePrefillTick by remember { mutableStateOf(0) }
    var settingsSection by rememberSaveable { mutableStateOf<String?>(null) }
    // 1.9.17: Settings navigation stack + scroll live here, not in the
    // Settings composable, so entering a sub-screen and coming Back
    // returns to Settings exactly as left and never exits the app.
    var settingsCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var settingsManager by rememberSaveable { mutableStateOf<String?>(null) }
    val settingsMainScroll = rememberSaveable(
        saver = androidx.compose.foundation.ScrollState.Saver
    ) { androidx.compose.foundation.ScrollState(0) }
    // 1.9.18: one scroll position per Settings category/item screen.
    val settingsCategoryScrolls = remember {
        mutableMapOf<String, androidx.compose.foundation.ScrollState>()
    }
    val settingsManagerScrolls = remember {
        mutableMapOf<String, androidx.compose.foundation.ScrollState>()
    }
    var contactsGroups by rememberSaveable {
        mutableStateOf(initialDest.contactsGroups)
    }
    var messagesGroups by rememberSaveable {
        mutableStateOf(initialDest.messagesGroups)
    }
    var permsTick by remember { mutableStateOf(0) }

    // Five-section pager (Batch 1): swipe and bottom bar share [tab] as the
    // single selected-section state. The pager is only composed on the main
    // surface; overlays (settings, detail, thread...) replace it, so a tab
    // change made from an overlay is applied to the pager when it returns.
    val pagerState = rememberPagerState(
        initialPage = tabForKey(initialDest.tabKey).ordinal
    ) {
        Tab.values().size
    }
    val scope = rememberCoroutineScope()
    val overlayOpen = openContact != null || openThread != null || showCodes ||
        showSettings || addingContact || showBlocked || showFamilyTree

    // ---- Navigation (1.9.23 item 2) ------------------------------------
    // Every destination change funnels through navigate()/goBack() so the
    // back stack always matches what is on screen. Header back buttons
    // call goBack() too; clearing a flag directly would leave the stack
    // pointing at a screen that is no longer showing, and the next Back
    // would resurrect it or appear dead.
    var expectedPage by remember { mutableStateOf<Int?>(null) }
    var pagerSyncing by remember { mutableStateOf(false) }

    fun applyDestination(dest: NavDestination) {
        tab = tabForKey(dest.tabKey)
        openContact = dest.contactId.takeIf {
            dest.overlay == NavDestination.OVERLAY_CONTACT && it >= 0
        }
        openThread = if (dest.overlay == NavDestination.OVERLAY_THREAD) {
            Triple(dest.threadId, dest.threadTitle, dest.threadAddress)
        } else {
            null
        }
        openThreadHighlight = dest.threadHighlight
        addingContact =
            dest.overlay == NavDestination.OVERLAY_ADDING_CONTACT
        showCodes = dest.overlay == NavDestination.OVERLAY_CODES
        showBlocked = dest.overlay == NavDestination.OVERLAY_BLOCKED
        showFamilyTree = dest.overlay == NavDestination.OVERLAY_FAMILY_TREE
        showSettings = dest.overlay == NavDestination.OVERLAY_SETTINGS
        contactsGroups = dest.contactsGroups
        messagesGroups = dest.messagesGroups
        openNoteId = dest.openNoteId.ifBlank { null }
    }

    fun syncNavHistory() {
        navHistoryEncoded = NavDestination.encodeStack(navStack.entries)
        navTick++
    }

    /**
     * Bring the pager to [target] after a programmatic tab change. The
     * expected page is remembered so the settled-page effect below can
     * tell this scroll apart from a user swipe: the old code keyed on
     * currentPage, so an animated jump wrote every intermediate page
     * into [tab] (header flicker, refreshes, and a wrong selected tab
     * if the user grabbed the pager mid-animation).
     */
    fun syncPager(target: Tab, animate: Boolean) {
        if (pagerState.currentPage == target.ordinal &&
            pagerState.settledPage == target.ordinal
        ) {
            expectedPage = null
            return
        }
        expectedPage = target.ordinal
        scope.launch {
            pagerSyncing = true
            try {
                if (animate) {
                    pagerState.animateScrollToPage(target.ordinal)
                } else {
                    pagerState.scrollToPage(target.ordinal)
                }
            } finally {
                pagerSyncing = false
                if (pagerState.settledPage == target.ordinal) {
                    expectedPage = null
                }
            }
        }
    }

    fun navigate(dest: NavDestination, animateTab: Boolean = false) {
        val wasOverlay = navStack.current.overlay != NavDestination.OVERLAY_NONE
        if (!navStack.navigate(dest)) return
        applyDestination(dest)
        syncNavHistory()
        // From an overlay the pager is not composed yet; the overlay
        // effect below lands it on the tab when it returns.
        if (!wasOverlay && dest.overlay == NavDestination.OVERLAY_NONE) {
            syncPager(tabForKey(dest.tabKey), animateTab)
        }
    }

    /** Plain tab destination keeping tab-level state (groups views). */
    fun tabDestination(target: Tab): NavDestination =
        navStack.current.plain().copy(tabKey = target.key, openNoteId = "")

    fun goToTab(target: Tab, animate: Boolean) {
        navigate(tabDestination(target), animateTab = animate)
    }

    /** Overlay destination over the current tab. */
    fun overlayDestination(overlay: String): NavDestination =
        navStack.current.withOverlay(overlay)

    fun openContactDestination(id: Long) {
        navigate(
            overlayDestination(NavDestination.OVERLAY_CONTACT)
                .copy(contactId = id)
        )
    }

    fun openThreadDestination(
        id: Long,
        title: String,
        address: String,
        highlight: Long = -1L
    ) {
        navigate(
            overlayDestination(NavDestination.OVERLAY_THREAD).copy(
                threadId = id,
                threadTitle = title,
                threadAddress = address,
                threadHighlight = highlight
            )
        )
    }

    /**
     * Back to the actual previous destination. False at the root, where
     * the system Back may exit. When an overlay is somehow current at
     * the root (restored state), closing it to its tab is the only
     * sensible step and never a jump to a default tab.
     */
    fun goBack(): Boolean {
        val wasOverlay =
            navStack.current.overlay != NavDestination.OVERLAY_NONE
        val previous = navStack.back()
        if (previous == null) {
            val current = navStack.current
            if (current.overlay != NavDestination.OVERLAY_NONE) {
                navigate(current.plain())
                return true
            }
            return false
        }
        applyDestination(previous)
        syncNavHistory()
        if (!wasOverlay &&
            previous.overlay == NavDestination.OVERLAY_NONE
        ) {
            syncPager(tabForKey(previous.tabKey), animate = false)
        }
        return true
    }

    // A restored stack is the truth for whether Settings is showing.
    LaunchedEffect(Unit) {
        val settingsShowing =
            navStack.current.overlay == NavDestination.OVERLAY_SETTINGS
        if (showSettings != settingsShowing) showSettings = settingsShowing
    }

    // User swipe settles on a page -> that is a navigation to that tab,
    // recorded like any other, so Back returns to the tab swiped from.
    // Programmatic scrolls are recognised by expectedPage and ignored;
    // if the user interrupts one and settles elsewhere, that settled
    // page wins once the programmatic scroll is no longer running.
    LaunchedEffect(pagerState.settledPage) {
        val settled = pagerState.settledPage
        if (overlayOpen) return@LaunchedEffect
        if (expectedPage != null) {
            if (settled == expectedPage) {
                expectedPage = null
            } else if (!pagerSyncing) {
                expectedPage = null
                val pageTab = Tab.values()[settled]
                if (pageTab != tab) navigate(tabDestination(pageTab))
            }
            return@LaunchedEffect
        }
        val pageTab = Tab.values()[settled]
        if (pageTab != tab) navigate(tabDestination(pageTab))
    }
    // Returning from an overlay lands the pager on the selected section
    // without animation. expectedPage is set first so the settled-page
    // effect cannot mistake the pager's old page for a user swipe back
    // to it (that was a Back loop: overlay -> tab -> old tab).
    LaunchedEffect(overlayOpen) {
        if (!overlayOpen && pagerState.currentPage != tab.ordinal) {
            expectedPage = tab.ordinal
            pagerSyncing = true
            try {
                pagerState.scrollToPage(tab.ordinal)
            } finally {
                pagerSyncing = false
                if (pagerState.settledPage == tab.ordinal) {
                    expectedPage = null
                }
            }
        }
    }

    // A tel: intent (cold start or onNewIntent) lands on the Phone tab
    // with the number filled in. Cold start is already there, so this
    // only navigates when the user was somewhere else — and Back then
    // returns to that place instead of the intent stranding them.
    LaunchedEffect(dialPrefill) {
        if (dialPrefill != null) {
            phonePrefill = dialPrefill
            phonePrefillTick++
            if (navStack.current != tabDestination(Tab.Phone)) {
                goToTab(Tab.Phone, animate = false)
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permsTick++ }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { model.refreshRole() }

    var pendingCall by remember { mutableStateOf<Pair<String, Int?>?>(null) }
    val callPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingCall
        pendingCall = null
        // Refused or not, the call still has to happen: place() falls back to ACTION_DIAL.
        if (pending != null) Dialer.place(context, pending.first, subId = pending.second)
    }

    fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    val missedNew = model.calls.collectAsState().value.count { it.type == 3 && it.isNew }
    // 1.9 post-call bar state (filled by the in-call service / PostCall).
    val postCallInfo = PostCall.state.collectAsState().value
    var hadPostCall by remember { mutableStateOf(false) }
    LaunchedEffect(postCallInfo) {
        if (postCallInfo != null) {
            hadPostCall = true
        } else if (hadPostCall) {
            // Bar dismissed: the call it described is in the log by now.
            hadPostCall = false
            model.refreshCalls()
        }
    }
    val roleHeld = model.roleHeld.collectAsState().value
    val roleAvailable = model.roleAvailable.collectAsState().value

    val contactsGranted = remember(permsTick) { granted(Manifest.permission.READ_CONTACTS) }
    val callsGranted = remember(permsTick) { granted(Manifest.permission.READ_CALL_LOG) }
    val smsGranted = remember(permsTick) { granted(Manifest.permission.READ_SMS) }

    LaunchedEffect(Unit) { model.refreshEverything() }
    // Widget taps, notifications and chat bubbles land here (1.9.26
    // item 1.1): open the exact conversation — resolved by address
    // when the thread id was unknown, never Messages home — with the
    // specific message highlighted, then consume the request with its
    // token so recomposition/recreation/repeated taps cannot replay
    // it. Already viewing that conversation/message is a no-op.
    LaunchedEffect(navRequest) {
        val request = navRequest ?: return@LaunchedEffect
        val target = request.target
        val decision = com.lephono.bisto.core.NotificationNav.decide(
            target = target,
            handledToken = handledNavToken,
            currentThreadId = openThread?.first ?: -1L,
            currentThreadAddress = openThread?.third.orEmpty(),
            currentHighlight = openThreadHighlight
        )
        if (decision ==
            com.lephono.bisto.core.NotificationNav.Decision.NAVIGATE
        ) {
            if (target.isThread) {
                val resolvedThreadId = if (target.threadId > 0) {
                    target.threadId
                } else {
                    model.threadIdForAddress(target.threadAddress)
                }
                val destination = tabDestination(Tab.Messages)
                    .withOverlay(NavDestination.OVERLAY_THREAD)
                    .copy(
                        threadId = resolvedThreadId,
                        threadTitle = target.threadTitle,
                        threadAddress = target.threadAddress,
                        threadHighlight = target.messageId
                    )
                if (openThread != null &&
                    navStack.current.overlay ==
                    NavDestination.OVERLAY_THREAD &&
                    (openThread!!.first == resolvedThreadId ||
                        openThread!!.third == target.threadAddress)
                ) {
                    // Already in this conversation (new message):
                    // update the highlight in place instead of
                    // stacking a second copy of the same thread.
                    navStack.replaceCurrent(destination)
                    applyDestination(destination)
                    syncNavHistory()
                } else {
                    navigate(destination)
                }
                model.refreshSms()
            } else {
                Tab.values().firstOrNull { it.key == target.tabKey }
                    ?.let { goToTab(it, animate = true) }
            }
        }
        onNavConsumed(target.token)
    }
    LaunchedEffect(openContact) {
        val id = openContact ?: return@LaunchedEffect
        val contact = model.contacts.value.firstOrNull { it.id == id }
            ?: return@LaunchedEffect
        ActivityLogStore.record(
            context, ActivityLog.CONTACT, contact.name,
            subtitle = contact.primary?.number ?: "",
            route = ActivityLog.ROUTE_CONTACT, arg = contact.lookupKey,
            number = contact.primary?.number ?: "", contactId = contact.id
        )
    }
    LaunchedEffect(showCodes, showSettings) {
        if (showCodes) {
            ActivityLogStore.record(
                context, ActivityLog.CODES,
                context.getString(R.string.important_codes),
                route = ActivityLog.ROUTE_CODES
            )
        }
        if (showSettings) {
            ActivityLogStore.record(
                context, ActivityLog.SETTINGS,
                context.getString(R.string.tab_settings),
                route = ActivityLog.ROUTE_SETTINGS
            )
        }
    }
    LaunchedEffect(tab) {
        when (tab) {
            Tab.Contacts -> model.refreshContacts()
            Tab.Recent -> model.refreshCalls()
            Tab.Messages -> model.refreshSms()
            Tab.Phone -> model.refreshLines()
            Tab.Notes -> Unit
        }
    }

    // Batch 5 SIM ask step: set when priority resolution reaches "ask".
    var simChoiceFor by remember { mutableStateOf<String?>(null) }

    fun placeResolved(number: String, subId: Int?) {
        // App-wide activity: revisiting opens call details, never redials.
        ActivityLogStore.record(
            context, ActivityLog.CALL,
            model.nameFor(number) ?: number,
            route = ActivityLog.ROUTE_CALL_DETAILS, number = number
        )
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            Dialer.place(context, number, subId = subId)
        } else {
            pendingCall = number to subId
            callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
        }
    }

    /**
     * Outgoing-call SIM priority (spec §7.3): explicit choice for this call
     * ([explicitSubId], null = Auto) > contact default ([contactSubId],
     * -1 = Auto; looked up by number when not supplied) > app default
     * (Settings.defaultSimSubId, -1 = Auto) > ask the user. Never a silent
     * arbitrary SIM; with one/no SIM there is nothing to ask.
     */
    fun call(number: String, explicitSubId: Int? = null, contactSubId: Int = -1) {
        if (model.isBlocked(number)) {
            android.widget.Toast.makeText(
                context, R.string.blocked_number, android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
        val contactDefault = if (contactSubId >= 0) {
            contactSubId
        } else {
            val digits = com.lephono.bisto.core.Phones.digits(number)
            val match = if (digits.length >= 7) {
                model.contacts.value.firstOrNull { contact ->
                    contact.numbers.any { phone ->
                        val other = com.lephono.bisto.core.Phones.digits(phone.number)
                        other.length >= 7 &&
                            (other.endsWith(digits.takeLast(9)) ||
                                digits.endsWith(other.takeLast(9)))
                    }
                }
            } else {
                null
            }
            match?.let { model.styleFor(it.lookupKey).lineSubId } ?: -1
        }
        val decision = com.lephono.bisto.core.SimSelection.resolve(
            explicitSubId = explicitSubId,
            contactSubId = contactDefault,
            appSubId = settings.defaultSimSubId,
            available = com.lephono.bisto.platform.Lines.list(context).map { it.subId }
        )
        if (decision.ask) {
            simChoiceFor = number
        } else {
            placeResolved(number, decision.subId)
        }
    }

    // System Back pops the destination stack. Screens with their own
    // internal stack register their BackHandler later (Settings
    // manager/category, contact edit/dirty, call details, dialogs), so
    // theirs runs first and this one only sees Back at their root —
    // where it returns to the actual previous destination. At the root
    // destination the handler is disabled and Back exits, as it should.
    BackHandler(enabled = navTick >= 0 && navStack.canGoBack) {
        goBack()
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.lephono.bisto.ui.LocalDigits provides settings.arabicDigits
    ) {
    LephonoTheme(
        settings = settings,
        // Settings edits the global theme; a per-section override here
        // would hide the very colours being picked. The exception is a
        // section's own Theme Manager (theme:<section>), which previews
        // exactly that section's theme and no other (Batch C item 5).
        tabKey = if (showSettings) {
            settingsManager?.takeIf { it.startsWith("theme:") }
                ?.removePrefix("theme:")
        } else when {
            tab == Tab.Contacts && contactsGroups -> "groups"
            tab == Tab.Messages && messagesGroups -> "messages_groups"
            else -> tab.key
        }
    ) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
                // Post-call bar sits directly above the tab bar while a
                // just-ended call is present; recall reuses the normal
                // place-call path (blocked check + permission + SIM).
                if (postCallInfo != null) {
                    PostCallBarOverlay(
                        model = model,
                        onCall = { number, subId -> call(number, subId) }
                    )
                }
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Tab.values().forEach { t ->
                    val tabSelected = tab == t && openContact == null && openThread == null &&
                        !showCodes && !showSettings && !showBlocked && !showFamilyTree
                    // Batch 9: selected/unselected style + tint from the
                    // icon state mode (contrast/classic/uniform) and the
                    // owner's fill colour (0 = inherit the accent).
                    val iconState = com.lephono.bisto.core.IconSystem.resolveState(
                        settings.iconStyle, settings.iconStateMode, tabSelected
                    )
                    val iconTint = when (iconState.tint) {
                        com.lephono.bisto.core.IconSystem.TintRole.FILL ->
                            if (settings.iconFillColor != 0) {
                                androidx.compose.ui.graphics.Color(settings.iconFillColor)
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        com.lephono.bisto.core.IconSystem.TintRole.MUTED ->
                            MaterialTheme.colorScheme.onSurfaceVariant
                        com.lephono.bisto.core.IconSystem.TintRole.DEFAULT ->
                            androidx.compose.ui.graphics.Color.Unspecified
                    }
                    NavigationBarItem(
                        selected = tabSelected,
                        onClick = {
                            // One destination change, overlay included:
                            // Back from the tapped tab returns to where
                            // the user actually was, overlay and all.
                            goToTab(t, animate = !overlayOpen)
                        },
                        icon = {
                            // CallLog.Calls.MISSED_TYPE is 3 and isNew marks what the owner
                            // has not opened yet, so the badge counts exactly that.
                            if (t == Tab.Recent && missedNew > 0) {
                                androidx.compose.material3.BadgedBox(
                                    badge = {
                                        androidx.compose.material3.Badge {
                                            Text(missedNew.toString())
                                        }
                                    }
                                ) { Icon(com.lephono.bisto.ui.lephonoTabIcon(t.key, iconState.style, settings.tabIcons[t.key]), contentDescription = null, tint = iconTint) }
                            } else {
                                Icon(com.lephono.bisto.ui.lephonoTabIcon(t.key, iconState.style, settings.tabIcons[t.key]), contentDescription = null, tint = iconTint)
                            }
                        },
                        label = { Text(stringResource(t.label)) }
                    )
                }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val contact = openContact?.let { id -> model.contacts.collectAsState().value.firstOrNull { it.id == id } }
            when {
                addingContact -> ContactEditScreen(model = model, onDone = { goBack() })

                contact != null -> ContactDetailScreen(
                    model = model,
                    contact = contact,
                    onBack = { goBack() },
                    onCall = { call(it, contactSubId = model.styleFor(contact.lookupKey).lineSubId) },
                    // Item 3 Timeline destinations, from inside the
                    // contact profile only.
                    onOpenThread = { id, title, address, highlight ->
                        openThreadDestination(id, title, address, highlight)
                    },
                    onOpenNote = { noteId ->
                        navigate(
                            tabDestination(Tab.Notes)
                                .copy(openNoteId = noteId),
                            animateTab = true
                        )
                    }
                )

                openThread != null -> ThreadScreen(
                    model = model,
                    threadId = openThread!!.first,
                    title = openThread!!.second,
                    address = openThread!!.third,
                    onBack = { goBack() },
                    highlightMessageId = openThreadHighlight,
                    inBubbleWindow = inBubbleWindow
                )

                showFamilyTree -> FamilyTreeScreen(
                    model = model,
                    onBack = { goBack() },
                    // Pushed over the tree, so Back from the contact
                    // returns to the tree (the old flags dropped it).
                    onOpenContact = { id -> openContactDestination(id) },
                    onCall = { number -> call(number) },
                    onMessage = { name, number ->
                        val tail = com.lephono.bisto.core.Phones.tail(
                            com.lephono.bisto.core.Phones.normalize(number)
                        )
                        val existing = model.threads.value.firstOrNull {
                            com.lephono.bisto.core.Phones.tail(
                                com.lephono.bisto.core.Phones.normalize(it.address)
                            ) == tail && tail.length >= 7
                        }
                        openThreadDestination(
                            existing?.threadId ?: -1L, name, number
                        )
                    }
                )

                showBlocked -> BlockedScreen(model = model, onBack = { goBack() })

                showCodes -> if (com.lephono.bisto.data.AppLock.shouldLock(
                        settings, com.lephono.bisto.data.AppLockGate.VAULT
                    )
                ) {
                    var vaultTick by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf(0)
                    }
                    if (vaultTick >= 0) com.lephono.bisto.data.AppLockGateScreen(
                        gate = com.lephono.bisto.data.AppLockGate.VAULT,
                        title = stringResource(R.string.tab_settings),
                        onUnlocked = { vaultTick++ }
                    )
                } else CodesScreen(model = model, onBack = { goBack() })

                showSettings -> Box(
                    Modifier.fillMaxSize().settingsEdgeSwipe(
                        onSwipe = { delta ->
                            // Inside a sub-screen/category, edge swipe
                            // walks the Settings stack back instead of
                            // leaving Settings entirely.
                            when {
                                settingsManager != null -> settingsManager = null
                                settingsCategory != null -> settingsCategory = null
                                else -> {
                                    val next = Tab.values()
                                        .getOrNull(tab.ordinal + delta)
                                    if (next != null) {
                                        goToTab(next, animate = false)
                                    }
                                }
                            }
                        }
                    )
                ) { SettingsScreen(
                    model = model,
                    section = settingsSection,
                    onRequestRole = {
                        val intent = Role.requestIntent(context)
                        if (intent != null) roleLauncher.launch(intent)
                    },
                    onRequestSmsRole = {
                        // Re-read live state at tap time (1.9.26 item
                        // 1.4): never prompt again once ROLE_SMS is
                        // genuinely held, even if the row was composed
                        // from a stale value. Returning from the role
                        // screen refreshes via roleLauncher + onResume.
                        if (Role.smsRoleDecision(context).showRequest) {
                            val intent = Role.smsRoleIntent(context)
                            if (intent != null) roleLauncher.launch(intent)
                        } else {
                            model.refreshRole()
                        }
                    },
                    onRequestScreeningRole = {
                        val intent = Role.callScreeningRequestIntent(context)
                        if (intent != null) roleLauncher.launch(intent)
                        else Role.openDefaultApps(context)
                    },
                    onOpenBlocked = {
                        navigate(
                            overlayDestination(
                                NavDestination.OVERLAY_BLOCKED
                            )
                        )
                    },
                    category = settingsCategory,
                    manager = settingsManager,
                    onCategoryChange = { settingsCategory = it },
                    onManagerChange = { settingsManager = it },
                    mainScroll = settingsMainScroll,
                    categoryScrolls = settingsCategoryScrolls,
                    managerScrolls = settingsManagerScrolls,
                    onBack = {
                        // Header back mirrors system Back: walk the
                        // Settings stack first, then the destination
                        // stack to wherever Settings was opened from.
                        val (stack, result) =
                            com.lephono.bisto.core.SettingsNav.back(
                                com.lephono.bisto.core.SettingsNav.Stack(
                                    settingsCategory, settingsManager
                                )
                            )
                        settingsCategory = stack.category
                        settingsManager = stack.manager
                        if (result ==
                            com.lephono.bisto.core.SettingsNav
                                .BackResult.CLOSE_SETTINGS
                        ) {
                            goBack()
                        }
                    }
                ) }

                else -> Column(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 6.dp, top = 10.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(tab.label),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            navigate(
                                overlayDestination(
                                    NavDestination.OVERLAY_FAMILY_TREE
                                )
                            )
                        }) {
                            Icon(
                                lephonoActionIcon("person_hair"),
                                contentDescription = stringResource(
                                    R.string.family_tree_title
                                )
                            )
                        }
                        IconButton(onClick = {
                            settingsSection = when {
                                tab == Tab.Contacts && contactsGroups -> "groups"
                                tab == Tab.Messages && messagesGroups -> "messages_groups"
                                else -> tab.key
                            }
                            settingsCategory =
                                com.lephono.bisto.core.SettingsNav
                                    .initialCategory(settingsSection)
                            settingsManager = null
                            navigate(
                                overlayDestination(
                                    NavDestination.OVERLAY_SETTINGS
                                )
                            )
                        }) {
                            Icon(
                                lephonoActionIcon("settings"),
                                contentDescription = stringResource(R.string.tab_settings)
                            )
                        }
                    }

                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        // No pre-composed neighbours: an adjacent page's
                        // BackHandler (call details, Recent selection)
                        // would otherwise steal Back from the visible
                        // tab and act on a screen nobody can see.
                        beyondViewportPageCount = 0
                    ) { page ->
                        val pageTab = Tab.values()[page]
                        val lockGate = when (pageTab) {
                            Tab.Contacts -> com.lephono.bisto.data.AppLockGate.CONTACTS
                            Tab.Messages -> com.lephono.bisto.data.AppLockGate.MESSAGES
                            else -> null
                        }
                        var lockTick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }
                        if (lockGate != null && pageTab == tab && lockTick >= 0 &&
                            com.lephono.bisto.data.AppLock.shouldLock(settings, lockGate)
                        ) {
                            com.lephono.bisto.data.AppLockGateScreen(
                                gate = lockGate,
                                title = stringResource(pageTab.label),
                                onUnlocked = { lockTick++ }
                            )
                        } else if (lockGate != null && pageTab != tab &&
                            com.lephono.bisto.data.AppLock.shouldLock(settings, lockGate)
                        ) {
                            Box(Modifier.fillMaxSize())
                        } else when (pageTab) {
                            Tab.Phone -> androidx.compose.runtime.key(
                                phonePrefillTick
                            ) {
                                PhoneScreen(
                                model = model,
                                useArabicDigits = settings.arabicDigits,
                                onOpenCodes = {
                                    navigate(
                                        overlayDestination(
                                            NavDestination.OVERLAY_CODES
                                        )
                                    )
                                },
                                onCallNumber = { call(it) },
                                initialNumber = phonePrefill ?: "",
                                onCallNumberOnLine = { n, sub -> call(n, sub) },
                                roleHeld = roleHeld,
                                roleAvailable = roleAvailable,
                                onRequestRole = {
                                    val intent = Role.requestIntent(context)
                                    if (intent != null) roleLauncher.launch(intent)
                                    else Role.openDefaultApps(context)
                                },
                                onOpenRoleSettings = { Role.openDefaultApps(context) },
                                favourites = model.contacts.collectAsState().value.filter { it.starred }.take(10),
                                speedDial = settings.speedDial,
                                voicemail = model.voicemailNumber
                                )
                            }

                            Tab.Contacts -> if (contactsGranted) {
                                ContactsScreen(
                                    model = model,
                                    showGroups = settings.showGroups,
                                    favouritesFirst = settings.favouritesFirst,
                                    groupsTab = contactsGroups,
                                    onGroupsTab = { groups ->
                                        if (groups != contactsGroups) {
                                            navigate(
                                                navStack.current.copy(
                                                    contactsGroups = groups
                                                )
                                            )
                                        }
                                    },
                                    onOpenContact = {
                                        openContactDestination(it)
                                    },
                                    onAddContact = {
                                        navigate(
                                            overlayDestination(
                                                NavDestination
                                                    .OVERLAY_ADDING_CONTACT
                                            )
                                        )
                                    },
                                    onCallNumber = { call(it) }
                                )
                            } else {
                                PermissionCard(
                                    title = stringResource(R.string.tab_contacts),
                                    body = stringResource(R.string.permission_contacts_body),
                                    button = stringResource(R.string.grant),
                                    onClick = {
                                        permissionLauncher.launch(
                                            arrayOf(Manifest.permission.READ_CONTACTS)
                                        )
                                    }
                                )
                            }

                            Tab.Messages -> if (smsGranted) {
                                MessagesScreen(
                                    model = model,
                                    groupsTab = messagesGroups,
                                    onGroupsTab = { groups ->
                                        if (groups != messagesGroups) {
                                            navigate(
                                                navStack.current.copy(
                                                    messagesGroups = groups
                                                )
                                            )
                                        }
                                    },
                                    onOpenThread = { id, title, address, highlight ->
                                        openThreadDestination(
                                            id, title, address, highlight
                                        )
                                    }
                                )
                            } else {
                                PermissionCard(
                                    title = stringResource(R.string.tab_messages),
                                    body = stringResource(R.string.permission_sms_body),
                                    button = stringResource(R.string.grant),
                                    onClick = {
                                        permissionLauncher.launch(
                                            arrayOf(Manifest.permission.READ_SMS)
                                        )
                                    }
                                )
                            }

                            Tab.Recent -> if (callsGranted) {
                                RecentScreen(
                                    model = model,
                                    onOpenCodes = {
                                        navigate(
                                            overlayDestination(
                                                NavDestination.OVERLAY_CODES
                                            )
                                        )
                                    },
                                    onCall = { call(it) },
                                    onOpenBlocked = {
                                        navigate(
                                            overlayDestination(
                                                NavDestination.OVERLAY_BLOCKED
                                            )
                                        )
                                    },
                                    onOpenContact = {
                                        openContactDestination(it)
                                    },
                                    onOpenThread = { id, title, address ->
                                        openThreadDestination(
                                            id, title, address
                                        )
                                    },
                                    onOpenNote = { noteId ->
                                        navigate(
                                            tabDestination(Tab.Notes)
                                                .copy(openNoteId = noteId),
                                            animateTab = true
                                        )
                                    },
                                    onOpenMessagesGroups = {
                                        navigate(
                                            tabDestination(Tab.Messages)
                                                .copy(messagesGroups = true),
                                            animateTab = true
                                        )
                                    },
                                    onOpenFamilyTree = {
                                        navigate(
                                            overlayDestination(
                                                NavDestination
                                                    .OVERLAY_FAMILY_TREE
                                            )
                                        )
                                    },
                                    onOpenPhoneInput = { text ->
                                        phonePrefill = text
                                        phonePrefillTick++
                                        goToTab(Tab.Phone, animate = true)
                                    },
                                    onOpenSettings = {
                                        navigate(
                                            overlayDestination(
                                                NavDestination.OVERLAY_SETTINGS
                                            )
                                        )
                                    }
                                )
                            } else {
                                PermissionCard(
                                    title = stringResource(R.string.tab_recent),
                                    body = stringResource(R.string.permission_calls_body),
                                    button = stringResource(R.string.grant),
                                    onClick = {
                                        permissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.READ_CALL_LOG,
                                                Manifest.permission.READ_PHONE_STATE
                                            )
                                        )
                                    }
                                )
                            }

                            Tab.Notes -> NotesScreen(
                                model = model,
                                openNoteId = openNoteId,
                                onOpenNoteConsumed = {
                                        openNoteId = null
                                        navStack.replaceCurrent(
                                            navStack.current
                                                .copy(openNoteId = "")
                                        )
                                        syncNavHistory()
                                    }
                            )
                        }
                    }
                }
            }
            simChoiceFor?.let { number ->
                val badges = com.lephono.bisto.platform.Lines.badges(context)
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { simChoiceFor = null },
                    title = { Text(androidx.compose.ui.res.stringResource(R.string.sim5_choose_title)) },
                    text = {
                        Column {
                            Text(androidx.compose.ui.res.stringResource(R.string.sim5_choose_body))
                            badges.forEach { badge ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    com.lephono.bisto.ui.SimBadge(
                                        badge.shape,
                                        androidx.compose.ui.graphics.Color(badge.colourArgb),
                                        22.dp
                                    )
                                    Spacer(Modifier.size(10.dp))
                                    Text(
                                        badge.shortLabel + " \u00b7 " + badge.label,
                                        modifier = Modifier.weight(1f)
                                    )
                                    androidx.compose.material3.TextButton(onClick = {
                                        simChoiceFor = null
                                        placeResolved(number, badge.subId)
                                    }) {
                                        Text(androidx.compose.ui.res.stringResource(R.string.call))
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {},
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { simChoiceFor = null }) {
                            Text(androidx.compose.ui.res.stringResource(R.string.cancel))
                        }
                    }
                )
            }
        }
    }
    }
    }
}

/**
 * Section swipe inside Settings (Batch 1): an edge swipe (starting within
 * 28dp of either screen edge, travelling 72dp+) switches to the neighbouring
 * section and leaves Settings. Edge-only on purpose — Settings is full of
 * sliders and horizontally scrolling chip rows that a full-width drag
 * detector would fight. Direction follows layout direction, matching the
 * main pager (in RTL the next section is reached by swiping right).
 */
@Composable
private fun Modifier.settingsEdgeSwipe(onSwipe: (Int) -> Unit): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = androidx.compose.ui.platform.LocalDensity.current
    return this.pointerInput(rtl) {
        val edgePx = with(density) { 28.dp.toPx() }
        val travelPx = with(density) { 72.dp.toPx() }
        awaitPointerEventScope {
            while (true) {
                val down = awaitPointerEvent(
                    androidx.compose.ui.input.pointer.PointerEventPass.Initial
                ).changes.firstOrNull {
                    it.changedToDown()
                } ?: continue
                val startX = down.position.x
                val fromEdge = startX <= edgePx || startX >= size.width - edgePx
                if (!fromEdge) continue
                var lastX = startX
                var up = false
                while (!up) {
                    val event = awaitPointerEvent(
                        androidx.compose.ui.input.pointer.PointerEventPass.Initial
                    )
                    val change = event.changes.firstOrNull { it.id == down.id }
                        ?: break
                    lastX = change.position.x
                    if (change.changedToUpOrCanceled()) up = true
                }
                val drag = lastX - startX
                if (kotlin.math.abs(drag) >= travelPx) {
                    var delta = if (drag < 0) 1 else -1
                    if (rtl) delta = -delta
                    onSwipe(delta)
                }
            }
        }
    }
}

private fun androidx.compose.ui.input.pointer.PointerInputChange.changedToDown(): Boolean =
    !previousPressed && pressed

private fun androidx.compose.ui.input.pointer.PointerInputChange.changedToUpOrCanceled(): Boolean =
    previousPressed && !pressed
