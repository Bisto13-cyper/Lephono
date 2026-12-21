package com.lephono.bisto.core

/** One USSD attempt: what was sent, on which SIM, when, and how it ended. */
data class UssdHistoryEntry(
    val code: String,
    /** Subscription id, -1 = Auto/default line. */
    val subId: Int,
    val simLabel: String,
    val timeMillis: Long,
    /** Short human outcome (carrier reply excerpt or failure kind). */
    val result: String
)

/** Pure line codec for [UssdHistoryEntry] so it is unit-testable. */
object UssdHistoryCodec {
    const val MAX_ENTRIES = 50

    fun encode(entries: List<UssdHistoryEntry>): String =
        entries.take(MAX_ENTRIES).joinToString("\n") { e ->
            listOf(
                e.timeMillis.toString(), e.subId.toString(),
                clean(e.code), clean(e.simLabel), clean(e.result)
            ).joinToString("\t")
        }

    fun decode(raw: String?): List<UssdHistoryEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val parts = line.split("\t")
            if (parts.size < 5) return@mapNotNull null
            UssdHistoryEntry(
                code = parts[2],
                subId = parts[1].toIntOrNull() ?: -1,
                simLabel = parts[3],
                timeMillis = parts[0].toLongOrNull() ?: return@mapNotNull null,
                result = parts.drop(4).joinToString(" ")
            )
        }.sortedByDescending { it.timeMillis }.take(MAX_ENTRIES)
    }

    fun prepend(
        existing: List<UssdHistoryEntry>, entry: UssdHistoryEntry
    ): List<UssdHistoryEntry> = (listOf(entry) + existing).take(MAX_ENTRIES)

    private fun clean(s: String): String =
        s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim().take(300)
}
