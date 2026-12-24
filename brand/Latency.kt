package com.v2ray.ang.brand

import android.content.Context
import com.v2ray.ang.core.AetherDelayTester
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.handler.SettingsManager
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.UUID

object Latency {
    suspend fun measure(ctx:Context, rows:List<Pair<String,ProfileItem>>, report:(String,Long)->Unit) = coroutineScope {
        val batch=UUID.randomUUID().toString()
        val limiter=Semaphore(5)
        val warp=Semaphore(1)
        val url=SettingsManager.getDelayTestUrl()
        val app=ctx.applicationContext
        withContext(Dispatchers.IO) { CoreNativeManager.initCoreEnv(app) }
        try {
            rows.map { (id,p) ->
                launch {
                    val aether=p.configType==EConfigType.AETHER
                    val ms=(if(aether) warp else limiter).withPermit {
                        ensureActive()
                        if(Guard.running() || !Membership.allowed()) return@launch
                        withContext(Dispatchers.IO) {
                            try {
                                if(aether) AetherDelayTester.measure(app,id,p,url)
                                else {
                                    val config=CoreConfigManager.getV2rayConfig4Speedtest(app,id)
                                    if(!config.status) -1L else CoreNativeManager.measureOutboundDelay(config.content,url,batch)
                                }
                            } catch(e:CancellationException) { throw e }
                            catch(_:Exception) { -1L }
                        }
                    }
                    report(id,ms)
                }
            }.joinAll()
        } finally {
            if(!isActive) withContext(NonCancellable+Dispatchers.IO) { CoreNativeManager.cancelOutboundDelays(batch) }
        }
    }
}
