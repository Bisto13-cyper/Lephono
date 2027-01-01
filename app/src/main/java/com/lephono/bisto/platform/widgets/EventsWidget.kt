package com.lephono.bisto.platform.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import android.view.View
import android.widget.RemoteViews
import com.lephono.bisto.R
import com.lephono.bisto.core.EventsWidgetCore
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.UpcomingEvents
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.ContactsRepo
import com.lephono.bisto.data.RecentActivityLog
import com.lephono.bisto.ui.Format
import java.time.LocalDate
import java.time.ZoneId

/**
 * Events & Reminders widget (1.9.28 item 43).
 *
 * Shows the same merge as Recent > Events ([UpcomingEvents.build]:
 * birthdays + reminders due today or within 7 days, overdue active
 * reminders kept), with today's/overdue reminders first and at most
 * [EventsWidgetCore.MAX_ROWS] rows. Hidden contacts are excluded
 * unless hidden contacts are unlocked, exactly as in the app, so the
 * home screen never leaks what the app is hiding.
 *
 * Refresh honesty: Android updates widgets on the period in
 * widget_events_info.xml (30 minutes, the shortest it honours
 * reliably) and may delay that under battery saving. [refresh]
 * redraws immediately and should be called wherever the other
 * widgets are refreshed and after a reminder/birthday changes.
 * Tapping anywhere opens Lephono on the Recent tab.
 *
 * Data loads run on a background thread via goAsync; without the
 * contacts permission the provider returns no contacts and the
 * widget shows its empty text instead of crashing.
 */
class EventsWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray
    ) {
        val pending = goAsync()
        Thread {
            try {
                val events = try {
                    loadEvents(context)
                } catch (t: Throwable) {
                    emptyList()
                }
                val rows = EventsWidgetCore.selectRows(events)
                for (id in ids) {
                    manager.updateAppWidget(id, buildViews(context, rows))
                }
            } catch (t: Throwable) {
                // A widget must never take the launcher down with it.
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun buildViews(
        context: Context,
        rows: List<UpcomingEvents.Event>
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_events)
        views.setTextViewText(
            R.id.widget_ev_title,
            context.getString(R.string.i28f_widget_events_title)
        )
        views.setViewVisibility(
            R.id.widget_ev_empty,
            if (rows.isEmpty()) View.VISIBLE else View.GONE
        )
        views.setTextViewText(
            R.id.widget_ev_empty,
            context.getString(R.string.i28f_widget_events_empty)
        )
        val rowIds = listOf(
            R.id.widget_ev_row_0, R.id.widget_ev_row_1, R.id.widget_ev_row_2,
            R.id.widget_ev_row_3, R.id.widget_ev_row_4
        )
        val nameIds = listOf(
            R.id.widget_ev_name_0, R.id.widget_ev_name_1,
            R.id.widget_ev_name_2, R.id.widget_ev_name_3,
            R.id.widget_ev_name_4
        )
        val subIds = listOf(
            R.id.widget_ev_sub_0, R.id.widget_ev_sub_1, R.id.widget_ev_sub_2,
            R.id.widget_ev_sub_3, R.id.widget_ev_sub_4
        )
        for (slot in rowIds.indices) {
            val event = rows.getOrNull(slot)
            if (event == null) {
                views.setViewVisibility(rowIds[slot], View.GONE)
            } else {
                views.setViewVisibility(rowIds[slot], View.VISIBLE)
                views.setTextViewText(nameIds[slot], event.title)
                views.setTextViewText(subIds[slot], subtitle(context, event))
                views.setOnClickPendingIntent(
                    rowIds[slot],
                    WidgetIntents.openTab(context, "recent", 7400 + slot)
                )
            }
        }
        views.setOnClickPendingIntent(
            R.id.widget_ev_root, WidgetIntents.openTab(context, "recent", 7409)
        )
        views.setOnClickPendingIntent(
            R.id.widget_ev_title, WidgetIntents.openTab(context, "recent", 7410)
        )
        return views
    }

    /** "Today · 14:30" / "Tomorrow · Birthday" / "In 3 days · Turns 37". */
    private fun subtitle(
        context: Context,
        event: UpcomingEvents.Event
    ): String {
        val whenText = when (EventsWidgetCore.whenLabel(event.daysUntil)) {
            EventsWidgetCore.When.OVERDUE ->
                context.getString(R.string.i28f_widget_overdue)
            EventsWidgetCore.When.TODAY ->
                context.getString(R.string.i28f_widget_today)
            EventsWidgetCore.When.TOMORROW ->
                context.getString(R.string.i28f_widget_tomorrow)
            EventsWidgetCore.When.IN_DAYS -> context.getString(
                R.string.i28f_widget_in_days, event.daysUntil.toInt()
            )
        }
        val parts = ArrayList<String>()
        parts.add(whenText)
        if (event.kind == UpcomingEvents.Kind.BIRTHDAY) {
            parts.add(context.getString(R.string.i28f_widget_birthday))
            event.turningAge?.let { age ->
                parts.add(
                    context.getString(R.string.i28f_widget_turning_age, age)
                )
            }
        } else {
            event.triggerAt?.let { parts.add(Format.time(it)) }
            if (event.subtitle.isNotBlank() &&
                event.subtitle != event.title
            ) {
                parts.add(event.subtitle)
            }
        }
        return parts.joinToString(" · ")
    }

    companion object {
        /** Ask the launcher to redraw this widget now. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, EventsWidget::class.java)
            )
            if (ids.isEmpty()) return
            val intent = Intent(context, EventsWidget::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(intent)
        }

        /**
         * Read every source store once (call on a background thread)
         * and merge purely. Mirrors RecentEvents' loader: same
         * birthday precedence, same hidden-contact rule, same
         * reminder inputs, so widget and app cannot disagree.
         */
        internal fun loadEvents(
            context: Context
        ): List<UpcomingEvents.Event> {
            val contacts = try {
                ContactsRepo(context).load().contacts
            } catch (t: Throwable) {
                emptyList()
            }
            val metaByKey = ContactMeta.all(context)
            val hiddenUnlocked = ContactMeta.hiddenUnlocked(context)
            val visible = contacts.filter { contact ->
                hiddenUnlocked || metaByKey[contact.lookupKey]?.hidden != true
            }
            val byKey = visible.associateBy { it.lookupKey }
            val providerBirthdays = providerBirthdays(context)

            val birthdayInputs = visible.mapNotNull { contact ->
                val stored = metaByKey[contact.lookupKey]?.localBirthday
                    ?: providerBirthdays[contact.id]
                if (stored.isNullOrBlank()) {
                    null
                } else {
                    UpcomingEvents.BirthdayInput(
                        contactId = contact.id,
                        lookupKey = contact.lookupKey,
                        name = contact.name,
                        photoUri = contact.photoUri,
                        initials = contact.initials,
                        birthday = stored
                    )
                }
            }

            val reminderInputs = ArrayList<UpcomingEvents.ReminderInput>()
            for ((lookupKey, meta) in metaByKey) {
                if (!hiddenUnlocked && meta.hidden) continue
                val contact = byKey[lookupKey]
                for (reminder in meta.reminders) {
                    reminderInputs.add(
                        UpcomingEvents.ReminderInput(
                            id = "contact-" + lookupKey + "-" + reminder.id,
                            kind = UpcomingEvents.Kind.REMINDER,
                            title = reminder.title.ifBlank {
                                contact?.name ?: meta.contactName
                            },
                            subtitle = contact?.name ?: meta.contactName,
                            triggerAt = reminder.triggerAt,
                            contactId = contact?.id,
                            lookupKey = lookupKey,
                            photoUri = contact?.photoUri,
                            initials = contact?.initials ?: "#",
                            isBirthdayReminder =
                                reminder.kind ==
                                    ContactMeta.Reminder.KIND_BIRTHDAY,
                            annualKey = when (reminder.kind) {
                                ContactMeta.Reminder.KIND_BIRTHDAY ->
                                    "birthday:" + lookupKey
                                ContactMeta.Reminder.KIND_ANNIVERSARY ->
                                    "date:" + lookupKey + ":" +
                                        (-reminder.id)
                                else -> ""
                            }
                        )
                    )
                }
            }
            for (entry in RecentActivityLog.reminders(context)) {
                val tail = Phones.tail(Phones.normalize(entry.number))
                val contact = if (tail.length >= 7) {
                    visible.firstOrNull { candidate ->
                        candidate.numbers.any { phone ->
                            Phones.tail(Phones.normalize(phone.number)) == tail
                        }
                    }
                } else {
                    null
                }
                reminderInputs.add(
                    UpcomingEvents.ReminderInput(
                        id = "call-" + entry.id,
                        kind = UpcomingEvents.Kind.CALL_REMINDER,
                        title = entry.title.ifBlank {
                            contact?.name ?: Phones.format(entry.number)
                        },
                        subtitle = Phones.format(entry.number),
                        triggerAt = entry.triggerAt,
                        contactId = contact?.id,
                        lookupKey = contact?.lookupKey ?: "",
                        number = entry.number,
                        photoUri = contact?.photoUri,
                        initials = contact?.initials ?: "#"
                    )
                )
            }

            val customDateInputs =
                ArrayList<UpcomingEvents.CustomDateInput>()
            for (contact in visible) {
                val meta = metaByKey[contact.lookupKey] ?: continue
                for (field in meta.customDates) {
                    customDateInputs.add(
                        UpcomingEvents.CustomDateInput(
                            contactId = contact.id,
                            lookupKey = contact.lookupKey,
                            name = contact.name,
                            photoUri = contact.photoUri,
                            initials = contact.initials,
                            fieldId = field.id,
                            label = field.label,
                            date = field.date
                        )
                    )
                }
            }

            return UpcomingEvents.build(
                today = LocalDate.now(),
                zone = ZoneId.systemDefault(),
                birthdays = birthdayInputs,
                reminders = reminderInputs,
                customDates = customDateInputs
            )
        }

        /** Contact id -> stored birthday, one provider query. */
        private fun providerBirthdays(context: Context): Map<Long, String> {
            val out = HashMap<Long, String>()
            try {
                context.contentResolver.query(
                    ContactsContract.Data.CONTENT_URI,
                    arrayOf(
                        ContactsContract.Data.CONTACT_ID,
                        ContactsContract.CommonDataKinds.Event.START_DATE
                    ),
                    ContactsContract.Data.MIMETYPE + " = ? AND " +
                        ContactsContract.CommonDataKinds.Event.TYPE + " = ?",
                    arrayOf(
                        ContactsContract.CommonDataKinds.Event
                            .CONTENT_ITEM_TYPE,
                        ContactsContract.CommonDataKinds.Event
                            .TYPE_BIRTHDAY.toString()
                    ),
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val value = cursor.getString(1)
                        if (!value.isNullOrBlank()) {
                            out[cursor.getLong(0)] = value
                        }
                    }
                }
            } catch (t: Throwable) {
                // No contacts permission: birthdays simply absent.
            }
            return out
        }
    }
}
