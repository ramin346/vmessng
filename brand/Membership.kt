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
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Account(val status:String, val used:Long, val limit:Long, val expiry:Long,val meterId:String) {
    val warp get()=Meter.used(meterId)
    val total get()=Policy.sum(used,warp)
    fun active() = meterId.isNotEmpty() && Policy.active(status, total, limit, expiry, Instant.now().epochSecond)
    fun summary(): String {
        if (!active()) return "اشتراک غیرفعال است یا حجم و زمان آن پایان یافته"
        val volume = if (limit == 0L) "نامحدود" else "%.2f GB".format((limit-total)/1073741824.0)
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
        .retryOnConnectionFailure(true).callTimeout(25,TimeUnit.SECONDS).build()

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

    class Problem(val notice:String, val code:Int = 0):Exception()
    private class Temporary(val code:Int):IOException()

    fun explain(e:Exception):String = when(e) {
        is Problem -> e.notice
        is Meter.Offline -> "ارتباط با سرور آمار برقرار نشد. دوباره امتحان کن."
        is Temporary -> "پنل موقتاً پاسخ نداد (HTTP ${e.code}). کمی بعد دوباره امتحان کن."
        is java.net.UnknownHostException -> "نام سرور اشتراک پیدا نشد (DNS). اینترنت دیگری را امتحان کن."
        is javax.net.ssl.SSLException -> "اتصال امن به پنل برقرار نشد (TLS). تاریخ گوشی و گواهی پنل را بررسی کن."
        is java.io.InterruptedIOException -> "مهلت پاسخ پنل تمام شد. با اینترنت دیگری امتحان کن."
        is IOException -> "ارتباط با سرور اشتراک روی پورت ۸۸۸۰ برقرار نشد."
        is java.security.GeneralSecurityException -> "ذخیره امن لینک روی گوشی ناموفق بود."
        else -> "ذخیره یا پردازش اشتراک روی گوشی ناموفق بود (S09)."
    }

    private fun get(link:String, suffix:String):String {
        require(Policy.valid(link))
        require(suffix in setOf("", "/info", "/raw", "/links"))
        val info = suffix=="/info" || suffix=="/raw"
        val stage = if(info) "وضعیت اشتراک" else "فهرست سرورها"
        val request = Request.Builder().url(link+suffix)
            .header("User-Agent","v2rayNG/2.4.8")
            .header("Accept",if(info) "application/json" else "*/*").build()
        var current = request
        repeat(2) { attempt ->
            http.newCall(current).execute().use { r ->
                if (r.code >= 500 || r.code == 429) throw Temporary(r.code)
                if (r.isRedirect && attempt == 0) {
                    val to = r.header("Location")?.let { current.url.resolve(it) }
                    if (to != null && SubFormat.slashOnly(request.url.toString(),to.toString())) {
                        current = request.newBuilder().url(to).build()
                        return@repeat
                    }
                }
                if (r.code != 200) throw Problem("دریافت $stage ناموفق بود (HTTP ${r.code}).",r.code)
                val body = r.body ?: throw Problem("پاسخ $stage خالی است.")
                if(body.source().request(2097153L)) throw Problem("حجم پاسخ $stage بیشتر از ۲ مگابایت است.")
                return SubFormat.clean(body.string())
            }
        }
        throw Problem("تغییر مسیر غیرمجاز در دریافت $stage")
    }

    private fun parse(raw:String,link:String?=null):Account {
        val root = JSONObject(raw)
        val obj = root.optJSONObject("body") ?: root.optJSONObject("data") ?: root
        val j = if(obj.has("status") && obj.has("used_traffic")) obj else obj.getJSONObject("user")
        for (k in listOf("expire","data_limit","used_traffic","status")) require(j.has(k))
        val exp = if(j.isNull("expire")) 0L else SubFormat.expiry(j.getString("expire"))
        val used=j.getLong("used_traffic")
        require(used>=0)
        val cycle=(j.optLong("lifetime_used_traffic",used)-used).coerceAtLeast(0)
        val id=if(link==null) j.optString("meterId","") else Meter.id(link,cycle)
        return Account(j.getString("status").trim().lowercase(),j.getLong("used_traffic"),
            if(j.isNull("data_limit")) 0L else j.getLong("data_limit"),exp,id)
    }

    private fun account(link:String):Account {
        val raw = try { get(link,"/info") } catch (e:Problem) {
            if(e.code !in setOf(404,405)) throw e
            get(link,"/raw")
        }
        val account=try { parse(raw,link) } catch (_:Exception) {
            throw Problem(if(raw.startsWith("<")) "پنل به‌جای وضعیت اشتراک صفحه وب فرستاد (S01)."
                else "فرمت وضعیت یا تاریخ اشتراک قابل خواندن نیست (S02).")
        }
        if(account.active()) {
            Meter.sync(account.meterId)
        } else runCatching { Meter.sync(account.meterId) }
        return account
    }

    private fun unpack(raw:String):List<ProfileItem> {
        val text = SubFormat.decode(raw)
        val links = when {
            text.startsWith("[") -> runCatching { org.json.JSONArray(text) }.getOrNull()
            text.startsWith("{") -> runCatching {
                val root = JSONObject(text)
                val obj = root.optJSONObject("body") ?: root.optJSONObject("data") ?: root
                obj.optJSONArray("links")
            }.getOrNull()
            else -> null
        }
        val lines = if(links!=null) (0 until links.length()).asSequence().mapNotNull {
            links.opt(it) as? String
        } else if(text.startsWith("{") || text.startsWith("[") || text.startsWith("<")) emptySequence()
        else text.lineSequence()
        return lines.map { SubFormat.clean(it) }.filter {
            it.contains("://") && it.substringBefore("://") in
                setOf("vless","vmess","ss","trojan","hysteria2","hy2","wireguard")
        }.distinct().take(500).mapNotNull { AngConfigManager.parseConfig(it,GROUP,null) }.toList()
    }

    private fun servers(link:String):List<ProfileItem> {
        val standard = try { get(link,"") } catch(e:Problem) {
            if(e.code!=406) throw e
            ""
        }
        val paid = unpack(standard)
        if(paid.isNotEmpty()) return paid
        val alternate = unpack(get(link,"/links"))
        if(alternate.isEmpty()) throw Problem("اشتراک فعال است اما کانفیگ سازگار دریافت نشد (S03).")
        return alternate
    }

    fun cached() = runCatching { parse(DB.decodeSettingsString(STATE).orEmpty()) }.getOrNull()
    fun revoke() { DB.encodeSettings(LEASE,0L) }
    fun allowed():Boolean {
        val account = cached() ?: return false
        return account.active() && Policy.grace(DB.decodeSettingsLong(LEASE,0L),
            SystemClock.elapsedRealtime(),account.expiry,Instant.now().epochSecond)
    }
    private fun publish(a:Account) {
        if(!a.active()) revoke()
        check(DB.encodeSettings(STATE,JSONObject().put("status",a.status).put("used_traffic",a.used)
            .put("data_limit",a.limit).put("expire",a.expiry).put("meterId",a.meterId).toString()))
        if(a.active()) check(DB.encodeSettings(LEASE,SystemClock.elapsedRealtime()))
    }

    // Only the running VPN may retain its previous grant on temporary network failure.
    fun monitor():Boolean {
        val link = url() ?: return false
        try {
            val a = account(link)
            if (url()!=link) return false
            publish(a)
            return a.active()
        } catch (_:IOException) { return allowed() }
        catch (_:Exception) { revoke(); return false }
    }

    fun profiles() = DB.decodeServerList(GROUP).mapNotNull { id ->
        DB.decodeServerConfig(id)?.let { id to it }
    }

    fun refresh(ctx:android.content.Context, link:String, sync:Boolean, background:Boolean=false):Account {
        require(Policy.valid(link))
        val same = link == url()
        if(!same && Guard.running()) throw Problem("برای تغییر اشتراک ابتدا اتصال را قطع کن.")
        if(!same || (!background && !Guard.running())) revoke()
        val account = account(link)
        if(!account.active()) {
            if (same) publish(account)
            return account
        }
        if(sync || !same || profiles().isEmpty()) {
            val paid = servers(link)
            val warp = Control.warp(ctx)
            val old = if(same) profiles() else emptyList()
            fun identity(p:ProfileItem)=listOf(p.configType.name,p.remarks,p.server,p.serverPort)
            val available=old.groupBy { identity(it.second) }.mapValues { it.value.toMutableList() }
            val items=linkedMapOf<String,ProfileItem>()
            for(p in (warp+paid).asReversed()) {
                val key=available[identity(p)]?.removeFirstOrNull()?.first ?: UUID.randomUUID().toString()
                items[key]=p
            }
            val current=DB.getSelectServer()
            val selected=old.find { it.first==current }?.second
            if (!same) check(DB.encodeSettings(KEY,""))
            DB.saveServerProfiles(items,emptyMap(),GROUP,false)
            val replacement=items.entries.firstOrNull {
                it.value.remarks==selected?.remarks && it.value.configType==selected?.configType
            }?.key
            DB.setSelectServer(current?.takeIf { it in items } ?: replacement ?: items.keys.last())
            if(!same) save(link)
            DB.encodeSettings("sync.time",System.currentTimeMillis())
        }
        publish(account)
        return account
    }
}
