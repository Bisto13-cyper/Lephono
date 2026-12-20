package com.lephono.bisto.platform.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import com.lephono.bisto.MainActivity
import com.lephono.bisto.R
import com.lephono.bisto.core.Phones
import com.lephono.bisto.data.CallLogRepo
import com.lephono.bisto.data.ContactsRepo
import com.lephono.bisto.ui.Format

/**
 * Home-screen widgets: quick contacts (favourites), a dialpad shortcut and
 * recent calls. Plain AppWidgetProvider + RemoteViews, no Glance dependency.
 *
 * Tap actions use ACTION_DIAL rather than ACTION_CALL: a widget tap should
 * land on the dialpad with the number filled in, never place a call by
 * itself (and it needs no CALL_PHONE permission grant to work). The dialpad
 * widget opens Lephono on the Phone tab via [MainActivity.EXTRA_OPEN_TAB].
 *
 * Data loads (contacts / call log) run on a background thread via goAsync;
 * without the matching runtime permission the providers return empty lists
 * and the widgets show their empty text instead of crashing.
 */
object WidgetIntents {
    fun openTab(context: Context, tab: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            putExtra(MainActivity.EXTRA_OPEN_TAB, tab)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun dial(context: Context, number: String, requestCode: Int): PendingIntent {
        val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Ask the launcher to redraw all three widgets (e.g. after a call). */
    fun refreshAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        for (cls in listOf(
            QuickContactsWidget::class.java,
            DialpadWidget::class.java,
            RecentCallsWidget::class.java
        )) {
            val ids = manager.getAppWidgetIds(ComponentName(context, cls))
            if (ids.isEmpty()) continue
            val intent = Intent(context, cls).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(intent)
        }
    }
}

private fun AppWidgetProvider.runAsync(block: () -> Unit) {
    val pending = goAsync()
    Thread {
        try {
            block()
        } catch (t: Throwable) {
            // A widget must never take the launcher down with it.
        } finally {
            pending.finish()
        }
    }.start()
}

/** Up to four starred contacts; tap a slot to open the dialpad on them. */
class QuickContactsWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray
    ) {
        runAsync {
            val favourites = try {
                ContactsRepo(context).load().contacts
                    .filter { it.starred && it.primary != null }
                    .take(4)
            } catch (t: Throwable) {
                emptyList()
            }
            val slotIds = listOf(
                R.id.widget_qc_0, R.id.widget_qc_1, R.id.widget_qc_2, R.id.widget_qc_3
            )
            val initialIds = listOf(
                R.id.widget_qc_initial_0, R.id.widget_qc_initial_1,
                R.id.widget_qc_initial_2, R.id.widget_qc_initial_3
            )
            val nameIds = listOf(
                R.id.widget_qc_name_0, R.id.widget_qc_name_1,
                R.id.widget_qc_name_2, R.id.widget_qc_name_3
            )
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_quick_contacts)
                views.setTextViewText(
                    R.id.widget_qc_title, context.getString(R.string.m18_quick_contacts)
                )
                views.setViewVisibility(
                    R.id.widget_qc_empty,
                    if (favourites.isEmpty()) View.VISIBLE else View.GONE
                )
                views.setTextViewText(
                    R.id.widget_qc_empty,
                    context.getString(R.string.m18_widget_no_favourites)
                )
                for (slot in slotIds.indices) {
                    val contact = favourites.getOrNull(slot)
                    if (contact == null) {
                        views.setViewVisibility(slotIds[slot], View.GONE)
                    } else {
                        views.setViewVisibility(slotIds[slot], View.VISIBLE)
                        views.setTextViewText(initialIds[slot], contact.initials)
                        views.setTextViewText(
                            nameIds[slot], contact.name.substringBefore(" ")
                        )
                        contact.primary?.let { primary ->
                            views.setOnClickPendingIntent(
                                slotIds[slot],
                                WidgetIntents.dial(context, primary.number, 7100 + slot)
                            )
                        }
                    }
                }
                views.setOnClickPendingIntent(
                    R.id.widget_qc_title, WidgetIntents.openTab(context, "contacts", 7109)
                )
                manager.updateAppWidget(id, views)
            }
        }
    }
}

/** One big button: straight to the Lephono dialpad. */
class DialpadWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray
    ) {
        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_dialpad)
            views.setTextViewText(
                R.id.widget_dial_label, context.getString(R.string.m18_widget_open_dialpad)
            )
            views.setOnClickPendingIntent(
                R.id.widget_dial_root, WidgetIntents.openTab(context, "phone", 7200)
            )
            manager.updateAppWidget(id, views)
        }
    }
}

/** Newest four calls; tap a row to dial that number back. */
class RecentCallsWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray
    ) {
        runAsync {
            val calls = try {
                CallLogRepo(context).load(limit = 4)
            } catch (t: Throwable) {
                emptyList()
            }
            val rowIds = listOf(
                R.id.widget_rc_0, R.id.widget_rc_1, R.id.widget_rc_2, R.id.widget_rc_3
            )
            val nameIds = listOf(
                R.id.widget_rc_name_0, R.id.widget_rc_name_1,
                R.id.widget_rc_name_2, R.id.widget_rc_name_3
            )
            val subIds = listOf(
                R.id.widget_rc_sub_0, R.id.widget_rc_sub_1,
                R.id.widget_rc_sub_2, R.id.widget_rc_sub_3
            )
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_recent_calls)
                views.setTextViewText(
                    R.id.widget_rc_title, context.getString(R.string.m18_widget_recent_calls)
                )
                views.setViewVisibility(
                    R.id.widget_rc_empty,
                    if (calls.isEmpty()) View.VISIBLE else View.GONE
                )
                views.setTextViewText(
                    R.id.widget_rc_empty, context.getString(R.string.m18_widget_no_calls)
                )
                for (slot in rowIds.indices) {
                    val call = calls.getOrNull(slot)
                    if (call == null) {
                        views.setViewVisibility(rowIds[slot], View.GONE)
                    } else {
                        views.setViewVisibility(rowIds[slot], View.VISIBLE)
                        views.setTextViewText(
                            nameIds[slot],
                            call.name?.takeIf { it.isNotBlank() }
                                ?: Phones.format(call.number)
                        )
                        views.setTextViewText(
                            subIds[slot],
                            Format.dayLabel(call.date) + " " + Format.time(call.date) +
                                " · " + context.getString(R.string.m18_widget_tap_call)
                        )
                        views.setOnClickPendingIntent(
                            rowIds[slot],
                            WidgetIntents.dial(context, call.number, 7300 + slot)
                        )
                    }
                }
                views.setOnClickPendingIntent(
                    R.id.widget_rc_title, WidgetIntents.openTab(context, "recent", 7309)
                )
                manager.updateAppWidget(id, views)
            }
        }
    }
}
