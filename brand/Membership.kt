package com.v2ray.ang.brand

import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager as DB
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Account(val status:String, val used:Long, val limit:Long, val expiry:Long) {
    fun active() = Policy.active(status, used, limit, expiry, Instant.now().epochSecond)
    fun summary(): String {
        if (!active()) return "اشتراک غیرفعال است یا حجم و زمان آن پایان یافته"
        val volume = if (limit == 0L) "نامحدود" else "%.2f GB".format((limit-used)/1073741824.0)
        val days = if (expiry == 0L) "نامحدود" else "${(expiry-Instant.now().epochSecond+86399)/86400} روز"
        return "باقی‌مانده   $volume   •   $days"
    }
}

object Membership {
    private const val KEY = "vmessprotocol.link"
    private const val GROUP = ""
    private const val STATE = "vmessprotocol.info"
    private const val LEASE = "vmessprotocol.lease"
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(12,TimeUnit.SECONDS).build()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY,null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES","AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
        }.generateKey()
    }

    private fun save(url:String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        check(DB.encodeSettings(KEY,Base64.encodeToString(cipher.iv+cipher.doFinal(url.toByteArray()),Base64.NO_WRAP)))
    }

    fun url():String? = runCatching {
        val data = Base64.decode(DB.decodeSettingsString(KEY) ?: return null,Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,data,0,12))
        String(c.doFinal(data,12,data.size-12),Charsets.UTF_8).takeIf { Policy.valid(it) }
    }.getOrNull()

    private fun get(link:String, info:Boolean):String {
        require(Policy.valid(link))
        val request = Request.Builder().url(if (info) "$link/info" else link)
            .header("User-Agent","v2rayNG/2.4.8").header("Accept",if(info) "application/json" else "text/plain").build()
        return http.newCall(request).execute().use { r ->
            if (r.code >= 500 || r.code == 429) throw IOException()
            require(r.code == 200)
            val max = if(info) 262144L else 2097152L
            val body = requireNotNull(r.body)
            require(!body.source().request(max+1))
            body.string()
        }
    }

    private fun parse(raw:String):Account {
        val j = JSONObject(raw)
        for (k in listOf("expire","data_limit","used_traffic","status")) require(j.has(k))
        val exp = if(j.isNull("expire")) 0L else j.getString("expire").let {
            it.toLongOrNull() ?: OffsetDateTime.parse(it).toEpochSecond()
        }
        return Account(j.getString("status"),j.getLong("used_traffic"),
            if(j.isNull("data_limit")) 0L else j.getLong("data_limit"),exp)
    }

    fun cached() = runCatching { parse(DB.decodeSettingsString(STATE).orEmpty()) }.getOrNull()
    fun revoke() { DB.encodeSettings(LEASE,0L) }
    fun allowed():Boolean {
        val account = cached() ?: return false
        return account.active() && Policy.grace(DB.decodeSettingsLong(LEASE,0L),
            SystemClock.elapsedRealtime(),account.expiry,Instant.now().epochSecond)
    }
    private fun publish(a:Account) {
        revoke()
        check(DB.encodeSettings(STATE,JSONObject().put("status",a.status).put("used_traffic",a.used)
            .put("data_limit",a.limit).put("expire",a.expiry).toString()))
        if(a.active()) check(DB.encodeSettings(LEASE,SystemClock.elapsedRealtime()))
    }

    // Only the running VPN may retain its previous grant on temporary network failure.
    fun monitor():Boolean {
        val link = url() ?: return false
        try {
            val a = parse(get(link,true))
            if (url()!=link) return false
            publish(a)
            return a.active()
        } catch (_:IOException) { return allowed() }
        catch (_:Exception) { revoke(); return false }
    }

    fun profiles() = DB.decodeServerList(GROUP).mapNotNull { id ->
        DB.decodeServerConfig(id)?.let { id to it }
    }

    fun refresh(link:String, sync:Boolean):Account {
        require(Policy.valid(link))
        val same = link == url()
        revoke()
        val account = parse(get(link,true))
        if(!account.active()) {
            if (same) publish(account)
            return account
        }
        if(sync || !same || profiles().isEmpty()) {
            val raw = get(link,false).trim()
            val plain = if(raw.contains("://")) raw else String(Base64.decode(raw,Base64.DEFAULT),Charsets.UTF_8)
            val paid = plain.lineSequence().map { it.trim() }.filter {
                it.substringBefore("://") in setOf("vless","vmess","ss","trojan","hysteria2","hy2","wireguard")
            }.distinct().take(500).mapNotNull { AngConfigManager.parseConfig(it,GROUP,null) }.toList()
            require(paid.isNotEmpty())
            val warp = listOf("v4" to "IPv4","v6" to "IPv6","both" to "Auto").map { (ip,label) ->
                ProfileItem.create(EConfigType.AETHER).apply {
                    subscriptionId = GROUP
                    remarks = "WARP · $label"
                    aetherProtocol = "masque"
                    aetherTransport = "h2"
                    aetherFingerprint = "chrome"
                    aetherIpVersion = ip
                    aetherMasqueSni = if(ip=="both") "auto" else "chatgpt.com"
                }
            }
            revoke()
            val items = (warp+paid).asReversed().associateBy { UUID.randomUUID().toString() }
            val selected = DB.getSelectServer()?.let { DB.decodeServerConfig(it)?.remarks }
            if (!same) check(DB.encodeSettings(KEY,""))
            DB.saveServerProfiles(items,emptyMap(),GROUP,false)
            DB.setSelectServer(items.entries.firstOrNull { it.value.remarks==selected }?.key ?: items.keys.last())
            save(link)
        }
        publish(account)
        return account
    }
}
