package com.murat.abiiptv

import android.media.MediaPlayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun Intro(onDone: () -> Unit) {
    val context = LocalContext.current
    val progress = remember { Animatable(0f) }
    val gold = Color(0xFFE2BE70)
    DisposableEffect(Unit) {
        val sound = MediaPlayer.create(context, R.raw.intro)
        sound?.start()
        onDispose { sound?.release() }
    }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(1800))
        delay(2200)
        onDone()
    }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable { }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = progress.value }
            .background(Brush.radialGradient(listOf(Color(0xFF2A2110), Color.Black))))
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.graphicsLayer {
            alpha = progress.value
            scaleX = 0.85f + 0.15f * progress.value
            scaleY = scaleX
        }) {
            Text("ABİ İPTV", color = gold, fontSize = 58.sp, letterSpacing = 8.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Box(Modifier.width(260.dp).height(1.dp).background(gold))
            Spacer(Modifier.height(14.dp))
            Text("MURAT CENGİZ", color = Color.White, fontSize = 18.sp, letterSpacing = 6.sp)
        }
    }
}
