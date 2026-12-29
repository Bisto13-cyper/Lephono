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
    /** Local DB (groups/membership) loaded; gates the Batch 3 message-group seed. */
    val localLoaded = MutableStateFlow(false)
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
        // Live Android state (ROLE_SMS + default package), re-read on
        // every resume / role-screen return via MainActivity — never a
        // cached flag (1.9.26 item 1.4).
        val sms = Role.smsRoleDecision(ctx)
        smsRoleHeld.value = sms.held
        smsRoleAvailable.value = sms.roleAvailable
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
                localLoaded.value = true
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

    /**
     * Thread id for an address-only notification tap (1.9.26 item
     * 1.1), or -1 when no stored thread matches yet. The conversation
     * still opens by address in that case, never Messages home.
     */
    suspend fun threadIdForAddress(address: String): Long =
        withContext(Dispatchers.IO) {
            try {
                smsRepo.threadIdForAddress(address)
            } catch (t: Throwable) {
                -1L
            }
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
     * Full-fidelity .vcf import (Batch 3, spec §5), shared by Contacts and
     * Settings > Contacts > Import/Export: every number, email, link,
     * birthday, company, note and Lephono custom field on the card.
     *
     * Duplicate handling is the caller's explicit choice, made in a
     * confirmation dialog before anything is written: [mode] "skip"
     * (safe default — duplicates untouched), "merge" (add only the fields
     * the existing contact lacks; nothing overwritten or deleted), or
     * "new" (import every card as a new contact). Returns
     * (added, merged, skipped). Call on a background dispatcher.
     */
    fun importParsed(
        parsed: List<com.lephono.bisto.data.VCard.Parsed>,
        mode: String
    ): Triple<Int, Int, Int> {
        val context = getApplication<Application>()
        var added = 0
        var merged = 0
        var skipped = 0
        val existing = contacts.value
        val seenCards = ArrayList<com.lephono.bisto.data.VCard.Parsed>()
        for (card in parsed) {
            // A duplicate of an earlier card in the same file is a
            // duplicate too (item 8): skip/merge must not create it
            // a second time just because the existing list is stale.
            val duplicateInFile = mode != "new" && seenCards.any { seen ->
                com.lephono.bisto.core.ContactImportMatch.isDuplicate(
                    card.name, card.numbers, card.emails,
                    com.lephono.bisto.core.ContactImportMatch.Existing(
                        seen.name,
                        seen.numbers.map {
                            com.lephono.bisto.core.Phones.normalize(it)
                        },
                        seen.emails
                    )
                )
            }
            seenCards.add(card)
            if (duplicateInFile) {
                skipped++
                continue
            }
            val match = existing.firstOrNull { c ->
                com.lephono.bisto.core.ContactImportMatch.isDuplicate(
                    card.name, card.numbers, card.emails,
                    com.lephono.bisto.core.ContactImportMatch.Existing(
                        c.name,
                        c.numbers.map { it.normalized },
                        c.emails.map { it.address }
                    )
                )
            }
            when {
                match == null || mode == "new" -> {
                    val parts = card.name.trim().split(Regex("\\s+"))
                        .filter { it.isNotEmpty() }
                    val created = com.lephono.bisto.data.ContactsWriter.addFull(
                        context,
                        com.lephono.bisto.data.ContactsWriter.NewContact(
                            givenName = parts.firstOrNull() ?: card.name,
                            familyName = parts.drop(1).joinToString(" "),
                            phones = card.numbers.map {
                                com.lephono.bisto.data.ContactsWriter.PhoneEntry(it)
                            },
                            emails = card.emails.map {
                                com.lephono.bisto.data.ContactsWriter.EmailEntry(it)
                            },
                            note = card.note,
                            birthday = card.birthday ?: "",
                            websites = card.urls,
                            company = card.company
                        )
                    )
                    if (created != null) {
                        added++
                        val key = created.lookupKey
                        if (key != null &&
                            (card.groups.isNotEmpty() ||
                                card.tags.isNotEmpty())
                        ) {
                            com.lephono.bisto.data.ContactTransferData
                                .applyAssociations(
                                    context, key, created.rawContactId,
                                    card.groups, card.tags,
                                    systemGroups.value,
                                    card.numbers, card.emails
                                )
                        }
                        if (key != null && card.customFields.isNotEmpty()) {
                            com.lephono.bisto.data.ContactMeta.update(context, key) {
                                it.copy(
                                    customFields = card.customFields,
                                    contactName = card.name
                                )
                            }
                        }
                    } else skipped++
                }
                mode == "merge" && match != null -> {
                    var changed = false
                    for (number in card.numbers) {
                        if (match.numbers.none {
                                it.normalized == com.lephono.bisto.core.Phones.normalize(number)
                            }
                        ) {
                            if (com.lephono.bisto.data.ContactsWriter.addNumber(
                                    context, match.lookupKey, number
                                )
                            ) changed = true
                        }
                    }
                    for (email in card.emails) {
                        if (match.emails.none {
                                it.address.equals(email, ignoreCase = true)
                            }
                        ) {
                            if (com.lephono.bisto.data.ContactsWriter.addEmail(
                                    context, match.lookupKey, email
                                )
                            ) changed = true
                        }
                    }
                    for (url in card.urls) {
                        if (com.lephono.bisto.data.ContactExtras.addWebsite(
                                context, match.lookupKey, url
                            )
                        ) changed = true
                    }
                    if (!card.birthday.isNullOrBlank() &&
                        com.lephono.bisto.data.ContactExtras.load(context, match.id)
                            .birthday.isNullOrBlank()
                    ) {
                        if (com.lephono.bisto.data.ContactExtras.setBirthday(
                                context, match.lookupKey, card.birthday
                            )
                        ) changed = true
                    }
                    if (card.customFields.isNotEmpty()) {
                        com.lephono.bisto.data.ContactMeta.update(
                            context, match.lookupKey
                        ) { meta ->
                            meta.copy(
                                customFields = (meta.customFields + card.customFields)
                                    .distinctBy { it.label.lowercase() to it.value },
                                contactName = match.name
                            )
                        }
                        changed = true
                    }
                    if (card.groups.isNotEmpty() || card.tags.isNotEmpty()) {
                        val numbers = (match.numbers.map { it.number } +
                            card.numbers).distinct()
                        val emails = (match.emails.map { it.address } +
                            card.emails).distinct()
                        val result = com.lephono.bisto.data
                            .ContactTransferData.applyAssociations(
                                context, match.lookupKey, null,
                                card.groups, card.tags,
                                systemGroups.value, numbers, emails
                            )
                        if (result.applied > 0) changed = true
                    }
                    if (changed) merged++ else skipped++
                }
                else -> {
                    // Skip: fields untouched, but group/tag
                    // associations the user chose to import still
                    // union onto the existing contact.
                    if (match != null &&
                        (card.groups.isNotEmpty() || card.tags.isNotEmpty())
                    ) {
                        com.lephono.bisto.data.ContactTransferData
                            .applyAssociations(
                                context, match.lookupKey, null,
                                card.groups, card.tags,
                                systemGroups.value,
                                (match.numbers.map { it.number } +
                                    card.numbers).distinct(),
                                (match.emails.map { it.address } +
                                    card.emails).distinct()
                            )
                    }
                    skipped++
                }
            }
        }
        if (added > 0 || merged > 0) refreshContacts()
        return Triple(added, merged, skipped)
    }

    /** How many cards in [parsed] duplicate an existing contact. */
    fun duplicateCount(parsed: List<com.lephono.bisto.data.VCard.Parsed>): Int =
        com.lephono.bisto.core.ContactImportMatch.duplicateCount(
            parsed.map { Triple(it.name, it.numbers, it.emails) },
            contacts.value.map { c ->
                com.lephono.bisto.core.ContactImportMatch.Existing(
                    c.name,
                    c.numbers.map { it.normalized },
                    c.emails.map { it.address }
                )
            }
        )

    /**
     * Older one-tap import entries (Backup card): safe by construction —
     * duplicates are skipped, never overwritten or duplicated silently.
     * The Import/Export area uses [importParsed] with an explicit choice.
     * Returns how many contacts were added.
     */
    fun importContacts(text: String): Int {
        // Content-validated like every other route: a non-vCard file
        // imports nothing instead of being parsed on trust.
        val validation = com.lephono.bisto.core.ContactTransfer.validate(
            null, null, text,
            setOf(com.lephono.bisto.core.ContactTransfer.Format.VCF)
        )
        if (validation !is com.lephono.bisto.core.ContactTransfer
                .Validation.Accepted
        ) {
            return 0
        }
        return importParsed(
            com.lephono.bisto.data.VCard.parse(text), "skip"
        ).first
    }

    /**
     * Every contact as one .vcf text for Settings > Contacts data export,
     * with birthday/links/custom fields. Returns the text and how many
     * contacts it holds. Call on a background dispatcher.
     */
    fun exportAllContactsText(): Pair<String, Int> {
        val all = contacts.value
        // Groups (CATEGORIES) and per-field tags ride along (item 8).
        val text = com.lephono.bisto.data.ContactTransferData.buildExport(
            getApplication(),
            com.lephono.bisto.core.ContactTransfer.Format.VCF,
            all, systemGroups.value, myGroups.value, myMembership.value
        )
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
