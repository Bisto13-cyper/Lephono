package com.lephono.bisto.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.lephono.bisto.core.LineInfo

object Lines {

    fun list(context: Context): List<LineInfo> {
        val out = ArrayList<LineInfo>()
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_PHONE_STATE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return out
        }
        try {
            val sm = context.getSystemService(SubscriptionManager::class.java) ?: return out
            val infos = sm.activeSubscriptionInfoList ?: return out
            for (i in infos) {
                val carrier = i.carrierName?.toString().orEmpty()
                val display = i.displayName?.toString().orEmpty()
                val number = try {
                    i.number.orEmpty()
                } catch (t: Throwable) {
                    ""
                }
                out.add(
                    LineInfo(
                        subId = i.subscriptionId,
                        slot = i.simSlotIndex,
                        label = display.ifBlank { carrier }.ifBlank { "SIM ${i.simSlotIndex + 1}" },
                        carrier = carrier,
                        number = number
                    )
                )
            }
        } catch (t: Throwable) {
        }
        return out
    }
}
