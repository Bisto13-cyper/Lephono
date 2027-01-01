package com.lephono.bisto.core

/**
 * Pure logic for note templates (#30, 1.9.28).
 *
 * A template is a title + body with two kinds of structure:
 *  - placeholders `{{field}}` — named slots the user fills (or, in
 *    the post-call flow, the slot the just-written text goes into);
 *  - sections — lines starting with `## `, under which text can be
 *    appended without disturbing the rest of the template.
 *
 * [placementTargets] enumerates exactly where a piece of written
 * text can go — the title, each placeholder, under each section, or
 * the end of the note — and [applyPlacement] performs that one
 * placement and nothing else. That exactness is the point of the
 * post-call flow: the user chooses the template AND the destination
 * inside it, and the text lands there verbatim.
 *
 * Well-known placeholders (contact, number, date, time) are filled
 * from context by the caller via [fillKnown]; every other placeholder
 * is a user field. Unfilled placeholders are removed (with their
 * line's leftover spacing trimmed) when a note is created normally,
 * never left as raw `{{…}}` in a saved note.
 */
object NoteTemplatesCore {

    data class Template(
        val id: String,
        val name: String,
        val titleTemplate: String,
        val bodyTemplate: String,
        val builtin: Boolean = false
    )

    /** Placeholders the app can fill itself; not user fields. */
    val KNOWN_FIELDS = setOf("contact", "number", "date", "time")

    private val PLACEHOLDER = Regex("\\{\\{\\s*([^{}]+?)\\s*\\}\\}")

    /** All placeholder names in title+body, first-appearance order. */
    fun placeholders(template: Template): List<String> {
        val seen = LinkedHashSet<String>()
        for (text in listOf(template.titleTemplate, template.bodyTemplate)) {
            for (match in PLACEHOLDER.findAll(text)) {
                seen.add(match.groupValues[1].trim())
            }
        }
        return seen.toList()
    }

    /** Placeholders the user fills in (known ones excluded). */
    fun userFields(template: Template): List<String> =
        placeholders(template).filter { it.lowercase() !in KNOWN_FIELDS }

    /** Section headings (`## Name`) in body order. */
    fun sections(template: Template): List<String> =
        template.bodyTemplate.lines()
            .map { it.trim() }
            .filter { it.startsWith("## ") }
            .map { it.removePrefix("## ").trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    /** Exactly where written text can be placed inside a template. */
    sealed interface Target {
        /** Replace/append into the note title. */
        data object Title : Target

        /** Into placeholder [field] (title or body, wherever it is). */
        data class Placeholder(val field: String) : Target

        /** Appended as a new line under section [heading]. */
        data class UnderSection(val heading: String) : Target

        /** Appended at the very end of the body. */
        data object EndOfNote : Target
    }

    /**
     * Every placement choice for [template], in reading order:
     * user placeholders first (the usual destination), then sections,
     * then title, then end of note. Known placeholders are excluded —
     * they are filled from context, not written into.
     */
    fun placementTargets(template: Template): List<Target> {
        val targets = ArrayList<Target>()
        userFields(template).forEach { targets.add(Target.Placeholder(it)) }
        sections(template).forEach { targets.add(Target.UnderSection(it)) }
        targets.add(Target.Title)
        targets.add(Target.EndOfNote)
        return targets
    }

    data class FilledNote(val title: String, val body: String)

    /**
     * Fill known placeholders from [values] (keys: contact, number,
     * date, time; missing = blank). User placeholders stay intact.
     */
    fun fillKnown(template: Template, values: Map<String, String>): Template {
        fun fill(text: String): String = PLACEHOLDER.replace(text) { match ->
            val field = match.groupValues[1].trim()
            if (field.lowercase() in KNOWN_FIELDS) {
                values[field.lowercase()] ?: ""
            } else {
                match.value
            }
        }
        return template.copy(
            titleTemplate = fill(template.titleTemplate),
            bodyTemplate = fill(template.bodyTemplate)
        )
    }

    /**
     * Create a note from [template] normally: known placeholders from
     * [knownValues], user fields from [fieldValues] (missing = blank,
     * placeholder removed). Section headings stay — they are the
     * note's structure.
     */
    fun instantiate(
        template: Template,
        knownValues: Map<String, String> = emptyMap(),
        fieldValues: Map<String, String> = emptyMap()
    ): FilledNote {
        val known = fillKnown(template, knownValues)
        fun fill(text: String): String = cleanupLines(
            PLACEHOLDER.replace(text) { match ->
                fieldValues[match.groupValues[1].trim()] ?: ""
            }
        )
        return FilledNote(
            title = fill(known.titleTemplate).trim(),
            body = fill(known.bodyTemplate).trim()
        )
    }

    /**
     * Post-call placement: [text] goes exactly to [target] inside
     * [template] (known placeholders filled from [knownValues] first);
     * every other user placeholder is removed blank. The text is
     * inserted verbatim — never reformatted, never duplicated into a
     * second place.
     */
    fun applyPlacement(
        template: Template,
        target: Target,
        text: String,
        knownValues: Map<String, String> = emptyMap()
    ): FilledNote {
        val known = fillKnown(template, knownValues)
        val cleanText = text.trim()
        var title = known.titleTemplate
        var body = known.bodyTemplate
        when (target) {
            is Target.Placeholder -> {
                val values = mapOf(target.field to cleanText)
                fun fill(t: String): String = PLACEHOLDER.replace(t) { m ->
                    values[m.groupValues[1].trim()] ?: ""
                }
                title = fill(title)
                body = fill(body)
            }
            is Target.UnderSection -> {
                body = removePlaceholders(body)
                body = insertUnderSection(body, target.heading, cleanText)
                title = removePlaceholders(title)
            }
            Target.Title -> {
                title = removePlaceholders(title)
                title = if (title.isBlank()) cleanText
                else title.trim() + " — " + cleanText
                body = removePlaceholders(body)
            }
            Target.EndOfNote -> {
                title = removePlaceholders(title)
                body = removePlaceholders(body).trimEnd()
                body = if (body.isBlank()) cleanText
                else body + "\n\n" + cleanText
            }
        }
        return FilledNote(
            title = cleanupLines(title).trim(),
            body = cleanupLines(body).trim()
        )
    }

    private fun removePlaceholders(text: String): String =
        PLACEHOLDER.replace(text, "")

    /**
     * Insert [text] as its own line directly under the `## heading`
     * line (before whatever the section already holds). A heading
     * that no longer exists (template edited mid-flow) falls back to
     * appending the section + text at the end — the text is never lost.
     */
    fun insertUnderSection(body: String, heading: String, text: String): String {
        val lines = body.lines().toMutableList()
        val index = lines.indexOfFirst {
            it.trim() == "## $heading" ||
                (it.trim().startsWith("## ") &&
                    it.trim().removePrefix("## ").trim() == heading)
        }
        if (index < 0) {
            val base = body.trimEnd()
            return (if (base.isBlank()) "" else base + "\n\n") +
                "## $heading\n" + text
        }
        lines.add(index + 1, text)
        return lines.joinToString("\n")
    }

    /**
     * Tidy lines left behind by removed placeholders: trailing spaces
     * go, runs of 3+ blank lines collapse to one blank line. Content
     * lines are otherwise untouched.
     */
    fun cleanupLines(text: String): String {
        val out = ArrayList<String>()
        var blankRun = 0
        for (raw in text.lines()) {
            val line = raw.trimEnd()
            if (line.isBlank()) {
                blankRun++
                if (blankRun <= 1 && out.isNotEmpty()) out.add("")
            } else {
                blankRun = 0
                out.add(line)
            }
        }
        while (out.isNotEmpty() && out.last().isBlank()) {
            out.removeAt(out.lastIndex)
        }
        return out.joinToString("\n")
    }
}
