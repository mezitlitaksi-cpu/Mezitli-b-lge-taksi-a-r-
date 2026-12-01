package com.mezitlibolgetaksi.cagri

import android.content.Intent
import android.telecom.Call
import android.telecom.InCallService

class CallService : InCallService() {

    private val callback = object : Call.Callback() {

        override fun onStateChanged(call: Call, state: Int) {
            CallState.callStatus = when (state) {
                Call.STATE_RINGING -> "GELEN ÇAĞRI"
                Call.STATE_ACTIVE -> "GÖRÜŞME DEVAM EDİYOR"
                Call.STATE_DIALING -> "ARANIYOR"
                Call.STATE_DISCONNECTED -> "ÇAĞRI SONA ERDİ"
                else -> "ÇAĞRI DURUMU DEĞİŞTİ"
            }

            CallState.onChanged?.invoke()
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)

        CallState.activeCall = call
        CallState.callerNumber =
            call.details.handle?.schemeSpecificPart ?: ""

        CallState.callStatus = "GELEN ÇAĞRI"

        call.registerCallback(callback)
        CallState.onChanged?.invoke()

        // Çağrı ekranını öne getirmeyi dene.
        val ekran = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }

        try {
            startActivity(ekran)
        } catch (_: Exception) {
            // Android arka plan açılışını engellerse sistem çağrı arayüzü kullanılır.
        }
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)

        if (CallState.activeCall == call) {
            CallState.activeCall = null
            CallState.callerNumber = ""
            CallState.callStatus = "ÇAĞRI SONA ERDİ"
        }

        CallState.onChanged?.invoke()
        super.onCallRemoved(call)
    }
}
