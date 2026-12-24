package com.v2ray.ang.brand

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.Instant

val Ink=Color(0xFF122455)
val Coral=Color(0xFFBA183B)
val Blue=Color(0xFF334FCD)
val Mint=Color(0xFF007460)
val Fog=Color(0xFF50608A)

@Composable
fun Sky() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.linearGradient(listOf(Color(0xFFE3E9FF),Color(0xFFD7F2FE),Color(0xFFE8E7FF))))
        fun glow(x:Float,y:Float,r:Float,c:Color) {
            val center=Offset(size.width*x,size.height*y)
            drawCircle(Brush.radialGradient(listOf(c,c.copy(alpha=0f)),center,size.width*r),size.width*r,center)
        }
        glow(.08f,.18f,.72f,Color(0x995881FF))
        glow(.95f,.36f,.62f,Color(0xAA5AE5F4))
        glow(.23f,.81f,.82f,Color(0x889484FF))
        glow(.83f,.92f,.58f,Color(0xBBFDFDFF))
    }
}

@Composable
fun Glass(modifier:Modifier=Modifier,selected:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    val shape=RoundedCornerShape(26.dp)
    val tint=if(selected) listOf(Color(0xFF3143A6),Color(0xFF335CCD)) else
        listOf(Color(0xEFFFFFFF),Color(0x92F9FBFF),Color(0xB2FFFFFF))
    Column(modifier.fillMaxWidth().shadow(if(selected) 6.dp else 2.dp,shape,
        ambientColor=Blue.copy(alpha=.18f),spotColor=Blue.copy(alpha=.18f))
        .clip(shape).background(Brush.linearGradient(tint))
        .border(1.dp,Brush.linearGradient(listOf(Color.White,Color(0x44FFFFFF),Color(0xDDFFFFFF))),shape),
        content=content)
}

@Composable
fun Usage(a:Account,now:Long) {
    val warp=a.warp
    val total=Policy.sum(a.used,warp)
    val low=Policy.lowVolume(total,a.limit)
    fun size(n:Long)=if(n<1073741824) "%.1f MB".format(n/1048576.0) else "%.2f GB".format(n/1073741824.0)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for((name,value) in listOf("اشتراک" to a.used,Control.option("warpLabel","وارپ").take(22) to warp)) {
            Column(Modifier.weight(1f).background(Blue.copy(.07f),RoundedCornerShape(16.dp)).padding(12.dp)) {
                Text(name,color=Fog,fontSize=12.sp)
                Text(size(value),color=Ink,fontSize=17.sp,fontWeight=FontWeight.Bold)
            }
        }
    }
    Text("مجموع مصرف   "+size(total)+if(a.limit>0L) "   از   "+size(a.limit) else "",
        Modifier.padding(vertical=9.dp),color=if(low) Coral else Ink,fontSize=13.sp)
    if(Control.option("meterUrl").isBlank()) Text("مصرف وارپ فقط روی این دستگاه",color=Fog,fontSize=11.sp)
    val soon=Policy.lowTime(a.expiry,now)
    val left=(a.limit-total).coerceAtLeast(0)
    val days=((a.expiry-now+86399)/86400).coerceAtLeast(0)
    val volume=when {
        a.limit==0L -> "نامحدود"
        left<1073741824L -> "%.0f MB".format(left/1048576.0)
        else -> "%.1f GB".format(left/1073741824.0)
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("حجم باقی‌مانده",fontSize=12.sp,color=Fog)
            Text(volume,fontWeight=FontWeight.Bold,fontSize=21.sp,color=if(low) Coral else Ink)
        }
        Box(Modifier.height(38.dp).width(1.dp).background(Ink.copy(.13f)))
        Column(Modifier.weight(1f).padding(start=18.dp)) {
            Text("زمان باقی‌مانده",fontSize=12.sp,color=Fog)
            Text(if(a.expiry==0L) "نامحدود" else "$days روز",fontWeight=FontWeight.Bold,
                fontSize=21.sp,color=if(soon) Coral else Ink)
        }
    }
    if(a.limit>0) {
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(Ink.copy(.09f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((left.toFloat()/a.limit).coerceIn(0f,1f))
                .background(if(low) Brush.horizontalGradient(listOf(Coral,Color(0xFFFF6067)))
                    else Brush.horizontalGradient(listOf(Blue,Color(0xFF8056EC)))))
        }
    }
    if(!a.active() || low || soon) {
        Text(if(!a.active()) "اشتراک فعال نیست" else "زمان تمدید اشتراک نزدیک است",
            Modifier.padding(top=8.dp),color=Coral,fontSize=13.sp)
    }
}

@Composable
fun PingBadge(ms:Long?,selected:Boolean,testing:Boolean) {
    val color=when {
        ms==null -> if(selected) Color.White else Fog
        ms<=0 || ms>350 -> if(selected) Color(0xFFFFC6CC) else Coral
        ms>170 -> if(selected) Color(0xFFFFE9A3) else Color(0xFF885000)
        else -> if(selected) Color(0xFFA5FFED) else Mint
    }
    val label=when {
        ms==null -> if(testing) "…" else "—"
        ms==0L -> "نامشخص"
        ms<0 -> "بی‌پاسخ"
        else -> "$ms ms"
    }
    Text(label,Modifier.clip(CircleShape).background(color.copy(.10f)).padding(horizontal=10.dp,vertical=5.dp),
        fontSize=12.sp,fontWeight=FontWeight.SemiBold,color=color)
}
