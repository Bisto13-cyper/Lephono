package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.Phones
import java.util.Base64

/**
 * Message groups (Batch 3, spec §4.2): conversation grouping that belongs
 * to Messages only. This is a separate model and store from Contact
 * Groups ([GroupsRepo] / [GroupPrefs]) — hiding, renaming or deleting a
 * contact group never touches a message group, and vice versa.
 *
 * Membership is by normalised conversation address, so a thread can join
 * a message group whether or not its number is a saved contact.
 *
 * One-time migration: before Batch 3 the Messages Groups tab reused the
 * Lephono contact groups. [seedIfNeeded] copies those groups (title +
 * member numbers) into this store exactly once, so nothing the user saw
 * disappears; after that the two systems evolve independently.
 */
data class MessageGroup(
    val id: Long,
    val title: String,
    /** Normalised addresses (see [Phones.normalize]). */
    val addresses: Set<String> = emptySet(),
    /** Card background colour (ARGB); 0 = theme default. */
    val backgroundColorArgb: Int = 0,
    /** Card background image (app-private file:// URI); "" = none. */
    val backgroundImage: String = ""
) {
    fun contains(address: String): Boolean {
        val norm = Phones.normalize(address)
        if (norm.isEmpty()) return false
        if (norm in addresses) return true
        val tail = Phones.tail(norm)
        return tail.length >= 7 &&
            addresses.any { Phones.tail(it) == tail }
    }
}

/** Pure codec so the store format is unit-testable without Android. */
object MessageGroupCodec {

    // One group per line:
    //   id \t base64(title) \t base64(address),… [\t colorArgb \t base64(image)]
    // The background fields were added in 1.9.14; lines written before that
    // have only the first three fields and decode with defaults, so no
    // migration step is needed. Base64 keeps titles/addresses intact.
    private val encoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder: Base64.Decoder = Base64.getUrlDecoder()

    private fun enc(s: String): String =
        encoder.encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun dec(s: String): String? = try {
        String(decoder.decode(s), Charsets.UTF_8)
    } catch (t: Throwable) {
        null
    }

    fun encode(groups: List<MessageGroup>): String = groups.joinToString("\n") { g ->
        listOf(
            g.id.toString(),
            enc(g.title),
            g.addresses.sorted().joinToString(",") { enc(it) },
            g.backgroundColorArgb.toString(),
            enc(g.backgroundImage)
        ).joinToString("\t")
    }

    fun decode(text: String): List<MessageGroup> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<MessageGroup>()
        for (line in text.split("\n")) {
            if (line.isBlank()) continue
            val parts = line.split("\t")
            if (parts.size < 2) continue
            val id = parts[0].toLongOrNull() ?: continue
            val title = dec(parts[1]) ?: continue
            val addresses = if (parts.size < 3 || parts[2].isBlank()) {
                emptySet()
            } else {
                parts[2].split(",").mapNotNull { dec(it) }
                    .filter { it.isNotBlank() }.toSet()
            }
            out.add(
                MessageGroup(
                    id = id,
                    title = title,
                    addresses = addresses,
                    backgroundColorArgb = parts.getOrNull(3)?.toIntOrNull() ?: 0,
                    backgroundImage = parts.getOrNull(4)?.let { dec(it) } ?: ""
                )
            )
        }
        return out.sortedBy { it.title.lowercase() }
    }
}

object MessageGroups {

    private const val KEY_GROUPS = "groups_v1"
    private const val KEY_SEEDED = "seeded_from_contact_groups"
    private const val KEY_NEXT_ID = "next_id"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences("lephono_message_groups", Context.MODE_PRIVATE)

    fun all(context: Context): List<MessageGroup> =
        MessageGroupCodec.decode(prefs(context).getString(KEY_GROUPS, "") ?: "")

    fun isSeeded(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SEEDED, false)

    private fun save(context: Context, groups: List<MessageGroup>) {
        prefs(context).edit()
            .putString(KEY_GROUPS, MessageGroupCodec.encode(groups))
            .apply()
    }

    /**
     * Copy the pre-Batch-3 contact-group view of Messages into this store,
     * once. [seed] is (title, member addresses) per old group. Returns
     * true when this call performed the seeding.
     */
    fun seedIfNeeded(
        context: Context,
        seed: List<Pair<String, Set<String>>>
    ): Boolean {
        if (isSeeded(context)) return false
        var nextId = 1L
        val groups = seed.map { (title, addresses) ->
            MessageGroup(
                id = nextId++,
                title = title,
                addresses = addresses.map { Phones.normalize(it) }
                    .filter { it.isNotEmpty() }.toSet()
            )
        }
        prefs(context).edit()
            .putString(KEY_GROUPS, MessageGroupCodec.encode(groups))
            .putBoolean(KEY_SEEDED, true)
            .putLong(KEY_NEXT_ID, nextId)
            .apply()
        return true
    }

    /** Backup restore: restored groups mean the one-time seeding is done. */
    fun markSeeded(context: Context) {
        prefs(context).edit().putBoolean(KEY_SEEDED, true).apply()
    }

    fun create(context: Context, title: String): MessageGroup? {
        val clean = title.trim()
        if (clean.isEmpty()) return null
        val p = prefs(context)
        val id = p.getLong(KEY_NEXT_ID, 1L)
        val group = MessageGroup(id, clean)
        save(context, all(context) + group)
        p.edit().putLong(KEY_NEXT_ID, id + 1).apply()
        return group
    }

    fun rename(context: Context, id: Long, title: String): Boolean {
        val clean = title.trim()
        if (clean.isEmpty()) return false
        val groups = all(context)
        if (groups.none { it.id == id }) return false
        save(context, groups.map { if (it.id == id) it.copy(title = clean) else it })
        return true
    }

    /**
     * Create (id = 0) or replace a whole group in one write: name,
     * background and members together, so the editor never leaves a
     * half-saved group. Member addresses are normalised and de-duplicated
     * (including tail duplicates of the same number in another format).
     * Returns the stored group, or null for a blank name / unknown id.
     */
    fun saveGroup(context: Context, group: MessageGroup): MessageGroup? {
        val clean = group.title.trim()
        if (clean.isEmpty()) return null
        val members = LinkedHashSet<String>()
        val tails = HashSet<String>()
        for (address in group.addresses) {
            val norm = Phones.normalize(address)
            if (norm.isEmpty()) continue
            val tail = Phones.tail(norm)
            if (tail.length >= 7 && !tails.add(tail)) continue
            members.add(norm)
        }
        val stored = group.copy(title = clean, addresses = members)
        val groups = all(context)
        return if (group.id == 0L) {
            val p = prefs(context)
            val id = p.getLong(KEY_NEXT_ID, 1L)
            val created = stored.copy(id = id)
            save(context, groups + created)
            p.edit().putLong(KEY_NEXT_ID, id + 1).apply()
            created
        } else {
            if (groups.none { it.id == group.id }) return null
            save(context, groups.map { if (it.id == group.id) stored else it })
            stored
        }
    }

    fun delete(context: Context, id: Long) {
        save(context, all(context).filter { it.id != id })
    }

    /** Add/remove a conversation [address] (any format) in group [id]. */
    fun setMember(context: Context, id: Long, address: String, member: Boolean) {
        val norm = Phones.normalize(address)
        if (norm.isEmpty()) return
        save(
            context,
            all(context).map { g ->
                if (g.id != id) g
                else g.copy(
                    addresses = if (member) g.addresses + norm
                    else g.addresses.filter {
                        it != norm && Phones.tail(it) != Phones.tail(norm)
                    }.toSet()
                )
            }
        )
    }
}
