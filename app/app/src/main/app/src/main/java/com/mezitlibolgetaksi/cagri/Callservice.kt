package com.mezitlibolgetaksi.cagri

import android.content.Intent
import android.telecom.Call
import android.telecom.InCallService

class CallService : InCallService() {

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            CallState.callStatus = when (state) {
                Call.STATE_RINGING -> "Gelen çağrı"
                Call.STATE_ACTIVE -> "Görüşme devam ediyor"
                Call.STATE_DIALING -> "Aranıyor"
                Call.STATE_DISCONNECTED -> "Çağrı sona erdi"
                else -> "Çağrı durumu değişti"
            }
            CallState.onChanged?.invoke()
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
    try {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        startActivity(intent)
    } catch (e: Exception) {
        CallState.callStatus = "Çağrı ekranı açılamadı"
        CallState.onChanged?.invoke()
    }
}
        if (call.state == Call.STATE_RINGING) {
            try {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                }
                startActivity(intent)
            } catch (e: Exception) {
                CallState.callStatus = "Çağrı ekranı açılamadı"
                CallState.onChanged?.invoke()
            }
        }
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)

        if (CallState.activeCall == call) {
            CallState.activeCall = null
        }

        CallState.callerNumber = ""
        CallState.callStatus = "Çağrı sona erdi"
        CallState.onChanged?.invoke()

        super.onCallRemoved(call)
    }
}
