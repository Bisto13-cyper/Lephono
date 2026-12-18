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

    private val db = Db(app)
    private val codesRepo = CodesRepo(db)
    private val stylesRepo = StylesRepo(db)
    private val groupsRepo = GroupsRepo(db)
    private val contactsRepo = ContactsRepo(app)
    private val callsRepo = CallLogRepo(app)
    private val smsRepo = SmsRepo(app)

    val contacts = MutableStateFlow<List<Contact>>(emptyList())
    val systemGroups = MutableStateFlow<List<Group>>(emptyList())
    val myGroups = MutableStateFlow<List<Group>>(emptyList())
    val styles = MutableStateFlow<Map<String, ContactStyle>>(emptyMap())
    val myMembership = MutableStateFlow<Map<Long, Set<String>>>(emptyMap())
    val calls = MutableStateFlow<List<CallRow>>(emptyList())
    val threads = MutableStateFlow<List<SmsThread>>(emptyList())
    val codes = MutableStateFlow<List<CodeEntry>>(emptyList())
    val lines = MutableStateFlow<List<LineInfo>>(emptyList())

    val roleHeld = MutableStateFlow(false)
    val roleAvailable = MutableStateFlow(true)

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
    }

    fun refreshLocal() {
        viewModelScope.launch(Dispatchers.IO) {
            val s = stylesRepo.all()
            val g = groupsRepo.all()
            val c = codesRepo.all()
            val m = groupsRepo.membership()
            withContext(Dispatchers.Main) {
                styles.value = s
                myGroups.value = g
                codes.value = c
                myMembership.value = m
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

    fun addGroup(title: String) {
        viewModelScope.launch(Dispatchers.IO) {
            groupsRepo.add(title)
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
}
