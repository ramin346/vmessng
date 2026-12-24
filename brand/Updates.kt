package com.v2ray.ang.brand

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.content.FileProvider
import com.v2ray.ang.handler.MmkvManager as DB
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object Updates {
    const val VERSION="v2.4.8-beta.5"
    private const val REPO="ramin346/vmessng"
    private const val CACHE="update.next"
    private val download=Control.client.newBuilder().followRedirects(true)
        .callTimeout(10,TimeUnit.MINUTES).build()

    private fun parse(raw:String):JSONObject? {
        val releases=JSONArray(raw)
        val arch=if("arm64-v8a" in Build.SUPPORTED_ABIS) "arm64-v8a" else "universal"
        var best:JSONObject?=null
        var highest=Policy.rank(VERSION)
        for(i in 0 until releases.length()) {
            val release=releases.getJSONObject(i)
            val tag=release.optString("tag_name")
            if(release.optBoolean("draft") || Policy.rank(tag)<=highest) continue
            val assets=release.getJSONArray("assets")
            for(name in listOf(arch,"universal").distinct()) {
                val file="vmessprotocol_${tag.drop(1)}_$name.apk"
                val asset=(0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull {
                    it.optString("name")==file && it.optString("digest").matches(Regex("sha256:[0-9a-f]{64}"))
                } ?: continue
                best=JSONObject().put("tag",tag).put("file",file).put("sha",asset.getString("digest").drop(7))
                highest=Policy.rank(tag)
                break
            }
        }
        return best
    }
    fun next() = runCatching { JSONObject(DB.decodeSettingsString(CACHE).orEmpty()) }.getOrNull()
        ?.takeIf { Policy.rank(it.optString("tag"))>Policy.rank(VERSION) }
    fun check(ctx:Context,force:Boolean=false) {
        if(!force && System.currentTimeMillis()-DB.decodeSettingsLong("update.check",0L) in 0L until 3600000L) return
        val available=parse(Control.read("https://api.github.com/repos/$REPO/releases?per_page=10",1048576))
        DB.encodeSettings(CACHE,available?.toString().orEmpty())
        DB.encodeSettings("update.check",System.currentTimeMillis())
    }
    fun target(ctx:Context,u:JSONObject):File {
        val name=u.getString("file")
        require(name.matches(Regex("vmessprotocol_[a-zA-Z0-9_.-]+[.]apk")) && !name.contains(".."))
        return ctx.cacheDir.resolve("upgrades").resolve(name)
    }
    @Suppress("DEPRECATION")
    private fun verify(ctx:Context,file:File,u:JSONObject) {
        val hash=MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { stream ->
            val buf=ByteArray(65536)
            while(true) {
                val n=stream.read(buf)
                if(n<0) break
                hash.update(buf,0,n)
            }
        }
        kotlin.check(hash.digest().joinToString("") { "%02x".format(it) }==u.getString("sha"))
        val pm=ctx.packageManager
        val flags=PackageManager.GET_SIGNING_CERTIFICATES
        val installed=pm.getPackageInfo(ctx.packageName,flags)
        val apk=requireNotNull(pm.getPackageArchiveInfo(file.absolutePath,flags))
        kotlin.check(apk.packageName==ctx.packageName && apk.longVersionCode>installed.longVersionCode)
        val current=requireNotNull(installed.signingInfo).apkContentsSigners
        val next=requireNotNull(apk.signingInfo).apkContentsSigners
        if(current.isEmpty() || !current.contentEquals(next))
            throw Membership.Problem("امضای نسخه جدید با این نصب یکسان نیست. نصب متوقف شد.")
    }
    fun fetch(ctx:Context,u:JSONObject):File {
        val file=target(ctx,u)
        file.parentFile!!.mkdirs()
        if(file.isFile) {
            try { verify(ctx,file,u); return file } catch(_:Exception) { file.delete() }
        }
        val tag=u.getString("tag")
        require(Policy.rank(tag)>Policy.rank(VERSION))
        val tmp=File.createTempFile("download-", ".apk",file.parentFile)
        try {
            val req=Request.Builder().url("https://github.com/$REPO/releases/download/$tag/${file.name}").build()
            download.newCall(req).execute().use { response ->
                kotlin.check(response.isSuccessful)
                requireNotNull(response.body).byteStream().use { input ->
                    tmp.outputStream().use { output ->
                        val buf=ByteArray(65536)
                        var total=0L
                        while(true) {
                            val n=input.read(buf)
                            if(n<0) break
                            total+=n
                            require(total<=350_000_000)
                            output.write(buf,0,n)
                        }
                    }
                }
            }
            verify(ctx,tmp,u)
            kotlin.check(tmp.renameTo(file))
            return file
        } finally { tmp.delete() }
    }
    fun prefetch(ctx:Context) {
        val u=next() ?: return
        if(!ctx.getSystemService(ConnectivityManager::class.java)!!.isActiveNetworkMetered &&
            !target(ctx,u).isFile && ctx.cacheDir.usableSpace>800_000_000L) fetch(ctx,u)
    }
    fun install(ctx:Context,file:File) {
        val uri=FileProvider.getUriForFile(ctx,ctx.packageName+".upgrades",file)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
class UpgradeProvider : androidx.core.content.FileProvider()
