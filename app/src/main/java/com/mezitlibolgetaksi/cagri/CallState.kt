package com.mezitlibolgetaksi.cagri

import android.telecom.Call

object CallState {
    @Volatile
    var activeCall: Call? = null

    @Volatile
    var callerNumber: String = ""

    @Volatile
    var callStatus: String = "Çağrı bekleniyor"

    @Volatile
    var onChanged: (() -> Unit)? = null
}
