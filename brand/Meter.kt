package com.v2ray.ang.brand

import com.v2ray.ang.handler.MmkvManager as DB
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

object Meter {
    class Offline:java.io.IOException()
    fun id(link:String, cycle:Long):String =
        MessageDigest.getInstance("SHA-256").digest("vm5:$cycle:$link".toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun local(id:String)=DB.decodeSettingsLong("local.$id",0L)
    private fun others(id:String)=DB.decodeSettingsLong("other.$id",0L)
    fun used(id:String)=Policy.sum(local(id),others(id))

    // Only the VPN process writes local totals. A late HTTP reply never overwrites these.
    fun add(id:String, bytes:Long):Boolean = id.isNotEmpty() &&
        DB.encodeSettings("local.$id",Policy.sum(local(id),bytes))

    @Synchronized fun sync(id:String) {
        val base=Control.option("meterUrl").trimEnd('/')
        if(base.isEmpty() || id.isEmpty()) return
        try {
            require(base.matches(Regex("https://[a-zA-Z0-9.-]+")))
            val key="installation.$id"
            val device=DB.decodeSettingsString(key)?.takeIf { it.isNotEmpty() }
                ?: UUID.randomUUID().toString().replace("-","").also { check(DB.encodeSettings(key,it)) }
            val sent=local(id)
            val body=JSONObject().put("account",id).put("device",device).put("bytes",sent)
            val req=Request.Builder().url("$base/v1/report")
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            Control.client.newCall(req).execute().use { r ->
                check(r.code==200)
                val response=requireNotNull(r.body)
                check(!response.source().request(4097))
                val other=JSONObject(response.string()).getLong("others")
                require(other>=0L)
                check(DB.encodeSettings("other.$id",maxOf(others(id),other)))
            }
        } catch(_:Exception) {
            throw Offline()
        }
    }
}
