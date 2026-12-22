package com.murat.abiiptv

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun Home(status: String, open: (String) -> Unit) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(1000) } }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    val tr = Locale("tr", "TR")

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val w = minOf(maxWidth, maxHeight * (1672f / 941f))
        val u = w / 1672f
        val density = LocalDensity.current
        Box(Modifier.size(w, u * 941f)) {
            Image(painterResource(R.drawable.home), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)

            @Composable
            fun Spot(x: Int, y: Int, wd: Int, ht: Int, target: String, modifier: Modifier = Modifier) {
                var focused by remember { mutableStateOf(false) }
                Box(Modifier.offset(u * x.toFloat(), u * y.toFloat()).size(u * wd.toFloat(), u * ht.toFloat())
                    .then(modifier)
                    .onFocusChanged { focused = it.isFocused }
                    .border(3.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(u * 16f))
                    .background(if (focused) Color(0x33FFD36B) else Color.Transparent, RoundedCornerShape(u * 16f))
                    .clickable { open(target) })
            }
            @Composable
            fun Label(x: Int, y: Int, text: String, size: Float) {
                Text(text, Modifier.offset(u * x.toFloat(), u * y.toFloat()), color = Color(0xFFFFF3D6),
                    fontWeight = FontWeight.Bold, maxLines = 1, fontSize = with(density) { (u * size).toSp() })
            }

            val side = listOf("tv", "film", "dizi", "fav", "epg", "m3u", "spor", "sinema", "muzik", "oyun", "ayar")
            val tops = listOf(169, 248, 307, 366, 425, 485, 541, 592, 642, 691, 741)
            side.forEachIndexed { i, t -> Spot(17, tops[i], 287, if (i == 0) 70 else 52, t) }

            Spot(334, 484, 262, 188, "tv", Modifier.focusRequester(first))
            listOf("film" to 610, "dizi" to 877, "spor" to 1145, "sinema" to 1404).forEach { Spot(it.second, 488, 250, 184, it.first) }
            listOf("fav" to 334, "epg" to 570, "m3u" to 803, "muzik" to 1037, "oyun" to 1253, "ayar" to 1467)
                .forEach { Spot(it.second, 698, if (it.first == "ayar") 185 else 214, 117, it.first) }
            Spot(1492, 36, 62, 58, "ayar")
            Spot(1582, 36, 62, 58, "cikis")

            Label(934, 49, SimpleDateFormat("d MMMM yyyy EEEE", tr).format(now), 24f)
            Label(1255, 44, SimpleDateFormat("HH:mm", tr).format(now), 36f)
            Label(580, 872, status.ifBlank { "ABİ İPTV’ye hoş geldin" }, 21f)
        }
    }
}
