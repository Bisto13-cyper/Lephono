package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.CallerReputation

/**
 * 1.9.28 item 8 glue: reputation assessments from the owner's own
 * call log + blocklist (core/CallerReputation does the scoring).
 *
 * The call log read is cached for [CACHE_MS] because the incoming-call
 * notification rebuilds on every call-state change and must not query
 * the provider each time; a minute-old history cannot change a label
 * materially. Everything is local — no network, ever.
 */
object ReputationLookup {

    private const val CACHE_MS = 60_000L
    private const val HISTORY_LIMIT = 600

    private var cachedAt = 0L
    private var cachedRows: List<CallRow> = emptyList()
    private var cachedBlocked: Set<String> = emptySet()

    @Synchronized
    private fun history(context: Context): Pair<List<CallRow>, Set<String>> {
        val now = System.currentTimeMillis()
        if (now - cachedAt < CACHE_MS && cachedAt > 0) {
            return cachedRows to cachedBlocked
        }
        val rows = try {
            CallLogRepo(context.applicationContext).load(HISTORY_LIMIT)
        } catch (t: Throwable) {
            emptyList()
        }
        val blocked = try {
            val db = Db(context.applicationContext)
            try {
                BlocklistRepo(db).all()
            } finally {
                try {
                    db.close()
                } catch (t: Throwable) {
                }
            }
        } catch (t: Throwable) {
            emptySet()
        }
        cachedRows = rows
        cachedBlocked = blocked
        cachedAt = now
        return rows to blocked
    }

    /** Drop the cache (e.g. after the owner blocks/unblocks a number). */
    @Synchronized
    fun invalidate() {
        cachedAt = 0L
        cachedRows = emptyList()
        cachedBlocked = emptySet()
    }

    /**
     * Assess [number]. [isContact] comes from the caller's own lookup
     * (snapshot contact name / history row name) — a saved contact is
     * never labelled.
     */
    fun assess(
        context: Context,
        number: String,
        isContact: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): CallerReputation.Assessment {
        if (number.isBlank()) {
            return CallerReputation.assessEvents(
                emptyList(), blocked = false, isContact = isContact,
                nowMillis = nowMillis
            )
        }
        val (rows, blocked) = history(context)
        return CallerReputation.assess(
            number = number,
            rows = rows,
            blocked = BlocklistRepo.matches(number, blocked),
            isContact = isContact,
            nowMillis = nowMillis
        )
    }

    /**
     * Assess many numbers against one history load (history list):
     * returns assessments keyed by the exact input string.
     */
    fun assessAll(
        context: Context,
        numbers: List<String>,
        contactNumbers: Set<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): Map<String, CallerReputation.Assessment> {
        if (numbers.isEmpty()) return emptyMap()
        val (rows, blocked) = history(context)
        return numbers.distinct().associateWith { number ->
            CallerReputation.assess(
                number = number,
                rows = rows,
                blocked = BlocklistRepo.matches(number, blocked),
                isContact = number in contactNumbers,
                nowMillis = nowMillis
            )
        }
    }
}
