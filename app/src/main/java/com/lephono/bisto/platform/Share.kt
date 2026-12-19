package com.lephono.bisto.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.lephono.bisto.core.Phones

object Share {

    fun whatsapp(context: Context, number: String) {
        val digits = Phones.digits(Phones.normalize(number))
        open(context, Uri.parse("https://wa.me/$digits"))
    }

    fun telegram(context: Context, number: String) {
        val digits = Phones.digits(Phones.normalize(number))
        val direct = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?phone=$digits"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(direct)
        } catch (t: Throwable) {
            open(context, Uri.parse("https://t.me/+$digits"))
        }
    }

    fun copy(context: Context, text: String) {
        try {
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return
            cm.setPrimaryClip(ClipData.newPlainText("number", text))
        } catch (t: Throwable) {
        }
    }

    private fun open(context: Context, uri: Uri) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t: Throwable) {
        }
    }
}
