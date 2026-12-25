package com.opensro.mobile.delivery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private fun mb(n: Long) = (n + 999999) / 1000000

@Composable
internal fun GameDataGate(delivery: GameDelivery, url: String, content: @Composable () -> Unit) {
    LaunchedEffect(delivery) { delivery.start(url) }
    val p = delivery.progress
    if (p == null) {
        content()
        return
    }
    val gold = Color(0xFFFFCF78)
    Box(Modifier.fillMaxSize().background(Color(0xFF101722)).safeDrawingPadding(),
        contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 510.dp).verticalScroll(rememberScrollState()).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("SroEM", color = gold, style = MaterialTheme.typography.headlineMedium)
            Text(p.status, color = Color.White)
            if (p.files == 0) {
                LinearProgressIndicator(color = gold)
            } else {
                LinearProgressIndicator(
                    progress = { (p.done.toFloat() / p.transfer.coerceAtLeast(1)).coerceIn(0f,1f) },
                    modifier = Modifier.fillMaxWidth(), color = gold)
                Text("${p.count} / ${p.files} fișiere   ·   ${mb(p.done)} / ${mb(p.transfer)} MB", color = Color.White)
                Text("Pachete: ${mb(p.full)} MB   ·   Conținut decodat: ${mb(p.decoded)} MB",
                    color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                if (p.consent) {
                    Button(onClick = delivery::accept) {
                        Text("Descarcă ${mb(p.transfer - p.done)} MB")
                    }
                }
            }
        }
    }
}
