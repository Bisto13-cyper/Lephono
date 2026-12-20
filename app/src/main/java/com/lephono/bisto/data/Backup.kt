package com.lephono.bisto.data

import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.Settings
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lephono's own data as one readable JSON file: settings, per-contact customisation and
 * groups. The codes vault is deliberately not here: its key lives in the Keystore and
 * cannot leave the device, so an exported copy would be unreadable everywhere.
 */
object Backup {

    const val HEADER = "Lephono backup. Contains: settings, per-contact colours and ring modes, groups and their members. Does not contain: messages, call history, contact photos, or the codes vault."

    fun export(
        settings: Settings,
        styles: Map<String, ContactStyle>,
        groups: List<Group>,
        membership: Map<Long, Set<String>>
    ): String {
        val root = JSONObject()
        root.put("format", "lephono-backup")
        root.put("version", 1)
        root.put("note", HEADER)
        root.put("exportedAt", System.currentTimeMillis())

        val s = JSONObject()
        s.put("theme", settings.theme)
        s.put("accent", settings.accent)
        s.put("customAccent", settings.customAccent)
        s.put("language", settings.language)
        s.put("density", settings.density)
        s.put("arabicDigits", settings.arabicDigits)
        s.put("showGroups", settings.showGroups)
        s.put("favouritesFirst", settings.favouritesFirst)
        s.put("keepAwake", settings.keepAwake)
        val tabs = JSONObject()
        settings.tabThemes.forEach { (k, v) -> tabs.put(k, v) }
        s.put("tabThemes", tabs)
        root.put("settings", s)

        val styleArray = JSONArray()
        styles.values.forEach { st ->
            styleArray.put(
                JSONObject().apply {
                    put("lookupKey", st.lookupKey)
                    put("colour", st.colour)
                    put("ringMode", st.ringMode)
                    put("lineSubId", st.lineSubId)
                    put("note", st.note)
                }
            )
        }
        root.put("styles", styleArray)

        val groupArray = JSONArray()
        groups.forEach { g ->
            val members = JSONArray()
            membership[g.id]?.forEach { members.put(it) }
            groupArray.put(
                JSONObject().apply {
                    put("title", g.title)
                    put("members", members)
                }
            )
        }
        root.put("groups", groupArray)
        return root.toString(2)
    }

    data class Restored(
        val settings: Settings?,
        val styles: List<ContactStyle>,
        val groups: List<Pair<String, List<String>>>
    )

    fun parse(text: String): Restored {
        return try {
            val root = JSONObject(text)
            if (root.optString("format") != "lephono-backup") {
                Restored(null, emptyList(), emptyList())
            } else {
                val s = root.optJSONObject("settings")
                val settings = s?.let {
                    val tabs = HashMap<String, String>()
                    it.optJSONObject("tabThemes")?.let { t ->
                        for (k in t.keys()) tabs[k] = t.getString(k)
                    }
                    Settings(
                        theme = it.optString("theme", Settings.THEME_DARK),
                        accent = it.optInt("accent", 0),
                        customAccent = it.optInt("customAccent", 0),
                        language = Settings.sanitizedLanguage(
                            it.optString("language", Settings.LANG_SYSTEM)
                        ),
                        density = it.optString("density", "comfortable"),
                        arabicDigits = it.optBoolean("arabicDigits", false),
                        showGroups = it.optBoolean("showGroups", true),
                        favouritesFirst = it.optBoolean("favouritesFirst", true),
                        keepAwake = it.optBoolean("keepAwake", true),
                        tabThemes = tabs
                    )
                }
                val styles = ArrayList<ContactStyle>()
                root.optJSONArray("styles")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        styles.add(
                            ContactStyle(
                                lookupKey = o.optString("lookupKey"),
                                colour = o.optInt("colour", 0),
                                ringMode = o.optInt("ringMode", 0),
                                lineSubId = o.optInt("lineSubId", -1),
                                note = o.optString("note", "")
                            )
                        )
                    }
                }
                val groups = ArrayList<Pair<String, List<String>>>()
                root.optJSONArray("groups")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val members = ArrayList<String>()
                        o.optJSONArray("members")?.let { m ->
                            for (j in 0 until m.length()) members.add(m.getString(j))
                        }
                        groups.add(o.optString("title") to members)
                    }
                }
                Restored(settings, styles, groups)
            }
        } catch (t: Throwable) {
            Restored(null, emptyList(), emptyList())
        }
    }
}
