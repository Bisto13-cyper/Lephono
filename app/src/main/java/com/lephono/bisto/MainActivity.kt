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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lephono.bisto.platform.Dialer
import com.lephono.bisto.platform.Role
import com.lephono.bisto.ui.LephonoTheme
import com.lephono.bisto.ui.PermissionCard
import com.lephono.bisto.ui.screens.BlockedScreen
import com.lephono.bisto.ui.screens.CodesScreen
import com.lephono.bisto.ui.screens.ContactDetailScreen
import com.lephono.bisto.ui.screens.ContactEditScreen
import com.lephono.bisto.ui.screens.ContactsScreen
import com.lephono.bisto.ui.screens.MessagesScreen
import com.lephono.bisto.ui.screens.PhoneScreen
import com.lephono.bisto.ui.screens.RecentScreen
import com.lephono.bisto.ui.screens.SettingsScreen
import com.lephono.bisto.ui.screens.ThreadScreen

private enum class Tab(val label: Int, val icon: ImageVector, val key: String) {
    Contacts(R.string.tab_contacts, Icons.Filled.Person, "contacts"),
    Phone(R.string.tab_phone, Icons.Filled.Call, "phone"),
    Messages(R.string.tab_messages, Icons.Filled.Email, "messages"),
    Recent(R.string.tab_recent, Icons.Filled.List, "recent")
}

class MainActivity : ComponentActivity() {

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dialPrefill.value = telFromIntent(intent)
        setContent {
            AppRoot(model = model, dialPrefill = dialPrefill.value)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dialPrefill.value = telFromIntent(intent)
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
    }
}

@Composable
private fun AppRoot(model: AppModel, dialPrefill: String? = null) {
    val context = LocalContext.current
    val settings = model.settings.collectAsState().value

    var tab by remember { mutableStateOf(Tab.Phone) }
    var openContact by remember { mutableStateOf<Long?>(null) }
    var openThread by remember { mutableStateOf<Triple<Long, String, String>?>(null) }
    var addingContact by remember { mutableStateOf(false) }
    var showCodes by remember { mutableStateOf(false) }
    var showBlocked by remember { mutableStateOf(false) }
    // Saveable so a language change (which recreates the activity) lands back
    // on the settings screen instead of dropping to the Phone tab.
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var settingsSection by rememberSaveable { mutableStateOf<String?>(null) }
    var contactsGroups by rememberSaveable { mutableStateOf(false) }
    var messagesGroups by rememberSaveable { mutableStateOf(false) }
    var permsTick by remember { mutableStateOf(0) }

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
    val roleHeld = model.roleHeld.collectAsState().value
    val roleAvailable = model.roleAvailable.collectAsState().value

    val contactsGranted = remember(permsTick) { granted(Manifest.permission.READ_CONTACTS) }
    val callsGranted = remember(permsTick) { granted(Manifest.permission.READ_CALL_LOG) }
    val smsGranted = remember(permsTick) { granted(Manifest.permission.READ_SMS) }

    LaunchedEffect(Unit) { model.refreshEverything() }
    LaunchedEffect(tab) {
        when (tab) {
            Tab.Contacts -> model.refreshContacts()
            Tab.Recent -> model.refreshCalls()
            Tab.Messages -> model.refreshSms()
            Tab.Phone -> model.refreshLines()
        }
    }

    fun call(number: String, subId: Int? = null) {
        if (model.isBlocked(number)) {
            android.widget.Toast.makeText(
                context, R.string.blocked_number, android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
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

    BackHandler(
        enabled = openContact != null || openThread != null || showCodes || showSettings ||
            addingContact || showBlocked
    ) {
        when {
            showBlocked -> showBlocked = false
            addingContact -> addingContact = false
            openContact != null -> openContact = null
            openThread != null -> openThread = null
            showCodes -> showCodes = false
            showSettings -> showSettings = false
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.lephono.bisto.ui.LocalDigits provides settings.arabicDigits
    ) {
    LephonoTheme(
        theme = settings.themeFor(
            when {
                tab == Tab.Contacts && contactsGroups -> "groups"
                tab == Tab.Messages && messagesGroups -> "messages_groups"
                else -> tab.key
            }
        ),
        accentIndex = settings.accent,
        customAccent = settings.customAccent
    ) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Tab.values().forEach { t ->
                    NavigationBarItem(
                        selected = tab == t && openContact == null && openThread == null &&
                            !showCodes && !showSettings && !showBlocked,
                        onClick = {
                            tab = t
                            openContact = null
                            openThread = null
                            showCodes = false
                            showSettings = false
                            showBlocked = false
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
                                ) { Icon(t.icon, contentDescription = null) }
                            } else {
                                Icon(t.icon, contentDescription = null)
                            }
                        },
                        label = { Text(stringResource(t.label)) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val contact = openContact?.let { id -> model.contacts.collectAsState().value.firstOrNull { it.id == id } }
            when {
                addingContact -> ContactEditScreen(model = model, onDone = { addingContact = false })

                contact != null -> ContactDetailScreen(
                    model = model,
                    contact = contact,
                    onBack = { openContact = null },
                    onCall = { call(it, model.styleFor(contact.lookupKey).lineSubId.takeIf { s -> s >= 0 }) }
                )

                openThread != null -> ThreadScreen(
                    model = model,
                    threadId = openThread!!.first,
                    title = openThread!!.second,
                    address = openThread!!.third,
                    onBack = { openThread = null }
                )

                showBlocked -> BlockedScreen(model = model, onBack = { showBlocked = false })

                showCodes -> CodesScreen(model = model, onBack = { showCodes = false })

                showSettings -> SettingsScreen(
                    model = model,
                    section = settingsSection,
                    onRequestRole = {
                        val intent = Role.requestIntent(context)
                        if (intent != null) roleLauncher.launch(intent)
                    },
                    onRequestSmsRole = {
                        val intent = Role.smsRoleIntent(context)
                        if (intent != null) roleLauncher.launch(intent)
                    },
                    onRequestScreeningRole = {
                        val intent = Role.callScreeningRequestIntent(context)
                        if (intent != null) roleLauncher.launch(intent)
                        else Role.openDefaultApps(context)
                    },
                    onOpenBlocked = { showBlocked = true },
                    onBack = { showSettings = false }
                )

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
                            settingsSection = when {
                                tab == Tab.Contacts && contactsGroups -> "groups"
                                tab == Tab.Messages && messagesGroups -> "messages_groups"
                                else -> tab.key
                            }
                            showSettings = true
                        }) {
                            Icon(
                                Icons.Filled.Settings,
                                contentDescription = stringResource(R.string.tab_settings)
                            )
                        }
                    }

                    when (tab) {
                        Tab.Phone -> PhoneScreen(
                            model = model,
                            useArabicDigits = settings.arabicDigits,
                            onOpenCodes = { showCodes = true },
                            onCallNumber = { call(it) },
                            initialNumber = dialPrefill ?: "",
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

                        Tab.Contacts -> if (contactsGranted) {
                            ContactsScreen(
                                model = model,
                                showGroups = settings.showGroups,
                                favouritesFirst = settings.favouritesFirst,
                                groupsTab = contactsGroups,
                                onGroupsTab = { contactsGroups = it },
                                onOpenContact = { openContact = it },
                                onAddContact = { addingContact = true }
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
                                onGroupsTab = { messagesGroups = it },
                                onOpenThread = { id, title, address ->
                                    openThread = Triple(id, title, address)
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
                                onOpenCodes = { showCodes = true },
                                onCall = { call(it) },
                                onOpenBlocked = { showBlocked = true }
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
                    }
                }
            }
        }
    }
    }
    }
}
