package com.lephono.bisto.core

/**
 * Item 3 (1.9.26): per-contact Timeline pure logic.
 *
 * One chronological (newest first) stream per contact profile, merged
 * from the real sources only — call log, SMS, recorded contact edits,
 * associated notes and associated reminders. Nothing here fabricates
 * an event: every [Event] is built by the data layer from a row that
 * exists, and [merge] only orders, de-duplicates and filters them.
 *
 * Edit history is recorded going forward from this version (see
 * [EditRecord] / [diffFields]); contacts edited before it have no
 * prior history and the UI says so instead of inventing one.
 */
object ContactTimeline {

    enum class Kind { CALL, MESSAGE, EDIT, NOTE, REMINDER }

    enum class Filter { ALL, CALLS, MESSAGES, EDITS, NOTES, REMINDERS }

    /**
     * One timeline row. [id] is a stable identity from the source
     * (call-log id, SMS id, note id, reminder owner+id, edit
     * timestamp+field) so refreshing or reopening can never duplicate
     * a row: [merge] de-duplicates on (kind, id).
     *
     * [title]/[body] are display text prepared by the data layer
     * (direction/type wording is resolved to a string resource by the
     * UI via [detail], e.g. "incoming"/"missed"/"sms_out").
     * [targetId] is what a tap opens: thread id for messages (with
     * [messageId] to highlight), note id for notes, reminder id for
     * reminders, call-log id for calls.
     */
    data class Event(
        val kind: Kind,
        val id: String,
        val atMillis: Long,
        val detail: String = "",
        val title: String = "",
        val body: String = "",
        val durationSec: Long = 0L,
        val targetId: String = "",
        val messageId: Long = -1L,
        val address: String = ""
    )

    fun filterKind(filter: Filter): Kind? = when (filter) {
        Filter.ALL -> null
        Filter.CALLS -> Kind.CALL
        Filter.MESSAGES -> Kind.MESSAGE
        Filter.EDITS -> Kind.EDIT
        Filter.NOTES -> Kind.NOTE
        Filter.REMINDERS -> Kind.REMINDER
    }

    /**
     * Merge the per-source lists into one newest-first stream.
     * Duplicates (same kind + stable id, e.g. the same row arriving
     * from a refresh and the first load) collapse to the first copy.
     * Ties break by kind then id so the order is deterministic and
     * identical on every reopen. Undated rows (atMillis <= 0, e.g. a
     * provider note with no date) sort last, never first.
     */
    fun merge(sources: List<List<Event>>): List<Event> {
        val seen = HashSet<Pair<Kind, String>>()
        val out = ArrayList<Event>()
        for (source in sources) {
            for (event in source) {
                if (event.id.isBlank()) continue
                if (seen.add(event.kind to event.id)) out.add(event)
            }
        }
        return out.sortedWith(
            compareByDescending<Event> { if (it.atMillis > 0) it.atMillis else Long.MIN_VALUE }
                .thenBy { it.kind.ordinal }
                .thenBy { it.id }
        )
    }

    fun applyFilter(events: List<Event>, filter: Filter): List<Event> {
        val kind = filterKind(filter) ?: return events
        return events.filter { it.kind == kind }
    }

    /** Per-filter counts for the filter chips (All = total). */
    fun counts(events: List<Event>): Map<Filter, Int> {
        val out = LinkedHashMap<Filter, Int>()
        for (filter in Filter.entries) {
            out[filter] = applyFilter(events, filter).size
        }
        return out
    }

    // ---- Contact edit history (recorded going forward) ----

    /**
     * One recorded field change: when, which field (stable key, the
     * UI localises it), and the old/new display values where feasible
     * (blank = was unset / cleared). A contact creation is one record
     * with field [FIELD_CREATED].
     */
    data class EditRecord(
        val atMillis: Long,
        val field: String,
        val oldValue: String = "",
        val newValue: String = ""
    )

    const val FIELD_CREATED = "created"

    /** Kept per contact; older records are pruned first. */
    const val MAX_EDIT_RECORDS = 200

    /** Display values are capped so one huge note cannot bloat the store. */
    const val MAX_VALUE_CHARS = 200

    private fun cap(value: String): String {
        val clean = value.trim()
        return if (clean.length <= MAX_VALUE_CHARS) clean
        else clean.take(MAX_VALUE_CHARS) + "…"
    }

    /**
     * Diff comparable (field, value) pairs from before/after a save.
     * Only fields whose trimmed value actually changed produce a
     * record; a save that changes nothing records nothing.
     */
    fun diffFields(
        before: List<Pair<String, String>>,
        after: List<Pair<String, String>>,
        atMillis: Long
    ): List<EditRecord> {
        val oldByField = before.toMap()
        val out = ArrayList<EditRecord>()
        for ((field, newValue) in after) {
            val oldValue = oldByField[field] ?: ""
            if (oldValue.trim() != newValue.trim()) {
                out.add(
                    EditRecord(
                        atMillis = atMillis,
                        field = field,
                        oldValue = cap(oldValue),
                        newValue = cap(newValue)
                    )
                )
            }
        }
        return out
    }

    fun createdRecord(atMillis: Long, summary: String): EditRecord =
        EditRecord(atMillis, FIELD_CREATED, "", cap(summary))

    /**
     * Append [added] to [existing], de-duplicated (same timestamp +
     * field + values, so a retried save cannot double-record) and
     * pruned to the newest [MAX_EDIT_RECORDS]. Stored oldest first.
     */
    fun appendRecords(
        existing: List<EditRecord>,
        added: List<EditRecord>
    ): List<EditRecord> {
        if (added.isEmpty()) return prune(existing)
        val seen = existing.map {
            listOf(it.atMillis, it.field, it.oldValue, it.newValue)
        }.toMutableSet()
        val out = ArrayList(existing)
        for (record in added) {
            val key = listOf(
                record.atMillis, record.field, record.oldValue, record.newValue
            )
            if (seen.add(key)) out.add(record)
        }
        return prune(out)
    }

    fun prune(records: List<EditRecord>): List<EditRecord> =
        records.sortedBy { it.atMillis }.takeLast(MAX_EDIT_RECORDS)

    /** Edit records as timeline events (newest first after [merge]). */
    fun editEvents(records: List<EditRecord>): List<Event> =
        records.mapIndexed { index, record ->
            Event(
                kind = Kind.EDIT,
                // Index keeps two same-millisecond same-field records
                // distinct while staying stable for a stored list.
                id = "edit:${record.atMillis}:${record.field}:$index",
                atMillis = record.atMillis,
                detail = record.field,
                title = record.oldValue,
                body = record.newValue
            )
        }
}
