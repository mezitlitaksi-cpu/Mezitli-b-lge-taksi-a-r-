package com.mezitlibolgetaksi.cagri

import android.content.Intent
import android.telecom.Call
import android.telecom.InCallService

class CallService : InCallService() {

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            CallState.activeCall = call

            val number = call.details.handle
                ?.schemeSpecificPart ?: ""

            CallState.callerNumber = number

            CallState.callStatus = when (state) {
                Call.STATE_RINGING -> "Gelen çağrı"
                Call.STATE_ACTIVE -> "Görüşme devam ediyor"
                Call.STATE_DISCONNECTED -> "Çağrı sona erdi"
                else -> "Çağrı durumu güncellendi"
            }

            CallState.onChanged?.invoke()

            if (state == Call.STATE_DISCONNECTED) {
                CallState.activeCall = null
            }
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)

        CallState.activeCall = call
        CallState.callerNumber =
            call.details.handle?.schemeSpecificPart ?: ""

        CallState.callStatus = "Gelen çağrı"

        call.registerCallback(callback)
        CallState.onChanged?.invoke()

        if (call.state == Call.STATE_RINGING) {
            val intent = Intent(this, MainActivity::class.java)
            intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            startActivity(intent)
        }
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)

        if (CallState.activeCall == call) {
            CallState.activeCall = null
            CallState.callStatus = "Çağrı sona erdi"
            CallState.onChanged?.invoke()
        }

        super.onCallRemoved(call)
    }
}
