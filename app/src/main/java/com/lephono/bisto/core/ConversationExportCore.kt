package com.lephono.bisto.core

/**
 * Pure text building for conversation export (#21, 1.9.28).
 *
 * Chronological, oldest first, one block per message with its
 * direction labelled (received from the other party vs sent by the
 * owner). Labels and the timestamp format are supplied by the caller
 * (localized strings / locale date format live in the UI layer), so
 * this stays JVM-testable. The same lines feed the TXT file and the
 * PDF renderer, so both formats always say the same thing.
 *
 * Message types are Telephony.Sms.MESSAGE_TYPE_* values, inlined:
 * INBOX=1, SENT=2, DRAFT=3, OUTBOX=4, FAILED=5, QUEUED=6.
 */
object ConversationExportCore {

    const val TYPE_INBOX = 1
    const val TYPE_SENT = 2
    const val TYPE_DRAFT = 3
    const val TYPE_OUTBOX = 4
    const val TYPE_FAILED = 5
    const val TYPE_QUEUED = 6

    enum class Direction { INCOMING, OUTGOING, DRAFT, FAILED, OTHER }

    fun directionOf(type: Int): Direction = when (type) {
        TYPE_INBOX -> Direction.INCOMING
        TYPE_SENT, TYPE_OUTBOX, TYPE_QUEUED -> Direction.OUTGOING
        TYPE_DRAFT -> Direction.DRAFT
        TYPE_FAILED -> Direction.FAILED
        else -> Direction.OTHER
    }

    /** Localized labels, supplied by the UI from string resources. */
    data class Labels(
        val title: String,
        val exportedAt: String,
        val messageCount: String,
        val incoming: String,
        val outgoing: String,
        val draft: String,
        val failed: String,
        val truncatedNote: String = ""
    )

    /**
     * Export lines for [messages] (any order; sorted oldest first,
     * provider id breaking same-millisecond ties). [formatTime]
     * renders one message timestamp. [truncated] adds the caller's
     * honest "only the newest N messages" note to the header.
     */
    fun lines(
        messages: List<SmsMessage>,
        labels: Labels,
        formatTime: (Long) -> String,
        truncated: Boolean = false
    ): List<String> {
        val ordered = messages.sortedWith(
            compareBy<SmsMessage> { it.date }.thenBy { it.id }
        )
        val out = ArrayList<String>()
        out.add(labels.title)
        out.add(labels.exportedAt)
        out.add(labels.messageCount)
        if (truncated && labels.truncatedNote.isNotBlank()) {
            out.add(labels.truncatedNote)
        }
        out.add("")
        for (message in ordered) {
            val who = when (directionOf(message.type)) {
                Direction.INCOMING -> labels.incoming
                Direction.OUTGOING -> labels.outgoing
                Direction.DRAFT -> labels.draft
                Direction.FAILED -> labels.failed
                Direction.OTHER -> labels.incoming
            }
            out.add("[$who · ${formatTime(message.date)}]")
            // Body verbatim (multi-line bodies keep their lines); a
            // blank body still gets its header so the count matches.
            out.addAll(message.body.split("\n"))
            out.add("")
        }
        return out
    }

    /** The TXT file content: [lines] joined, single trailing newline. */
    fun text(
        messages: List<SmsMessage>,
        labels: Labels,
        formatTime: (Long) -> String,
        truncated: Boolean = false
    ): String = lines(messages, labels, formatTime, truncated)
        .joinToString("\n").trimEnd() + "\n"

    /** Safe file-name stem from a display name / number. */
    fun fileStem(displayName: String, address: String): String {
        val base = displayName.ifBlank { address }
            .replace(Regex("[^\\p{L}\\p{N}+]+"), "-")
            .trim('-')
            .take(48)
        return if (base.isBlank()) "conversation" else base
    }
}
