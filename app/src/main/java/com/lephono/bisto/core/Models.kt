package com.lephono.bisto.core

data class PhoneRow(
    val number: String,
    val normalized: String,
    val type: Int,
    val label: String
)

data class EmailRow(
    val address: String,
    val type: Int,
    val label: String
)

data class Contact(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val numbers: List<PhoneRow>,
    val starred: Boolean,
    val photoUri: String?,
    val groupIds: List<Long>,
    val sortKey: String,
    val keys: List<String>,
    val emails: List<EmailRow> = emptyList(),
    /** Provider LAST_TIME_CONTACTED / TIMES_CONTACTED (0 when unknown). */
    val lastContacted: Long = 0L,
    val timesContacted: Int = 0,
    val customRingtone: String? = null
) {
    val primary: PhoneRow? get() = numbers.firstOrNull()
    val initials: String
        get() {
            val parts = name.trim().split(" ").filter { it.isNotEmpty() }
            return when {
                parts.isEmpty() -> "#"
                parts.size == 1 -> parts[0].take(1)
                else -> parts[0].take(1) + parts[1].take(1)
            }
        }
}

data class Group(val id: Long, val title: String, val system: Boolean, val count: Int, val image: String? = null)

data class CallRow(
    val id: Long,
    val number: String,
    val name: String?,
    val date: Long,
    val duration: Long,
    val type: Int,
    val isNew: Boolean,
    val normalized: String
)

data class SmsThread(
    val threadId: Long,
    val address: String,
    val snippet: String,
    val date: Long,
    val count: Int,
    val name: String?
)

data class SmsMessage(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val type: Int
)

data class CodeEntry(
    val id: Long,
    val label: String,
    val kind: Int,
    val payload: String,
    val note: String,
    val created: Long,
    val lastUsed: Long,
    val uses: Int
) {
    companion object {
        const val KIND_USSD = 0
        const val KIND_PIN = 1
        const val KIND_DOOR = 2
        const val KIND_SEQUENCE = 3
        const val KIND_TEXT = 4
    }
}

data class ContactStyle(
    val lookupKey: String,
    val colour: Int,
    val ringMode: Int,
    val lineSubId: Int,
    val note: String
) {
    companion object {
        const val RING_DEFAULT = 0
        const val RING_RING = 1
        const val RING_VIBRATE = 2
        const val RING_SILENT = 3
    }
}

data class LineInfo(
    val subId: Int,
    val slot: Int,
    val label: String,
    val carrier: String,
    val number: String
)
