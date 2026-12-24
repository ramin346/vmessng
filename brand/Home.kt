package com.v2ray.ang.brand

import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.MmkvManager as DB
import com.v2ray.ang.ui.mobile.main.MainActivity
import kotlinx.coroutines.*
import java.net.InetSocketAddress
import java.net.Socket
import android.os.SystemClock

@Composable
fun Home(host:MainActivity) {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(Guard.running()) }
    var rows by remember { mutableStateOf(Membership.profiles()) }
    var selected by remember { mutableStateOf(DB.getSelectServer()) }
    var info by remember { mutableStateOf(Membership.cached()) }
    var message by remember { mutableStateOf("") }
    val delays = remember { mutableStateMapOf<String,String>() }
    val vpn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK && Membership.allowed()) LauncherManager.startService(host)
        else message = "مجوز VPN یا اعتبار اشتراک را بررسی کن"
    }
    fun open(name:String) {
        runCatching { host.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/$name"))) }
            .onFailure { message = "تلگرام   @$name" }
    }
    fun refresh(connect:Boolean = false) {
        if(busy || Guard.running()) return
        busy = true
        message = ""
        val entered = input.trim().removeSuffix("/")
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val link = entered.ifEmpty { Membership.url().orEmpty() }
                    if(!Policy.valid(link)) return@withContext null
                    Membership.refresh(link,!connect || entered.isNotEmpty())
                }
                if(result == null) { message = "لینک ساب vmessprotocol را وارد کن"; return@launch }
                info = result
                if(!result.active()) { message = result.summary(); return@launch }
                input = ""
                rows = Membership.profiles()
                selected = DB.getSelectServer()
                if(connect && Membership.allowed()) {
                    val intent = VpnService.prepare(host)
                    if(intent == null) LauncherManager.startService(host) else vpn.launch(intent)
                    delay(2000)
                }
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { message = "دریافت اشتراک ناموفق بود. لینک، اعتبار و اینترنت را بررسی کن." }
            finally { busy = false }
        }
    }
    LaunchedEffect(Unit) {
        if(!Guard.running() && withContext(Dispatchers.IO){ Membership.url()!=null }) refresh()
        var last = SystemClock.elapsedRealtime()
        while(isActive) {
            delay(1500)
            running = Guard.running()
            info = Membership.cached()
            if(SystemClock.elapsedRealtime()-last >= 300000) {
                last = SystemClock.elapsedRealtime()
                if(!running && !busy && input.isBlank() && rows.isNotEmpty() &&
                    host.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) refresh()
            }
        }
    }
    Scaffold(modifier=Modifier.imePadding(),bottomBar={
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
            horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={open("v2rayvlessbot")}) { Text("خرید و تمدید") }
            TextButton(onClick={open("bilichilii_back")}) { Text("پشتیبانی") }
            Button(enabled=running || (!busy && rows.isNotEmpty() && input.isBlank()),onClick={
                if(running) LauncherManager.stopService(host) else refresh(true)
            }) { Text(if(running) "قطع" else "اتصال") }
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal=16.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item {
                Row(Modifier.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    androidx.compose.foundation.Image(
                        painter=androidx.compose.ui.res.painterResource(com.v2ray.ang.R.drawable.ic_vmess),
                        contentDescription=null,
                        modifier=Modifier.size(38.dp).background(
                            androidx.compose.ui.graphics.Color(0xFF29389C),
                            androidx.compose.foundation.shape.RoundedCornerShape(11.dp)
                        ).padding(2.dp).graphicsLayer { scaleX=1.55f; scaleY=1.55f }
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("vmessprotocol",style=MaterialTheme.typography.headlineSmall,
                        color=MaterialTheme.colorScheme.primary)
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(info?.summary() ?: "برای شروع، لینک اشتراکت را وارد کن")
                        info?.takeIf { it.limit>0 }?.let {
                            LinearProgressIndicator(progress={ (it.used.toFloat()/it.limit).coerceIn(0f,1f) },
                                modifier=Modifier.fillMaxWidth().padding(top=10.dp))
                        }
                    }
                }
                if(!running) {
                    OutlinedTextField(input,{input=it},singleLine=true,enabled=!busy,
                        visualTransformation=PasswordVisualTransformation(),
                        label={Text(if(rows.isEmpty()) "لینک اشتراک" else "تغییر اشتراک")},
                        modifier=Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        TextButton(enabled=!busy,onClick={refresh()}) { Text("دریافت و به‌روزرسانی") }
                        TextButton(enabled=!busy && rows.isNotEmpty(),onClick={
                            scope.launch {
                                busy=true
                                try {
                                    for((id,p) in rows) {
                                        val server=p.server ?: continue
                                        val port=p.serverPort?.toIntOrNull() ?: continue
                                        delays[id]=withContext(Dispatchers.IO) {
                                            runCatching {
                                                val t=SystemClock.elapsedRealtime()
                                                Socket().use { it.connect(InetSocketAddress(server,port),1800) }
                                                "${SystemClock.elapsedRealtime()-t} ms"
                                            }.getOrDefault("—")
                                        }
                                    }
                                } finally { busy=false }
                            }
                        }) { Text("تست TCP") }
                    }
                } else Text("VPN متصل است",Modifier.padding(10.dp))
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(message.isNotEmpty()) Text(message,color=MaterialTheme.colorScheme.error)
            }
            items(rows,key={it.first}) { (id,p) ->
                Card(colors=CardDefaults.cardColors(containerColor=if(id==selected)
                    MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(Modifier.fillMaxWidth().clickable(enabled=!busy && !running){
                        DB.setSelectServer(id); selected=id
                    }.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        RadioButton(selected=id==selected,onClick=null)
                        Text(p.remarks,Modifier.weight(1f).padding(horizontal=10.dp))
                        Text(delays[id] ?: p.configType.name,style=MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
