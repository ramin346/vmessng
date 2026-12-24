package com.v2ray.ang.brand

import android.os.SystemClock
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreServiceManager as Core
import com.v2ray.ang.handler.MmkvManager as DB
import kotlinx.coroutines.*

object Guard {
    private const val HEARTBEAT = "vpn.heartbeat"
    private var job: Job? = null
    private var last=0L
    private fun clock()=SystemClock.elapsedRealtime()
    private fun read(k:String)=DB.decodeSettingsLong(k,0L)
    fun running():Boolean {
        val t=read(HEARTBEAT)
        return t>0 && clock()-t in 0L..8000L
    }
    fun probe() { DB.encodeSettings("probe",clock()) }
    fun ping()=if(read("probe")>read("tested")) 0L else read("delay")
    fun traffic():String {
        fun speed(k:String):String {
            val n=read(k)
            return if(n<1048576) "${n/1024} KB/s" else "%.1f MB/s".format(n/1048576.0)
        }
        val t=(clock()-read("started")).coerceAtLeast(0)/1000
        return "\u200E↓ ${speed("down")}   ↑ ${speed("up")}    "+"%02d:%02d:%02d".format(t/3600,t/60%60,t%60)
    }

    @Synchronized private fun sample():Boolean {
        if(job==null) return true
        val now=clock()
        val elapsed=(now-last).coerceAtLeast(1)
        last=now
        var up=0L
        var down=0L
        val warp=Core.vmWarp()
        val stats=runCatching { Core.vmTraffic() }.getOrElse { return false }
        for(s in stats) {
            if(s.tag==AppConfig.TAG_DIRECT || s.tag==AppConfig.TAG_BLOCKED || s.tag==AppConfig.TAG_EXIT_NODE) continue
            when(s.direction) {
                AppConfig.UPLINK -> up+=s.value
                AppConfig.DOWNLINK -> down+=s.value
            }
        }
        DB.encodeSettings("down",down*1000/elapsed)
        DB.encodeSettings("up",up*1000/elapsed)
        if(!warp || up+down==0L) return true
        return Meter.add(Membership.cached()?.meterId ?: return false,Policy.sum(up,down))
    }

    @Synchronized fun begin(stop:()->Unit) {
        job?.cancel()
        last=clock()
        DB.encodeSettings("started",last)
        DB.encodeSettings(HEARTBEAT,last)
        probe()
        job=CoroutineScope(Dispatchers.IO).launch {
            launch {
                while(isActive) {
                    delay(kotlin.random.Random.nextLong(270000,300001))
                    if(!Membership.monitor()) {
                        withContext(Dispatchers.Main) { stop() }
                        break
                    }
                }
            }
            launch {
                delay(3500)
                var failures=0
                var retryAt=0L
                var next=0L
                while(isActive) {
                    if(clock()>=next || read("probe")>read("tested")) {
                        val stamp=clock()
                        val result=runCatching { Core.vmDelay() }.getOrDefault(-1L)
                        ensureActive()
                        DB.encodeSettings("delay",result)
                        DB.encodeSettings("tested",stamp)
                        failures=if(result<0) failures+1 else 0
                        if(failures>=3 && clock()>=retryAt && Membership.allowed()) {
                            retryAt=clock()+120000
                            failures=0
                            runCatching { Core.vmRecover() }
                        }
                        next=clock()+if(result>0) 45000 else 15000
                    }
                    delay(750)
                }
            }
            while(isActive) {
                delay(1000)
                if(!sample() || !Membership.allowed()) {
                    withContext(Dispatchers.Main) { stop() }
                    break
                }
                synchronized(Guard) {
                    ensureActive()
                    DB.encodeSettings(HEARTBEAT,clock())
                }
            }
        }
    }
    @Synchronized fun end() {
        val wasRunning=job!=null
        job?.cancel()
        if(wasRunning) sample()
        job=null
        DB.encodeSettings(HEARTBEAT,0L)
        Membership.revoke()
        val id=Membership.cached()?.meterId ?: return
        if(wasRunning) CoroutineScope(Dispatchers.IO).launch { runCatching { Meter.sync(id) } }
    }
}
