package com.lephono.bisto

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.CodeEntry
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.LineInfo
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.SmsMessage
import com.lephono.bisto.core.SmsThread
import com.lephono.bisto.data.CallLogRepo
import com.lephono.bisto.data.CodesRepo
import com.lephono.bisto.data.ContactsRepo
import com.lephono.bisto.data.Db
import com.lephono.bisto.data.GroupsRepo
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.data.SmsRepo
import com.lephono.bisto.data.StylesRepo
import com.lephono.bisto.platform.Lines
import com.lephono.bisto.platform.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppModel(app: Application) : AndroidViewModel(app) {

    val prefs = Prefs(app)
    val settings = MutableStateFlow(prefs.load())

    fun updateSettings(block: (com.lephono.bisto.core.Settings) -> com.lephono.bisto.core.Settings) {
        val next = block(settings.value)
        settings.value = next
        prefs.save(next)
    }

    private val db = Db(app)
    private val codesRepo = CodesRepo(db)
    private val stylesRepo = StylesRepo(db)
    private val groupsRepo = GroupsRepo(db)
    private val contactsRepo = ContactsRepo(app)
    private val callsRepo = CallLogRepo(app)
    private val smsRepo = SmsRepo(app)
    private val blockRepo = com.lephono.bisto.data.BlocklistRepo(db)

    val contacts = MutableStateFlow<List<Contact>>(emptyList())
    val systemGroups = MutableStateFlow<List<Group>>(emptyList())
    val myGroups = MutableStateFlow<List<Group>>(emptyList())
    val styles = MutableStateFlow<Map<String, ContactStyle>>(emptyMap())
    val myMembership = MutableStateFlow<Map<Long, Set<String>>>(emptyMap())
    val calls = MutableStateFlow<List<CallRow>>(emptyList())
    val blocked = MutableStateFlow<Set<String>>(emptySet())
    val threads = MutableStateFlow<List<SmsThread>>(emptyList())
    val codes = MutableStateFlow<List<CodeEntry>>(emptyList())
    val lines = MutableStateFlow<List<LineInfo>>(emptyList())

    val roleHeld = MutableStateFlow(false)
    val roleAvailable = MutableStateFlow(true)
    val smsRoleHeld = MutableStateFlow(false)
    val smsRoleAvailable = MutableStateFlow(true)

    val contactsLoaded = MutableStateFlow(false)
    val callsLoaded = MutableStateFlow(false)
    val smsLoaded = MutableStateFlow(false)

    private val byNumber = MutableStateFlow<Map<String, String>>(emptyMap())

    init {
        refreshRole()
        refreshLocal()
        refreshContacts()
        refreshCalls()
        refreshSms()
        refreshLines()
    }

    fun refreshRole() {
        val ctx = getApplication<Application>()
        roleHeld.value = Role.isDialer(ctx)
        roleAvailable.value = Role.isAvailable(ctx)
        smsRoleHeld.value = Role.isDefaultSms(ctx)
        smsRoleAvailable.value = Role.smsRoleAvailable(ctx)
    }

    fun refreshLocal() {
        viewModelScope.launch(Dispatchers.IO) {
            val s = stylesRepo.all()
            val g = groupsRepo.all()
            val c = codesRepo.all()
            val m = groupsRepo.membership()
            val b = blockRepo.all()
            withContext(Dispatchers.Main) {
                styles.value = s
                myGroups.value = g
                codes.value = c
                myMembership.value = m
                blocked.value = b
            }
        }
    }

    fun refreshContacts() {
        viewModelScope.launch(Dispatchers.IO) {
            val result = contactsRepo.load()
            val map = HashMap<String, String>(result.contacts.size * 2)
            for (c in result.contacts) {
                for (n in c.numbers) {
                    if (n.normalized.isNotEmpty()) map[n.normalized] = c.name
                }
            }
            withContext(Dispatchers.Main) {
                contacts.value = result.contacts
                systemGroups.value = result.groups
                byNumber.value = map
                contactsLoaded.value = true
            }
        }
    }

    fun refreshCalls() {
        viewModelScope.launch(Dispatchers.IO) {
            val rows = callsRepo.load()
            withContext(Dispatchers.Main) {
                calls.value = rows
                callsLoaded.value = true
            }
        }
    }

    fun refreshSms() {
        viewModelScope.launch(Dispatchers.IO) {
            val rows = smsRepo.threads()
            withContext(Dispatchers.Main) {
                threads.value = rows
                smsLoaded.value = true
            }
        }
    }

    fun refreshLines() {
        viewModelScope.launch(Dispatchers.IO) {
            val rows = Lines.list(getApplication())
            withContext(Dispatchers.Main) { lines.value = rows }
        }
    }

    fun refreshEverything() {
        refreshRole()
        refreshLocal()
        refreshContacts()
        refreshCalls()
        refreshSms()
        refreshLines()
    }

    fun nameFor(number: String, cached: String? = null): String? {
        if (!cached.isNullOrBlank()) return cached
        val n = Phones.normalize(number)
        byNumber.value[n]?.let { return it }
        val tail = Phones.tail(n)
        if (tail.length >= 7) {
            byNumber.value.entries.firstOrNull { it.key.endsWith(tail) }?.let { return it.value }
        }
        return null
    }

    fun styleFor(lookupKey: String): ContactStyle =
        styles.value[lookupKey] ?: ContactStyle(lookupKey, 0, ContactStyle.RING_DEFAULT, -1, "")

    fun saveStyle(style: ContactStyle) {
        viewModelScope.launch(Dispatchers.IO) {
            stylesRepo.put(style)
            val s = stylesRepo.all()
            withContext(Dispatchers.Main) { styles.value = s }
        }
    }

    /** Staged-editor save: completes before the Saved confirmation shows. */
    suspend fun saveStyleNow(style: ContactStyle) = withContext(Dispatchers.IO) {
        stylesRepo.put(style)
        val s = stylesRepo.all()
        withContext(Dispatchers.Main) { styles.value = s }
    }

    /** Staged-editor save: create a group invented while editing, at Save. */
    suspend fun addGroupNow(title: String): Long = withContext(Dispatchers.IO) {
        val id = groupsRepo.add(title)
        val g = groupsRepo.all()
        withContext(Dispatchers.Main) { myGroups.value = g }
        id
    }

    /** Staged-editor save: completes before the Saved confirmation shows. */
    suspend fun setMemberNow(groupId: Long, lookupKey: String, member: Boolean) =
        withContext(Dispatchers.IO) {
            groupsRepo.setMember(groupId, lookupKey, member)
            val m = groupsRepo.membership()
            val g = groupsRepo.all()
            withContext(Dispatchers.Main) {
                myMembership.value = m
                myGroups.value = g
            }
        }

    /**
     * Speed dial 1 is the voicemail slot, the way stock dialers do it, but the number is
     * the owner's to set: the carrier voicemail getter is not usable on every API level.
     */
    val voicemailNumber: String?
        get() = settings.value.speedDial["1"]

    fun isBlocked(number: String): Boolean = blocked.value.contains(Phones.normalize(number))

    fun block(number: String) {
        viewModelScope.launch(Dispatchers.IO) {
            blockRepo.add(number)
            val b = blockRepo.all()
            withContext(Dispatchers.Main) { blocked.value = b }
        }
    }

    fun unblock(number: String) {
        viewModelScope.launch(Dispatchers.IO) {
            blockRepo.remove(number)
            val b = blockRepo.all()
            withContext(Dispatchers.Main) { blocked.value = b }
        }
    }

    fun addGroup(title: String, image: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            groupsRepo.add(title, image)
            val g = groupsRepo.all()
            withContext(Dispatchers.Main) { myGroups.value = g }
        }
    }

    fun setMember(groupId: Long, lookupKey: String, member: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            groupsRepo.setMember(groupId, lookupKey, member)
            val m = groupsRepo.membership()
            val g = groupsRepo.all()
            withContext(Dispatchers.Main) {
                myMembership.value = m
                myGroups.value = g
            }
        }
    }

    fun addCode(label: String, kind: Int, payload: String, note: String, onDone: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            codesRepo.add(label, kind, payload, note)
            val c = codesRepo.all()
            withContext(Dispatchers.Main) {
                codes.value = c
                onDone()
            }
        }
    }

    fun deleteCode(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            codesRepo.delete(id)
            val c = codesRepo.all()
            withContext(Dispatchers.Main) { codes.value = c }
        }
    }

    fun markCodeUsed(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { codesRepo.markUsed(id) }
    }

    suspend fun messages(threadId: Long): List<SmsMessage> = withContext(Dispatchers.IO) {
        smsRepo.messages(threadId)
    }

    /** Needs the messaging role on most builds; a refusal is silent on purpose. */
    fun markThreadRead(threadId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val values = android.content.ContentValues().apply {
                    put(android.provider.Telephony.Sms.READ, 1)
                }
                getApplication<Application>().contentResolver.update(
                    android.provider.Telephony.Sms.CONTENT_URI,
                    values,
                    "${android.provider.Telephony.Sms.THREAD_ID} = ?",
                    arrayOf(threadId.toString())
                )
            } catch (t: Throwable) {
            }
        }
    }

    fun exportContactText(lookupKey: String): String? {
        val contact = contacts.value.firstOrNull { it.lookupKey == lookupKey } ?: return null
        val extras = com.lephono.bisto.data.ContactExtras.load(getApplication(), contact.id)
        return com.lephono.bisto.data.VCard.build(contact, extras.birthday, extras.websites)
    }

    /**
     * Full-fidelity .vcf import for Settings > Contacts data (and the older
     * entries that share it): every number, email, link, birthday, company,
     * note and Lephono custom field on the card, not just name + first
     * number. Call on a background dispatcher.
     */
    fun importContacts(text: String): Int {
        val parsed = com.lephono.bisto.data.VCard.parse(text)
        var added = 0
        for (p in parsed) {
            val parts = p.name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val created = com.lephono.bisto.data.ContactsWriter.addFull(
                getApplication(),
                com.lephono.bisto.data.ContactsWriter.NewContact(
                    givenName = parts.firstOrNull() ?: p.name,
                    familyName = parts.drop(1).joinToString(" "),
                    phones = p.numbers.map {
                        com.lephono.bisto.data.ContactsWriter.PhoneEntry(it)
                    },
                    emails = p.emails.map {
                        com.lephono.bisto.data.ContactsWriter.EmailEntry(it)
                    },
                    note = p.note,
                    birthday = p.birthday ?: "",
                    websites = p.urls,
                    company = p.company
                )
            )
            if (created != null) {
                added++
                val key = created.lookupKey
                if (key != null && p.customFields.isNotEmpty()) {
                    com.lephono.bisto.data.ContactMeta.update(getApplication(), key) {
                        it.copy(customFields = p.customFields, contactName = p.name)
                    }
                }
            }
        }
        if (added > 0) refreshContacts()
        return added
    }

    /**
     * Every contact as one .vcf text for Settings > Contacts data export,
     * with birthday/links/custom fields. Returns the text and how many
     * contacts it holds. Call on a background dispatcher.
     */
    fun exportAllContactsText(): Pair<String, Int> {
        val all = contacts.value
        val text = com.lephono.bisto.data.VCard.buildAll(all) { c ->
            val extras = com.lephono.bisto.data.ContactExtras.load(getApplication(), c.id)
            Triple(
                extras.birthday, extras.websites,
                com.lephono.bisto.data.ContactMeta.load(getApplication(), c.lookupKey)
                    .customFields
            )
        }
        return text to all.size
    }

    fun exportData(): String = com.lephono.bisto.data.Backup.export(
        settings.value, styles.value, myGroups.value, myMembership.value
    )

    fun importData(text: String): Boolean {
        val restored = com.lephono.bisto.data.Backup.parse(text)
        restored.settings?.let { st -> updateSettings { _ -> st } }
        for (style in restored.styles) stylesRepo.put(style)
        for ((title, members) in restored.groups) {
            if (myGroups.value.none { it.title == title }) {
                val id = groupsRepo.add(title)
                for (m in members) groupsRepo.setMember(id, m, true)
            }
        }
        refreshLocal()
        return restored.settings != null || restored.styles.isNotEmpty() || restored.groups.isNotEmpty()
    }
}
