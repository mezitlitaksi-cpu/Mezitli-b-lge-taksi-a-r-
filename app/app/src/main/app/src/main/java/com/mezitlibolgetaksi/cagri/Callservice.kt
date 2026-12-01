package com.mezitlibolgetaksi.cagri

import android.telecom.Call
import android.telecom.InCallService
import android.content.Intent

class CallService : InCallService() {

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            CallState.activeCall = call
            CallState.onChanged?.invoke()

            if (state == Call.STATE_DISCONNECTED) {
                CallState.activeCall = null
                CallState.onChanged?.invoke()
            }
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)

        CallState.activeCall = call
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
            CallState.onChanged?.invoke()
        }

        super.onCallRemoved(call)
    }
}
