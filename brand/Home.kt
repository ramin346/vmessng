package com.v2ray.ang.brand

import android.content.Intent
import android.net.Uri
import com.v2ray.ang.ui.mobile.ScannerActivity
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.MmkvManager as DB
import com.v2ray.ang.ui.mobile.main.MainActivity
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun Home(host:MainActivity) {
    val scope=rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(Guard.running()) }
    var rows by remember { mutableStateOf(Membership.profiles()) }
    var selected by remember { mutableStateOf(DB.getSelectServer()) }
    var info by remember { mutableStateOf(Membership.cached()) }
    var message by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf(Control.current()) }
    var last by remember { mutableLongStateOf(Control.last()) }
    var now by remember { mutableLongStateOf(Instant.now().epochSecond) }
    var probe by remember { mutableStateOf<Job?>(null) }
    var testing by remember { mutableStateOf(false) }
    val delays=remember { mutableStateMapOf<String,Long>() }
    var update by remember { mutableStateOf(Updates.next()) }
    var updating by remember { mutableStateOf(false) }
    var appMessage by remember { mutableStateOf("") }
    val scanner=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if(result.resultCode==android.app.Activity.RESULT_OK) {
            val link=SubFormat.clean(result.data?.getStringExtra(ScannerActivity.SCAN_RESULT).orEmpty()).removeSuffix("/")
            input=if(Policy.valid(link)) link else ""
            message=if(input.isEmpty()) "کد اشتراک vmessprotocol معتبر نیست" else "برای تأیید، دریافت اشتراک را بزن"
            editing=true
        }
    }
    fun scan(gallery:Boolean) {
        scanner.launch(Intent(host,ScannerActivity::class.java).putExtra("gallery",gallery))
    }
    val vpn=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if(it.resultCode==android.app.Activity.RESULT_OK && Membership.allowed()) LauncherManager.startService(host)
        else message="مجوز VPN یا اعتبار اشتراک را بررسی کن"
    }
    fun open(name:String) {
        runCatching { host.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/$name"))) }
            .onFailure { message="تلگرام @$name" }
    }
    fun appUpdate(install:Boolean) {
        if(updating) return
        updating=true
        scope.launch {
            try {
                appMessage=""
                val file=withContext(Dispatchers.IO) {
                    if(install) Updates.fetch(host,requireNotNull(Updates.next()))
                    else { Updates.check(host,true); null }
                }
                update=Updates.next()
                if(file!=null) Updates.install(host,file)
                else if(update==null) appMessage="برنامه به‌روز است"
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { appMessage=(e as? Membership.Problem)?.notice ?: "بروزرسانی برنامه در دسترس نیست" }
            finally { updating=false }
        }
    }
    fun ping() {
        if(Guard.running() || testing || rows.isEmpty() || !Membership.allowed()) return
        delays.clear()
        testing=true
        probe=scope.launch {
            try { Latency.measure(host,rows) { key,ms -> delays[key]=ms } }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { message="تست اتصال کامل نشد" }
            finally { testing=false }
        }
    }
    fun refresh(connect:Boolean=false,manual:Boolean=false,pingOnly:Boolean=false) {
        if(busy || (connect && Guard.running())) return
        busy=true
        message=""
        val entered=if(manual) SubFormat.clean(input).removeSuffix("/") else ""
        scope.launch {
            try {
                probe?.cancelAndJoin()
                val result=withContext(Dispatchers.IO) {
                    if(manual) Control.pull()
                    Control.locked(host) {
                        val link=entered.ifEmpty { Membership.url().orEmpty() }
                        if(!Policy.valid(link)) return@locked null
                        Membership.refresh(host,link,!connect && !pingOnly,Guard.running())
                    }
                }
                notice=Control.current()
                if(result==null) { message="لینک اشتراک vmessprotocol را وارد کن"; return@launch }
                info=result
                if(!result.active()) { message=result.summary(); return@launch }
                if(manual) { input=""; editing=false }
                rows=Membership.profiles()
                selected=DB.getSelectServer()
                last=Control.last()
                if(connect && Membership.allowed()) {
                    val intent=VpnService.prepare(host)
                    if(intent==null) LauncherManager.startService(host) else vpn.launch(intent)
                    delay(2200)
                } else if(!Guard.running()) ping()
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { message=Membership.explain(e) }
            finally { busy=false }
        }
    }
    LaunchedEffect(Unit) {
        val ctx=host.applicationContext
        runCatching { Control.schedule(ctx) }
        launch(Dispatchers.IO) {
            runCatching { Updates.check(ctx) }
            runCatching { Updates.prefetch(ctx) }
        }
        launch {
            withContext(Dispatchers.IO) { Control.pull() }
            notice=Control.current()
            if(!busy && !editing && withContext(Dispatchers.IO){ Membership.url()!=null }) refresh()
        }
        var nextCheck=System.currentTimeMillis()+3600000L
        while(isActive) {
            delay(1500)
            running=Guard.running()
            now=Instant.now().epochSecond
            info=Membership.cached()
            notice=Control.current()
            if(update?.optString("tag")!=Updates.next()?.optString("tag")) update=Updates.next()
            if(!busy && last!=Control.last()) {
                last=Control.last()
                rows=Membership.profiles()
                selected=DB.getSelectServer()
            }
            if(System.currentTimeMillis()>nextCheck && !busy && !editing &&
                host.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                nextCheck=System.currentTimeMillis()+3600000L
                if(rows.isNotEmpty() && Control.due()) refresh()
            }
        }
    }
    val sorted=remember(rows) { derivedStateOf { rows.sortedBy { Policy.order(delays[it.first] ?: 0L) } } }
    val scheme=lightColorScheme(primary=Blue,onPrimary=Color.White,surface=Color(0xFFEFF4FF),
        onSurface=Ink,onSurfaceVariant=Fog,error=Coral,outline=Fog)
    MaterialTheme(colorScheme=scheme) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Box(Modifier.fillMaxSize()) {
                Sky()
                Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal=16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                        TextButton(onClick={open("bilichilii_back")}) { Text("پشتیبانی") }
                        Spacer(Modifier.weight(1f))
                        Text("vmessprotocol",color=Ink,fontWeight=FontWeight.Bold,fontSize=20.sp)
                        Spacer(Modifier.width(9.dp))
                        Image(androidx.compose.ui.res.painterResource(com.v2ray.ang.R.drawable.ic_vmess),null,
                            Modifier.size(38.dp).background(Color(0xFF29389C),RoundedCornerShape(13.dp))
                                .graphicsLayer { scaleX=1.5f; scaleY=1.5f })
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp),
                        contentPadding=PaddingValues(bottom=14.dp)) {
                        notice?.let { n ->
                            item("notice") {
                                Glass {
                                    Row(Modifier.padding(start=16.dp,end=6.dp,top=8.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("اطلاعیه",fontSize=13.sp,color=Blue,fontWeight=FontWeight.Bold)
                                            Text(n.text,color=Ink,fontSize=14.sp)
                                        }
                                        TextButton(onClick={DB.encodeSettings("dismissed",n.id);notice=null}) { Text("بستن") }
                                    }
                                }
                            }
                        }
                        if(update!=null) item("upgrade") {
                            Glass {
                                Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                                    Text("نسخه جدید  "+update?.optString("tag"),Modifier.weight(1f),color=Ink,fontSize=13.sp)
                                    Button(onClick={appUpdate(true)},enabled=!updating) { Text(if(updating) "در حال دریافت" else "بروزرسانی") }
                                }
                                if(updating) LinearProgressIndicator(Modifier.fillMaxWidth())
                                if(appMessage.isNotBlank()) Text(appMessage,Modifier.padding(12.dp),color=Coral)
                            }
                        }
                        item("account") {
                            Glass {
                                Column(Modifier.padding(horizontal=17.dp,vertical=14.dp)) {
                                    info?.let { Usage(it,now) } ?: Text("اشتراک من",fontWeight=FontWeight.Bold,color=Ink,fontSize=19.sp)
                                    if(rows.isEmpty() || editing) {
                                        Spacer(Modifier.height(8.dp))
                                        OutlinedTextField(input,{input=it},singleLine=true,enabled=!busy && !running,
                                            visualTransformation=PasswordVisualTransformation(),label={ Text("لینک اشتراک") },
                                            shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth())
                                        Row {
                                            TextButton(onClick={scan(false)},enabled=!busy && !running) { Text("اسکن QR") }
                                            TextButton(onClick={scan(true)},enabled=!busy && !running) { Text("از گالری") }
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth().padding(top=8.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Button(enabled=!busy && (!editing || !running),onClick={ refresh(manual=true) },
                                            contentPadding=PaddingValues(horizontal=14.dp)) {
                                            Text(if(rows.isEmpty() || editing) "دریافت اشتراک" else "↻  آپدیت ساب",fontSize=13.sp)
                                        }
                                        if(rows.isNotEmpty() && !running) TextButton(enabled=!busy,onClick={
                                            input=""; editing=!editing
                                        }) { Text(if(editing) "لغو" else "تغییر",fontSize=13.sp) }
                                        Spacer(Modifier.weight(1f))
                                        TextButton(onClick={open("v2rayvlessbot")}) { Text("خرید و تمدید",fontSize=13.sp) }
                                    }
                                    if(last>0) Text("آخرین بروزرسانی  "+Instant.ofEpochMilli(last)
                                        .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM/dd  HH:mm")),
                                        color=Fog,fontSize=12.sp)
                                    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top=8.dp))
                                    if(message.isNotEmpty()) Text(message,Modifier.padding(top=6.dp),color=Coral,fontSize=14.sp)
                                }
                            }
                        }
                        if(rows.isNotEmpty()) item("test") {
                            Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text("سرورها  ·  ${rows.size}",color=Ink,fontSize=18.sp,fontWeight=FontWeight.Bold)
                                Spacer(Modifier.weight(1f))
                                TextButton(enabled=!running && !busy && !editing,onClick={
                                    if(testing) probe?.cancel() else refresh(pingOnly=true)
                                }) { Text(if(testing) "توقف تست  ${delays.size}/${rows.size}" else "تست پینگ") }
                            }
                        }
                        items(sorted.value,key={it.first}) { (id,p) ->
                            val chosen=selected==id
                            Glass(Modifier.animateItem(),chosen) {
                                Row(Modifier.fillMaxWidth().clickable(enabled=!busy && !running && !editing) {
                                    DB.setSelectServer(id); selected=id
                                }.padding(horizontal=14.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
                                    Box(Modifier.size(34.dp).clip(CircleShape).background(if(chosen) Color.White.copy(.21f) else Blue.copy(.09f)),
                                        contentAlignment=Alignment.Center) {
                                        Text(if(chosen) "✓" else "V",
                                            color=if(chosen) Color.White else Blue,fontWeight=FontWeight.Bold)
                                    }
                                    Column(Modifier.weight(1f).padding(horizontal=11.dp)) {
                                        Text(p.remarks, color=if(chosen) Color.White else Ink,maxLines=2,
                                            overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold,fontSize=16.sp)
                                        val subtitle=if(p.configType.name=="AETHER") p.description.orEmpty() else p.configType.name
                                        if(subtitle.isNotBlank()) Text(subtitle,
                                            color=if(chosen) Color.White.copy(.8f) else Fog,fontSize=11.sp)
                                    }
                                    PingBadge(delays[id],chosen,testing)
                                }
                            }
                        }
                        item("version") {
                            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
                                TextButton(enabled=!updating,onClick={appUpdate(false)}) {
                                    Text(Updates.VERSION+"   ·   بررسی نسخه جدید",fontSize=13.sp)
                                }
                                if(update==null && appMessage.isNotBlank()) Text(appMessage,color=Ink)
                            }
                        }
                    }
                    Glass(Modifier.padding(vertical=8.dp)) {
                        Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable(enabled=running) { Guard.probe() }.padding(horizontal=6.dp)) {
                                val ms=remember(now,running) { if(running) Guard.ping() else 0L }
                                val state=when {
                                    !running -> "قطع"
                                    ms<0 -> "بدون پاسخ اینترنت"
                                    ms==0L -> "متصل · تست پینگ…"
                                    ms>350 -> "متصل · ضعیف · $ms ms"
                                    else -> "متصل · $ms ms"
                                }
                                Text(state,color=when {
                                    ms<0 -> Coral
                                    ms>350 -> Color(0xFF905900)
                                    ms>0 -> Mint
                                    else -> Fog
                                },fontWeight=FontWeight.Bold,fontSize=13.sp)
                                if(running) Text(remember(now){ Guard.traffic() },fontSize=11.sp,color=Ink)
                                Text(rows.find { it.first==selected }?.second?.remarks ?: "انتخاب سرور",color=Ink,
                                    maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=14.sp)
                            }
                            Button(enabled=running || (!busy && !editing && rows.isNotEmpty()),onClick={
                                if(running) LauncherManager.stopService(host) else refresh(connect=true)
                            },modifier=Modifier.height(50.dp),colors=ButtonDefaults.buttonColors(containerColor=if(running) Coral else Blue)) {
                                Text(if(running) "قطع اتصال" else "اتصال",fontWeight=FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
