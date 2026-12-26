package com.lephono.bisto.platform

import android.content.Context
import com.lephono.bisto.core.Phones
import org.json.JSONArray
import org.json.JSONObject

/** What the screening service should do with a call that matches a rule. */
enum class ScreeningAction {
    ALLOW, SILENCE, REJECT;

    companion object {
        fun fromName(name: String?, fallback: ScreeningAction): ScreeningAction =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: fallback
    }
}

/**
 * Every call-screening rule in one immutable value. The settings UI (coordinator-owned)
 * reads [ScreeningPrefs.load], edits a copy and writes it back with [ScreeningPrefs.save];
 * the screening service only ever loads. Defaults are conservative: the owner's own
 * blocklist is truly rejected, everything else rings until the owner opts in.
 */
data class ScreeningConfig(
    /** Master switch. Off means every incoming call is allowed and nothing is logged. */
    val enabled: Boolean = true,
    /** Numbers on the in-app blocklist (data/BlocklistRepo). */
    val blocklistAction: ScreeningAction = ScreeningAction.REJECT,
    /** Withheld / private numbers (no handle, presentation restricted). */
    val privateAction: ScreeningAction = ScreeningAction.ALLOW,
    /** No usable number for another reason (presentation unavailable / unknown). */
    val unknownAction: ScreeningAction = ScreeningAction.ALLOW,
    /** Numbers starting with one of [spamPrefixes] (normalised, e.g. "+1900"). */
    val spamAction: ScreeningAction = ScreeningAction.SILENCE,
    val spamPrefixes: Set<String> = emptySet(),
    /**
     * International numbers outside [homeCountryCode] (e.g. "+20"). Inactive while
     * [homeCountryCode] is blank, whatever [internationalAction] says, so turning the
     * action on without a home code can never block the owner's own country.
     */
    val internationalAction: ScreeningAction = ScreeningAction.ALLOW,
    val homeCountryCode: String = "",
    /** A number that is in contacts always rings (the blocklist still wins). */
    val allowContacts: Boolean = true,
    /**
     * Urgency bypass: if the same number already called within this many minutes, a
     * spam / private / unknown / international verdict is upgraded to ALLOW. The
     * blocklist is never bypassed. 0 disables the bypass.
     */
    val repeatAllowMinutes: Int = 0
)

data class ScreeningLogEntry(
    val timeMillis: Long,
    /** As presented by Telecom; empty for private / unknown callers. */
    val number: String,
    val normalized: String,
    val action: ScreeningAction,
    /** Machine-readable reason: blocklist, private, unknown, spam-prefix, ... */
    val reason: String
)

data class ScreeningDecision(val action: ScreeningAction, val reason: String)

/**
 * Screening preferences + log, in their own SharedPreferences file so this slice does
 * not have to touch core/Settings or the main prefs store. Keys are public constants so
 * the settings screen can also bind individual switches if it prefers.
 */
object ScreeningPrefs {

    const val PREFS_NAME = "lephono_screening"

    const val KEY_ENABLED = "screening_enabled"
    const val KEY_BLOCKLIST_ACTION = "screening_blocklist_action"
    const val KEY_PRIVATE_ACTION = "screening_private_action"
    const val KEY_UNKNOWN_ACTION = "screening_unknown_action"
    const val KEY_SPAM_ACTION = "screening_spam_action"
    const val KEY_SPAM_PREFIXES = "screening_spam_prefixes"
    const val KEY_INTERNATIONAL_ACTION = "screening_international_action"
    const val KEY_HOME_COUNTRY_CODE = "screening_home_country_code"
    const val KEY_ALLOW_CONTACTS = "screening_allow_contacts"
    const val KEY_REPEAT_ALLOW_MINUTES = "screening_repeat_allow_minutes"
    const val KEY_LOG = "screening_log"

    const val MAX_LOG_ENTRIES = 100

    // TelecomManager.PRESENTATION_* values, duplicated as plain ints so the decision
    // logic below stays pure and unit-testable without the Android runtime.
    const val PRESENTATION_ALLOWED = 1
    const val PRESENTATION_RESTRICTED = 2
    const val PRESENTATION_UNKNOWN = 3
    const val PRESENTATION_PAYPHONE = 4
    const val PRESENTATION_UNAVAILABLE = 5

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): ScreeningConfig {
        val p = prefs(context)
        val d = ScreeningConfig()
        return ScreeningConfig(
            enabled = p.getBoolean(KEY_ENABLED, d.enabled),
            blocklistAction = ScreeningAction.fromName(
                p.getString(KEY_BLOCKLIST_ACTION, null), d.blocklistAction
            ),
            privateAction = ScreeningAction.fromName(
                p.getString(KEY_PRIVATE_ACTION, null), d.privateAction
            ),
            unknownAction = ScreeningAction.fromName(
                p.getString(KEY_UNKNOWN_ACTION, null), d.unknownAction
            ),
            spamAction = ScreeningAction.fromName(
                p.getString(KEY_SPAM_ACTION, null), d.spamAction
            ),
            spamPrefixes = (p.getStringSet(KEY_SPAM_PREFIXES, emptySet()) ?: emptySet())
                .map { normalizePrefix(it) }.filter { it.isNotEmpty() }.toSet(),
            internationalAction = ScreeningAction.fromName(
                p.getString(KEY_INTERNATIONAL_ACTION, null), d.internationalAction
            ),
            homeCountryCode = normalizePrefix(p.getString(KEY_HOME_COUNTRY_CODE, "") ?: ""),
            allowContacts = p.getBoolean(KEY_ALLOW_CONTACTS, d.allowContacts),
            repeatAllowMinutes = p.getInt(KEY_REPEAT_ALLOW_MINUTES, d.repeatAllowMinutes)
                .coerceIn(0, 24 * 60)
        )
    }

    fun save(context: Context, config: ScreeningConfig) {
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putString(KEY_BLOCKLIST_ACTION, config.blocklistAction.name)
            .putString(KEY_PRIVATE_ACTION, config.privateAction.name)
            .putString(KEY_UNKNOWN_ACTION, config.unknownAction.name)
            .putString(KEY_SPAM_ACTION, config.spamAction.name)
            .putStringSet(
                KEY_SPAM_PREFIXES,
                config.spamPrefixes.map { normalizePrefix(it) }.filter { it.isNotEmpty() }.toSet()
            )
            .putString(KEY_INTERNATIONAL_ACTION, config.internationalAction.name)
            .putString(KEY_HOME_COUNTRY_CODE, normalizePrefix(config.homeCountryCode))
            .putBoolean(KEY_ALLOW_CONTACTS, config.allowContacts)
            .putInt(KEY_REPEAT_ALLOW_MINUTES, config.repeatAllowMinutes.coerceIn(0, 24 * 60))
            .apply()
    }

    /** "+1 900" -> "+1900"; "0900" stays "0900" (matched against digits as well). */
    fun normalizePrefix(raw: String): String {
        val t = raw.trim()
        val d = Phones.digits(t)
        if (d.isEmpty()) return ""
        return if (t.startsWith("+")) "+$d" else d
    }

    // ---- Screening log -----------------------------------------------------

    /** Newest first. Never throws: a corrupt log reads as empty. */
    fun log(context: Context): List<ScreeningLogEntry> {
        val raw = try {
            prefs(context).getString(KEY_LOG, null)
        } catch (t: Throwable) {
            null
        } ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<ScreeningLogEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    ScreeningLogEntry(
                        timeMillis = o.optLong("t"),
                        number = o.optString("n"),
                        normalized = o.optString("nn"),
                        action = ScreeningAction.fromName(o.optString("a"), ScreeningAction.ALLOW),
                        reason = o.optString("r")
                    )
                )
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }

    fun appendLog(context: Context, entry: ScreeningLogEntry) {
        try {
            val entries = (listOf(entry) + log(context)).take(MAX_LOG_ENTRIES)
            val arr = JSONArray()
            for (e in entries) {
                arr.put(
                    JSONObject()
                        .put("t", e.timeMillis)
                        .put("n", e.number)
                        .put("nn", e.normalized)
                        .put("a", e.action.name)
                        .put("r", e.reason)
                )
            }
            // commit(), not apply(): the screening service process may be killed as
            // soon as it answers Telecom, and the log is the only trace of a block.
            prefs(context).edit().putString(KEY_LOG, arr.toString()).commit()
        } catch (t: Throwable) {
            // Logging must never break answering the call.
        }
    }

    /** Backup v6 restore: merge log entries, newest first, capped. */
    fun restoreLog(context: Context, entries: List<ScreeningLogEntry>): Int {
        val existing = log(context)
        val added = entries.filter { it !in existing }
        if (added.isEmpty()) return 0
        val merged = (existing + added)
            .distinct()
            .sortedByDescending { it.timeMillis }
            .take(MAX_LOG_ENTRIES)
        val arr = JSONArray()
        for (e in merged) {
            arr.put(
                JSONObject()
                    .put("t", e.timeMillis).put("n", e.number)
                    .put("nn", e.normalized).put("a", e.action.name)
                    .put("r", e.reason)
            )
        }
        prefs(context).edit().putString(KEY_LOG, arr.toString()).apply()
        return added.size
    }

    fun clearLog(context: Context) {
        try {
            prefs(context).edit().remove(KEY_LOG).apply()
        } catch (t: Throwable) {
        }
    }

    // ---- Decision logic (pure) ----------------------------------------------

    /**
     * Blocklist entries are stored normalised (Phones.normalize). A caller matches on
     * exact normalised equality, or when one side is a >=9-digit suffix of the other
     * (national vs international form of the same number). Shorter suffixes are not
     * trusted: sharing the last 7 digits is not the same subscriber.
     */
    fun matchesBlocked(normalized: String, blocked: Set<String>): Boolean {
        if (normalized.isEmpty() || blocked.isEmpty()) return false
        if (blocked.contains(normalized)) return true
        val digits = Phones.digits(normalized)
        if (digits.length < 9) return false
        return blocked.any { entry ->
            val e = Phones.digits(entry)
            e.length >= 9 && (digits.endsWith(e) || e.endsWith(digits))
        }
    }

    fun matchesSpamPrefix(normalized: String, prefixes: Set<String>): Boolean {
        if (normalized.isEmpty() || prefixes.isEmpty()) return false
        val digits = Phones.digits(normalized)
        return prefixes.any { prefix ->
            val p = normalizePrefix(prefix)
            p.isNotEmpty() && (normalized.startsWith(p) || digits.startsWith(Phones.digits(p)))
        }
    }

    fun isPrivate(rawNumber: String?, presentation: Int): Boolean =
        presentation == PRESENTATION_RESTRICTED ||
            (rawNumber.isNullOrBlank() && presentation != PRESENTATION_ALLOWED &&
                presentation != PRESENTATION_PAYPHONE)

    /**
     * The whole rule set, in priority order. [rawNumber] may be null/blank (private
     * callers); [recentCallers] holds normalised numbers seen inside the repeat window.
     * Emergency numbers are filtered out by the caller before this is consulted.
     */
    fun decide(
        config: ScreeningConfig,
        rawNumber: String?,
        presentation: Int,
        blocked: Set<String>,
        isContact: Boolean,
        recentCallers: Set<String> = emptySet()
    ): ScreeningDecision {
        if (!config.enabled) return ScreeningDecision(ScreeningAction.ALLOW, "screening-off")

        val raw = rawNumber?.trim().orEmpty()
        val normalized = if (raw.isEmpty()) "" else Phones.normalize(raw)
        val hasNumber = normalized.isNotEmpty() && Phones.digits(normalized).isNotEmpty()

        // 1. The owner's explicit blocklist wins over everything, contacts included.
        if (hasNumber && matchesBlocked(normalized, blocked)) {
            return ScreeningDecision(config.blocklistAction, "blocklist")
        }
        // 2. Known people ring.
        if (config.allowContacts && isContact && hasNumber) {
            return ScreeningDecision(ScreeningAction.ALLOW, "contact")
        }

        val verdict = when {
            !hasNumber && presentation == PRESENTATION_RESTRICTED ->
                ScreeningDecision(config.privateAction, "private")
            !hasNumber && isPrivate(raw, presentation) ->
                // No handle at all: carriers report this as restricted or unavailable
                // depending on the network, so treat a missing handle as private
                // unless the presentation says the number simply was not available.
                if (presentation == PRESENTATION_UNAVAILABLE ||
                    presentation == PRESENTATION_UNKNOWN
                ) {
                    ScreeningDecision(config.unknownAction, "unknown")
                } else {
                    ScreeningDecision(config.privateAction, "private")
                }
            !hasNumber -> ScreeningDecision(config.unknownAction, "unknown")
            matchesSpamPrefix(normalized, config.spamPrefixes) ->
                ScreeningDecision(config.spamAction, "spam-prefix")
            config.homeCountryCode.isNotEmpty() &&
                normalized.startsWith("+") &&
                !normalized.startsWith(config.homeCountryCode) ->
                ScreeningDecision(config.internationalAction, "international")
            else -> ScreeningDecision(ScreeningAction.ALLOW, "no-rule")
        }

        // 3. Urgency bypass for everything except the blocklist (handled above).
        if (verdict.action != ScreeningAction.ALLOW &&
            config.repeatAllowMinutes > 0 &&
            hasNumber && recentCallers.contains(normalized)
        ) {
            return ScreeningDecision(ScreeningAction.ALLOW, "repeat-caller")
        }
        return verdict
    }
}
