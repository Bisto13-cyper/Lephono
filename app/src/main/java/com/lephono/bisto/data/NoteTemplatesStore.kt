package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.R
import com.lephono.bisto.core.NoteTemplatesCore
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Note templates (#30, 1.9.28): built-ins (localized, from string
 * resources, never stored) + the owner's own templates (persisted).
 * Built-ins cannot be edited or deleted; "duplicate" a built-in to
 * make an editable copy. User templates use the same
 * `{{field}}` / `## Section` structure as built-ins
 * ([NoteTemplatesCore]).
 *
 * Backup/wipe: [exportJson]/[importJson] carry user templates only
 * (built-ins ship with the app); the Memory wipe clears the prefs
 * file wholesale.
 */
object NoteTemplatesStore {

    private const val PREFS = "lephono_note_templates"
    private const val KEY_TEMPLATES = "templates"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Built-in templates, localized at read time. */
    fun builtins(context: Context): List<NoteTemplatesCore.Template> = listOf(
        builtin(
            context, "builtin-call",
            R.string.i28e_tpl_call_name,
            R.string.i28e_tpl_call_title,
            R.string.i28e_tpl_call_body
        ),
        builtin(
            context, "builtin-meeting",
            R.string.i28e_tpl_meeting_name,
            R.string.i28e_tpl_meeting_title,
            R.string.i28e_tpl_meeting_body
        ),
        builtin(
            context, "builtin-idea",
            R.string.i28e_tpl_idea_name,
            R.string.i28e_tpl_idea_title,
            R.string.i28e_tpl_idea_body
        ),
        builtin(
            context, "builtin-shopping",
            R.string.i28e_tpl_shopping_name,
            R.string.i28e_tpl_shopping_title,
            R.string.i28e_tpl_shopping_body
        ),
        builtin(
            context, "builtin-daily",
            R.string.i28e_tpl_daily_name,
            R.string.i28e_tpl_daily_title,
            R.string.i28e_tpl_daily_body
        )
    )

    private fun builtin(
        context: Context,
        id: String,
        nameRes: Int,
        titleRes: Int,
        bodyRes: Int
    ): NoteTemplatesCore.Template = NoteTemplatesCore.Template(
        id = id,
        name = context.getString(nameRes),
        titleTemplate = context.getString(titleRes),
        bodyTemplate = context.getString(bodyRes),
        builtin = true
    )

    fun userTemplates(context: Context): List<NoteTemplatesCore.Template> =
        decode(prefs(context).getString(KEY_TEMPLATES, null))
            .sortedBy { it.name.lowercase() }

    /** Built-ins first, then the owner's templates A–Z. */
    fun all(context: Context): List<NoteTemplatesCore.Template> =
        builtins(context) + userTemplates(context)

    private fun store(
        context: Context,
        templates: List<NoteTemplatesCore.Template>
    ) {
        prefs(context).edit()
            .putString(KEY_TEMPLATES, encode(templates))
            .apply()
    }

    /** Create or update a user template. Built-ins are refused. */
    fun upsert(
        context: Context,
        template: NoteTemplatesCore.Template
    ): NoteTemplatesCore.Template? {
        if (template.builtin || template.name.isBlank()) return null
        val saved = template.copy(
            id = template.id.ifBlank { UUID.randomUUID().toString() },
            name = template.name.trim(),
            builtin = false
        )
        val existing = userTemplates(context)
        store(
            context,
            if (existing.any { it.id == saved.id }) {
                existing.map { if (it.id == saved.id) saved else it }
            } else {
                existing + saved
            }
        )
        return saved
    }

    /** Delete a user template; built-ins and unknown ids are no-ops. */
    fun delete(context: Context, id: String) {
        store(context, userTemplates(context).filter { it.id != id })
    }

    // ---- Backup codec (coordinator wires into Backup.kt) ---------------

    fun exportJson(context: Context): String =
        encode(userTemplates(context))

    fun importJson(context: Context, raw: String): Int {
        val templates = decode(raw).filter { !it.builtin }
        store(context, templates)
        return templates.size
    }

    fun encode(templates: List<NoteTemplatesCore.Template>): String {
        val array = JSONArray()
        for (template in templates) {
            array.put(
                JSONObject()
                    .put("id", template.id)
                    .put("name", template.name)
                    .put("title", template.titleTemplate)
                    .put("body", template.bodyTemplate)
            )
        }
        return array.toString()
    }

    fun decode(raw: String?): List<NoteTemplatesCore.Template> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<NoteTemplatesCore.Template>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val name = o.optString("name")
                if (id.isBlank() || name.isBlank()) continue
                out.add(
                    NoteTemplatesCore.Template(
                        id = id,
                        name = name,
                        titleTemplate = o.optString("title"),
                        bodyTemplate = o.optString("body"),
                        builtin = false
                    )
                )
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }
}
