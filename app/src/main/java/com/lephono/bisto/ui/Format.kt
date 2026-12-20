package com.lephono.bisto.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Format {

    fun time(ts: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))

    fun dayLabel(ts: Long): String {
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = ts }
        val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
        val dayOfYear = now.get(Calendar.DAY_OF_YEAR)
        val thenDay = then.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayOfYear == thenDay -> "Today"
            sameYear && dayOfYear - thenDay == 1 -> "Yesterday"
            sameYear -> SimpleDateFormat("EEEE d MMM", Locale.getDefault()).format(Date(ts))
            else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(ts))
        }
    }

    /** Talk-time totals: "2h 14m", "14m", "40s". */
    fun talkTime(seconds: Long): String {
        if (seconds <= 0) return "0s"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val sec = seconds % 60
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m"
            else -> "${sec}s"
        }
    }

    fun duration(seconds: Long): String {
        if (seconds <= 0) return ""
        val m = seconds / 60
        val s = seconds % 60
        return if (m > 0) "${m}m ${s}s" else "${s}s"
    }
}
