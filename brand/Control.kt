package com.v2ray.ang.brand

import android.content.Context
import androidx.work.*
import androidx.work.multiprocess.RemoteWorkManager
import com.v2ray.ang.dto.AetherEndpoint
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.fmt.AetherFmt
import com.v2ray.ang.handler.MmkvManager as DB
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

data class Notice(val id:String,val text:String,val until:Long)

object Control {
    private const val SETTINGS = "control.settings"
    private const val URL = "https://raw.githubusercontent.com/ramin346/vmessng/main/control/settings.json"
    val client = OkHttpClient.Builder().callTimeout(9,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    fun read(url:String,max:Long):String {
        val req = Request.Builder().url(url).header("User-Agent","vmessprotocol-android").build()
        return client.newCall(req).execute().use {
            check(it.code==200)
            val body=requireNotNull(it.body)
            check(!body.source().request(max+1))
            body.string()
        }
    }
    private fun notice(json:JSONObject):Notice {
        val n=json.getJSONObject("notice")
        val id=n.getString("id")
        val text=n.getString("text")
        require(id.length in 1..64 && text.length<=700)
        return Notice(id,text,n.getLong("until"))
    }
    fun option(key:String, fallback:String="") = runCatching {
        JSONObject(DB.decodeSettingsString(SETTINGS).orEmpty()).optString(key,fallback).trim()
    }.getOrDefault(fallback)
    fun current():Notice? = runCatching {
        notice(JSONObject(DB.decodeSettingsString(SETTINGS).orEmpty())).takeIf {
            it.text.isNotBlank() && it.id!=DB.decodeSettingsString("dismissed") &&
                (it.until==0L || it.until>System.currentTimeMillis()/1000)
        }
    }.getOrNull()

    private fun parse(json:JSONObject):List<ProfileItem> {
        val rows=json.getJSONArray("warp")
        require(rows.length()<=12)
        val names=mutableSetOf<String>()
        return (0 until rows.length()).map { i ->
            val row=rows.getJSONObject(i)
            val title=row.getString("name").trim()
            require(title.length in 1..32 && names.add(title))
            val addr=row.getString("endpoint").trim()
            val endpoint=if(addr.isEmpty()) null else requireNotNull(AetherEndpoint.parse(addr))
            if(endpoint!=null) {
                val ip=java.net.InetAddress.getByName(endpoint.host)
                require(!ip.isLoopbackAddress && !ip.isSiteLocalAddress && !ip.isLinkLocalAddress &&
                    !ip.isAnyLocalAddress && !ip.isMulticastAddress)
            }
            ProfileItem.create(EConfigType.AETHER).apply {
                remarks=title
                description=row.optString("subtitle","").trim().take(48)
                subscriptionId=""
                aetherProtocol="masque"
                aetherTransport=row.getString("transport").also { require(it in listOf("h2","h3")) }
                aetherIpVersion=row.getString("ip").also { require(it in listOf("v4","v6","both")) }
                aetherFingerprint=row.getString("fingerprint").also { require(it in listOf("chrome","firefox","go")) }
                aetherMasqueSni=requireNotNull(AetherFmt.masqueSniOf(row.getString("sni")))
                server=endpoint?.host
                serverPort=endpoint?.port?.toString()
            }
        }
    }
    fun warp(ctx:Context):List<ProfileItem> {
        val stored=DB.decodeSettingsString(SETTINGS)
        if(stored!=null) runCatching { return parse(JSONObject(stored)) }
        return parse(JSONObject(ctx.assets.open("defaults.json").bufferedReader().use { it.readText() }))
    }
    fun pull() = runCatching {
        val raw=read(URL,32768)
        val json=JSONObject(raw)
        notice(json)
        parse(json)
        DB.encodeSettings(SETTINGS,raw)
    }.getOrDefault(false)

    fun schedule(ctx:Context) {
        val request=PeriodicWorkRequestBuilder<RefreshWorker>(1,TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        RemoteWorkManager.getInstance(ctx).enqueueUniquePeriodicWork("vmess-sync",ExistingPeriodicWorkPolicy.KEEP,request)
    }
    fun <T> locked(ctx:Context, action:()->T):T = synchronized(this) {
        RandomAccessFile(ctx.filesDir.resolve("membership.lock"),"rw").use { f ->
            f.channel.lock().use { action() }
        }
    }
    fun last() = DB.decodeSettingsLong("sync.time",0L)
    fun due() = (System.currentTimeMillis()-last()) !in (0L until 3600000L)
}

class RefreshWorker(ctx:Context,params:WorkerParameters):CoroutineWorker(ctx,params) {
    override suspend fun doWork():Result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val ctx=applicationContext
        Control.pull()
        runCatching { Updates.check(ctx) }
        runCatching {
            Control.locked(ctx) {
                if(Control.due()) Membership.url()?.let { Membership.refresh(ctx,it,true,true) }
            }
        }.fold({Result.success()},{Result.retry()}).also { runCatching { Updates.prefetch(ctx) } }
    }
}
