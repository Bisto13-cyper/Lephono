package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.Phones
import java.util.UUID
import kotlin.math.abs

/** A bookmark dropped at [offsetSec] into a call (callmark). */
data class Mark(
    val id: String,
    val number: String,
    val callStart: Long,
    val offsetSec: Long,
    val createdAt: Long,
    val label: String,
    val recordingPath: String,
    /** Seconds into the recording file, or -1 when the mark is not in it
     *  (no recording, or dropped before recording started). Distinct from
     *  [offsetSec] (seconds into the call): recording may start late. */
    val recordingOffsetSec: Long = -1L
)

/** A note written at [offsetSec] into a call, while the call was live. */
data class TimedNote(
    val id: String,
    val number: String,
    val callStart: Long,
    val offsetSec: Long,
    val createdAt: Long,
    val text: String,
    val simLabel: String,
    val durationSoFarSec: Long,
    /** Seconds into the session recording, or -1 when not in it. */
    val recordingOffsetSec: Long = -1L
)

/**
 * Callmarks, timed in-call notes and the recording that belongs to a call
 * session. JSON in its own SharedPreferences file (`lephono_call_extras`),
 * so no database migration and a corrupt value degrades to "empty", never
 * a crash in the in-call screen.
 *
 * A call session is identified by (number, callStart). Marks/notes created
 * during recording usually have no recording path yet — the file is only
 * finalised when the call ends — so [setRecordingForCall] backfills the
 * session: marks get the path stamped on them, and the session recording
 * is recorded for notes (which carry no path field of their own) to be
 * played back from via [recordingForCall].
 *
 * Session matching tolerates a [SESSION_TOLERANCE_MS] clock difference:
 * the in-call service, the recorder and the call log do not all stamp the
 * exact same millisecond for "call started".
 *
 * The JSON codec is hand-rolled for these flat records (string/long fields
 * only) instead of org.json, so encode/decode stay pure and unit-testable
 * on the JVM. It writes standard JSON and parses standard JSON of the
 * same shape; unknown fields are ignored, missing fields default.
 */
object CallExtras {

    const val PREFS_NAME = "lephono_call_extras"
    const val SESSION_TOLERANCE_MS = 5L * 60L * 1000L

    private const val KEY_MARKS = "marks"
    private const val KEY_NOTES = "timed_notes"
    private const val KEY_RECORDINGS = "recordings"

    private const val MAX_MARKS = 500
    private const val MAX_NOTES = 500
    private const val MAX_RECORDINGS = 200

    private val lock = Any()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ---- Marks -----------------------------------------------------------

    fun addMark(
        context: Context,
        number: String,
        callStart: Long,
        offsetSec: Long,
        label: String = "",
        recordingPath: String = "",
        recordingOffsetSec: Long = -1L
    ): Mark {
        val mark = Mark(
            id = UUID.randomUUID().toString(),
            number = number,
            callStart = callStart,
            offsetSec = offsetSec.coerceAtLeast(0L),
            createdAt = System.currentTimeMillis(),
            label = label.trim(),
            recordingPath = recordingPath,
            recordingOffsetSec = recordingOffsetSec
        )
        synchronized(lock) {
            val all = (loadMarks(context) + mark)
                .sortedByDescending { it.createdAt }
                .take(MAX_MARKS)
            save(context, KEY_MARKS, encodeMarks(all))
        }
        return mark
    }

    fun allMarks(context: Context): List<Mark> = synchronized(lock) { loadMarks(context) }

    /** Marks for a number, newest call first, then by offset in the call. */
    fun marksForNumber(context: Context, number: String): List<Mark> =
        allMarks(context)
            .filter { sameNumber(it.number, number) }
            .sortedWith(
                compareByDescending<Mark> { it.callStart }
                    .thenBy { it.offsetSec }
                    .thenBy { it.createdAt }
            )

    /** Marks for one call session, in playback (offset) order. */
    fun marksForCall(context: Context, number: String, callStart: Long): List<Mark> =
        allMarks(context)
            .filter { sameNumber(it.number, number) && sameSession(it.callStart, callStart) }
            .sortedWith(compareBy<Mark> { it.offsetSec }.thenBy { it.createdAt })

    /** Merge restored marks in by id (backup restore). Returns count added. */
    fun importMarks(context: Context, marks: List<Mark>): Int = synchronized(lock) {
        val existing = loadMarks(context)
        val have = existing.map { it.id }.toSet()
        val fresh = marks.filter { it.id.isNotBlank() && it.id !in have }
        if (fresh.isNotEmpty()) {
            save(
                context, KEY_MARKS,
                encodeMarks((existing + fresh).sortedByDescending { it.createdAt }
                    .take(MAX_MARKS))
            )
        }
        fresh.size
    }

    fun deleteMark(context: Context, id: String): Boolean = synchronized(lock) {
        val all = loadMarks(context)
        val kept = all.filter { it.id != id }
        if (kept.size == all.size) {
            false
        } else {
            save(context, KEY_MARKS, encodeMarks(kept))
            true
        }
    }

    // ---- Timed notes -------------------------------------------------------

    fun addNote(
        context: Context,
        number: String,
        callStart: Long,
        offsetSec: Long,
        text: String,
        simLabel: String = "",
        durationSoFarSec: Long = 0L,
        recordingOffsetSec: Long = -1L
    ): TimedNote {
        val note = TimedNote(
            id = UUID.randomUUID().toString(),
            number = number,
            callStart = callStart,
            offsetSec = offsetSec.coerceAtLeast(0L),
            createdAt = System.currentTimeMillis(),
            text = text.trim(),
            simLabel = simLabel,
            durationSoFarSec = durationSoFarSec.coerceAtLeast(0L),
            recordingOffsetSec = recordingOffsetSec
        )
        synchronized(lock) {
            val all = (loadNotes(context) + note)
                .sortedByDescending { it.createdAt }
                .take(MAX_NOTES)
            save(context, KEY_NOTES, encodeNotes(all))
        }
        return note
    }

    /** Every timed note, newest first (search / notes list). */
    fun allTimedNotes(context: Context): List<TimedNote> =
        synchronized(lock) { loadNotes(context) }
            .sortedByDescending { it.createdAt }

    /** Notes for a number, newest call first, then by offset in the call. */
    fun notesForNumber(context: Context, number: String): List<TimedNote> =
        allTimedNotes(context)
            .filter { sameNumber(it.number, number) }
            .sortedWith(
                compareByDescending<TimedNote> { it.callStart }
                    .thenBy { it.offsetSec }
                    .thenBy { it.createdAt }
            )

    /** Notes for one call session, in the order they were written. */
    fun notesForCall(context: Context, number: String, callStart: Long): List<TimedNote> =
        allTimedNotes(context)
            .filter { sameNumber(it.number, number) && sameSession(it.callStart, callStart) }
            .sortedWith(compareBy<TimedNote> { it.offsetSec }.thenBy { it.createdAt })

    /** Merge restored timed notes in by id (backup restore). Returns count added. */
    fun importTimedNotes(context: Context, notes: List<TimedNote>): Int =
        synchronized(lock) {
            val existing = loadNotes(context)
            val have = existing.map { it.id }.toSet()
            val fresh = notes.filter { it.id.isNotBlank() && it.id !in have }
            if (fresh.isNotEmpty()) {
                save(
                    context, KEY_NOTES,
                    encodeNotes((existing + fresh).sortedByDescending { it.createdAt }
                        .take(MAX_NOTES))
                )
            }
            fresh.size
        }

    fun deleteNote(context: Context, id: String): Boolean = synchronized(lock) {
        val all = loadNotes(context)
        val kept = all.filter { it.id != id }
        if (kept.size == all.size) {
            false
        } else {
            save(context, KEY_NOTES, encodeNotes(kept))
            true
        }
    }

    // ---- Session recordings --------------------------------------------------

    private data class Recording(
        val number: String,
        val callStart: Long,
        val path: String,
        val updatedAt: Long
    )

    /**
     * Attach the finished recording file to a call session. Backfills the
     * session's marks (created mid-call with a blank path) and records the
     * session path so its timed notes can play from [recordingForCall].
     */
    fun setRecordingForCall(
        context: Context,
        number: String,
        callStart: Long,
        path: String,
        recordingStartedAt: Long = 0L
    ) {
        if (path.isBlank()) return
        synchronized(lock) {
            val recordings = loadRecordings(context).filterNot {
                sameNumber(it.number, number) && sameSession(it.callStart, callStart)
            } + Recording(number, callStart, path, System.currentTimeMillis())
            save(
                context, KEY_RECORDINGS,
                encodeRecordings(
                    recordings.sortedByDescending { it.updatedAt }.take(MAX_RECORDINGS)
                )
            )

            val recStart = recordingStartedAt.takeIf { it > 0L }
                ?: recordingStartFromPath(path)
            val marks = loadMarks(context)
            val stamped = marks.map { mark ->
                if (sameNumber(mark.number, number) &&
                    sameSession(mark.callStart, callStart)
                ) {
                    mark.copy(
                        recordingPath = path,
                        recordingOffsetSec = if (mark.recordingOffsetSec >= 0L) {
                            mark.recordingOffsetSec
                        } else {
                            recordingOffsetFor(mark.createdAt, recStart)
                        }
                    )
                } else {
                    mark
                }
            }
            if (stamped != marks) save(context, KEY_MARKS, encodeMarks(stamped))

            val notes = loadNotes(context)
            val stampedNotes = notes.map { note ->
                if (sameNumber(note.number, number) &&
                    sameSession(note.callStart, callStart) &&
                    note.recordingOffsetSec < 0L
                ) {
                    note.copy(
                        recordingOffsetSec = recordingOffsetFor(note.createdAt, recStart)
                    )
                } else {
                    note
                }
            }
            if (stampedNotes != notes) {
                save(context, KEY_NOTES, encodeNotes(stampedNotes))
            }
        }
    }

    /** Recording for one call session, or null when that call was not recorded. */
    fun recordingForCall(context: Context, number: String, callStart: Long): String? {
        synchronized(lock) {
            loadRecordings(context)
                .filter { sameNumber(it.number, number) && sameSession(it.callStart, callStart) }
                .maxByOrNull { it.updatedAt }
                ?.let { return it.path }
        }
        // Fall back to a path stamped directly on a mark of this session.
        return marksForCall(context, number, callStart)
            .firstOrNull { it.recordingPath.isNotBlank() }
            ?.recordingPath
    }

    /** One indexed session recording, for Memory Management (Batch 7). */
    data class RecordingInfo(
        val number: String,
        val callStart: Long,
        val path: String,
        val updatedAt: Long
    )

    /** Every indexed session recording, newest call first. */
    fun allRecordings(context: Context): List<RecordingInfo> = synchronized(lock) {
        loadRecordings(context)
            .map { RecordingInfo(it.number, it.callStart, it.path, it.updatedAt) }
            .sortedByDescending { it.callStart }
    }

    /**
     * Forget one recording: drop its index entry and unstamp marks that
     * pointed at it. The file itself is the caller's to delete.
     */
    fun removeRecording(context: Context, path: String) {
        if (path.isBlank()) return
        synchronized(lock) {
            val kept = loadRecordings(context).filter { it.path != path }
            save(context, KEY_RECORDINGS, encodeRecordings(kept))
            val marks = loadMarks(context)
            val unstamped = marks.map { mark ->
                if (mark.recordingPath == path) {
                    mark.copy(recordingPath = "", recordingOffsetSec = -1L)
                } else {
                    mark
                }
            }
            if (unstamped != marks) save(context, KEY_MARKS, encodeMarks(unstamped))
        }
    }

    /** Most recent recording for a number, across all its calls. */
    fun recordingForNumber(context: Context, number: String): String? {
        synchronized(lock) {
            loadRecordings(context)
                .filter { sameNumber(it.number, number) }
                .maxByOrNull { it.callStart }
                ?.let { return it.path }
        }
        return marksForNumber(context, number)
            .firstOrNull { it.recordingPath.isNotBlank() }
            ?.recordingPath
    }

    // ---- Matching (pure) -----------------------------------------------------

    /**
     * Same subscriber in national or international dress. Short codes match
     * on exact digits only — a 5-digit hotline is not the tail of a mobile.
     */
    fun sameNumber(a: String, b: String): Boolean {
        val da = Phones.digits(a)
        val db = Phones.digits(b)
        if (da.isEmpty() || db.isEmpty()) return false
        if (da == db) return true
        if (da.length < 9 || db.length < 9) return false
        return Phones.normalize(a) == Phones.normalize(b) ||
            da.endsWith(db) || db.endsWith(da)
    }

    /** Same call session: identical start, or within the tolerance window. */
    fun sameSession(a: Long, b: Long): Boolean =
        a == b || (a > 0L && b > 0L && abs(a - b) <= SESSION_TOLERANCE_MS)

    /**
     * Recording start encoded in the recorder's file name
     * (`call_<startMillis>.wav`), or 0 when the name carries none.
     */
    fun recordingStartFromPath(path: String): Long {
        val name = path.substringAfterLast('/')
        if (!name.startsWith("call_")) return 0L
        return name.removePrefix("call_").substringBefore('.')
            .toLongOrNull()?.takeIf { it > 0L } ?: 0L
    }

    /** Offset of [createdAt] inside a recording started at [recordingStartedAt];
     *  -1 when unknown or the mark predates the recording. */
    fun recordingOffsetFor(createdAt: Long, recordingStartedAt: Long): Long =
        if (createdAt > 0L && recordingStartedAt > 0L &&
            createdAt >= recordingStartedAt
        ) {
            (createdAt - recordingStartedAt) / 1000L
        } else {
            -1L
        }

    // ---- Storage ---------------------------------------------------------------

    private fun save(context: Context, key: String, value: String) {
        // commit(), not apply(): a mark/note is written mid-call and the
        // process can be killed before an async write lands.
        try {
            prefs(context).edit().putString(key, value).commit()
        } catch (t: Throwable) {
            // Losing a mark must never break the call UI.
        }
    }

    private fun loadMarks(context: Context): List<Mark> = try {
        decodeMarks(prefs(context).getString(KEY_MARKS, null))
    } catch (t: Throwable) {
        emptyList()
    }

    private fun loadNotes(context: Context): List<TimedNote> = try {
        decodeNotes(prefs(context).getString(KEY_NOTES, null))
    } catch (t: Throwable) {
        emptyList()
    }

    private fun loadRecordings(context: Context): List<Recording> = try {
        decodeRecordings(prefs(context).getString(KEY_RECORDINGS, null))
    } catch (t: Throwable) {
        emptyList()
    }

    // ---- JSON codec (pure) -----------------------------------------------------

    fun encodeMarks(marks: List<Mark>): String = encodeObjects(
        marks.map { mark ->
            listOf(
                "id" to mark.id,
                "number" to mark.number,
                "callStart" to mark.callStart,
                "offsetSec" to mark.offsetSec,
                "createdAt" to mark.createdAt,
                "label" to mark.label,
                "recordingPath" to mark.recordingPath,
                "recordingOffsetSec" to mark.recordingOffsetSec
            )
        }
    )

    fun decodeMarks(raw: String?): List<Mark> = decodeObjects(raw).map { fields ->
        Mark(
            id = fields.str("id"),
            number = fields.str("number"),
            callStart = fields.long("callStart"),
            offsetSec = fields.long("offsetSec"),
            createdAt = fields.long("createdAt"),
            label = fields.str("label"),
            recordingPath = fields.str("recordingPath"),
            recordingOffsetSec = fields.longOr("recordingOffsetSec", -1L)
        )
    }.filter { it.id.isNotEmpty() }

    fun encodeNotes(notes: List<TimedNote>): String = encodeObjects(
        notes.map { note ->
            listOf(
                "id" to note.id,
                "number" to note.number,
                "callStart" to note.callStart,
                "offsetSec" to note.offsetSec,
                "createdAt" to note.createdAt,
                "text" to note.text,
                "simLabel" to note.simLabel,
                "durationSoFarSec" to note.durationSoFarSec,
                "recordingOffsetSec" to note.recordingOffsetSec
            )
        }
    )

    fun decodeNotes(raw: String?): List<TimedNote> = decodeObjects(raw).map { fields ->
        TimedNote(
            id = fields.str("id"),
            number = fields.str("number"),
            callStart = fields.long("callStart"),
            offsetSec = fields.long("offsetSec"),
            createdAt = fields.long("createdAt"),
            text = fields.str("text"),
            simLabel = fields.str("simLabel"),
            durationSoFarSec = fields.long("durationSoFarSec"),
            recordingOffsetSec = fields.longOr("recordingOffsetSec", -1L)
        )
    }.filter { it.id.isNotEmpty() }

    private fun encodeRecordings(recordings: List<Recording>): String = encodeObjects(
        recordings.map { recording ->
            listOf(
                "number" to recording.number,
                "callStart" to recording.callStart,
                "path" to recording.path,
                "updatedAt" to recording.updatedAt
            )
        }
    )

    private fun decodeRecordings(raw: String?): List<Recording> =
        decodeObjects(raw).map { fields ->
            Recording(
                number = fields.str("number"),
                callStart = fields.long("callStart"),
                path = fields.str("path"),
                updatedAt = fields.long("updatedAt")
            )
        }.filter { it.path.isNotEmpty() }

    private fun Map<String, Any>.str(key: String): String =
        (this[key] as? String) ?: ""

    private fun Map<String, Any>.long(key: String): Long =
        (this[key] as? Long) ?: (this[key] as? String)?.toLongOrNull() ?: 0L

    private fun Map<String, Any>.longOr(key: String, fallback: Long): Long =
        (this[key] as? Long) ?: (this[key] as? String)?.toLongOrNull() ?: fallback

    private fun encodeObjects(objects: List<List<Pair<String, Any>>>): String =
        buildString {
            append('[')
            objects.forEachIndexed { index, fields ->
                if (index > 0) append(',')
                append('{')
                fields.forEachIndexed { fieldIndex, (key, value) ->
                    if (fieldIndex > 0) append(',')
                    appendJsonString(key)
                    append(':')
                    when (value) {
                        is Long -> append(value)
                        is Int -> append(value)
                        is Boolean -> append(value)
                        else -> appendJsonString(value.toString())
                    }
                }
                append('}')
            }
            append(']')
        }

    private fun StringBuilder.appendJsonString(value: String) {
        append('"')
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                else -> if (c < ' ') {
                    append("\\u")
                    append(c.code.toString(16).padStart(4, '0'))
                } else {
                    append(c)
                }
            }
        }
        append('"')
    }

    /**
     * Parse a JSON array of flat objects (string / number / boolean / null
     * values). Anything malformed reads as empty; a single malformed object
     * is skipped rather than losing the whole list.
     */
    private fun decodeObjects(raw: String?): List<Map<String, Any>> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val parser = JsonParser(raw)
            val out = parser.parseObjectArray()
            parser.skipWhitespace()
            if (parser.atEnd()) out else emptyList()
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private class JsonParser(private val text: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        private fun peek(): Char {
            skipWhitespace()
            if (pos >= text.length) throw IllegalArgumentException("unexpected end")
            return text[pos]
        }

        private fun expect(c: Char) {
            if (peek() != c) throw IllegalArgumentException("expected $c at $pos")
            pos++
        }

        fun parseObjectArray(): List<Map<String, Any>> {
            val out = ArrayList<Map<String, Any>>()
            expect('[')
            if (peek() == ']') {
                pos++
                return out
            }
            while (true) {
                out.add(parseObject())
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return out
                    }
                    else -> throw IllegalArgumentException("expected , or ] at $pos")
                }
            }
        }

        private fun parseObject(): Map<String, Any> {
            val out = LinkedHashMap<String, Any>()
            expect('{')
            if (peek() == '}') {
                pos++
                return out
            }
            while (true) {
                val key = parseString()
                expect(':')
                val value = parseValue()
                if (value != null) out[key] = value
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return out
                    }
                    else -> throw IllegalArgumentException("expected , or } at $pos")
                }
            }
        }

        private fun parseValue(): Any? = when (peek()) {
            '"' -> parseString()
            't' -> {
                expectLiteral("true"); true
            }
            'f' -> {
                expectLiteral("false"); false
            }
            'n' -> {
                expectLiteral("null"); null
            }
            else -> parseNumber()
        }

        private fun expectLiteral(literal: String) {
            skipWhitespace()
            if (!text.startsWith(literal, pos)) {
                throw IllegalArgumentException("bad literal at $pos")
            }
            pos += literal.length
        }

        private fun parseNumber(): Long {
            skipWhitespace()
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            while (pos < text.length &&
                (text[pos].isDigit() || text[pos] == '.' ||
                    text[pos] == 'e' || text[pos] == 'E' ||
                    text[pos] == '+' || text[pos] == '-')
            ) {
                pos++
            }
            if (start == pos) throw IllegalArgumentException("bad value at $pos")
            val token = text.substring(start, pos)
            return token.toLongOrNull()
                ?: token.toDoubleOrNull()?.toLong()
                ?: throw IllegalArgumentException("bad number $token")
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < text.length) {
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= text.length) break
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) {
                                    throw IllegalArgumentException("bad \\u escape")
                                }
                                val hex = text.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("bad escape \\$esc")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("unterminated string")
        }
    }
}
