package com.v2ray.ang.brand

import android.os.SystemClock
import com.v2ray.ang.handler.MmkvManager as DB
import kotlinx.coroutines.*

object Guard {
    private const val HEARTBEAT = "vpn.heartbeat"
    private var job: Job? = null
    fun running():Boolean {
        val t = DB.decodeSettingsLong(HEARTBEAT,0L)
        return t > 0 && SystemClock.elapsedRealtime()-t in 0L..8000L
    }
    fun begin(stop:()->Unit) {
        job?.cancel()
        job = CoroutineScope(Dispatchers.Main.immediate).launch {
            launch(Dispatchers.IO) {
                while(isActive) {
                    delay(kotlin.random.Random.nextLong(270000,300001))
                    if(!Membership.monitor()) {
                        withContext(Dispatchers.Main) { stop() }
                        break
                    }
                }
            }
            while(isActive) {
                if(!Membership.allowed()) { stop(); break }
                DB.encodeSettings(HEARTBEAT,SystemClock.elapsedRealtime())
                delay(2000)
            }
        }
    }
    fun end() {
        job?.cancel()
        job = null
        DB.encodeSettings(HEARTBEAT,0L)
        Membership.revoke()
    }
}
