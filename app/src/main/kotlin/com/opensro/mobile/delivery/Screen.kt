package com.opensro.mobile.delivery

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.opensro.mobile.ui.OpenSroTheme
import com.opensro.mobile.ui.SroColors

internal const val TERMS_VERSION = 1
private const val terms = """Prin instalarea și utilizarea aplicației SroEM Mobile, acceptați următorii termeni:

1. Natura serviciului. SroEM este un server de joc privat, oferit gratuit și întreținut din donații voluntare. Aplicația și jocul sunt furnizate „ca atare", fără garanții de niciun fel privind disponibilitatea, continuitatea sau funcționarea fără erori.
2. Limitarea răspunderii. Nu ne asumăm răspunderea pentru nicio pierdere sau prejudiciu rezultat din utilizarea sau din imposibilitatea utilizării jocului, inclusiv pierderea contului, a personajelor, a obiectelor virtuale sau a progresului, indiferent de cauză: întreruperi, erori tehnice, opriri ale serverului ori alte situații similare.
3. Contul de utilizator. Sunteți responsabil pentru păstrarea confidențialității datelor de acces. Nu răspundem pentru accesarea contului de către terți ca urmare a neglijenței dumneavoastră.
4. Reguli de conduită. Sunt interzise utilizarea programelor sau a metodelor de trișare, exploatarea erorilor jocului și orice comportament care afectează experiența celorlalți jucători. Încălcarea regulilor poate duce la suspendarea sau la ștergerea contului, fără notificare prealabilă.
5. Donații. Donațiile sunt voluntare și nerambursabile. Acestea nu conferă avantaje în joc și nu garantează continuitatea serviciului.
6. Drepturi de proprietate intelectuală. SroEM este un proiect neoficial, fără afiliere cu deținătorii drepturilor asupra jocului Silkroad Online. Motorul jocului este OpenSRO, software liber publicat sub licența AGPL.
7. Date cu caracter personal. Aplicația nu colectează date cu caracter personal în afara celor strict necesare pentru funcționarea contului de joc.
8. Modificarea termenilor. Ne rezervăm dreptul de a modifica acești termeni în orice moment. Continuarea utilizării aplicației după modificare constituie acceptarea noilor termeni."""
private const val intro = "Bine ai venit pe SroEM! Un server clasic de Silkroad Online (Cap 90), tradus în română și deschis tuturor. Călătorește pe Drumul Mătăsii, negustorește și luptă alături de jucători din toată țara."
private const val warning = "Sunteți pe date mobile. Descărcarea are aproximativ 1,9 GB și poate consuma semnificativ din traficul inclus în abonament. Vă recomandăm conectarea la o rețea Wi-Fi."
private fun mb(n: Long) = (n.coerceAtLeast(0) + 999999) / 1000000

@Composable
private fun Frame(title: String, body: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(
        listOf(SroColors.SurfaceHigh, SroColors.Background), radius = 1450f
    )).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 780.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("SILKROAD", letterSpacing = 5.sp, color = SroColors.GoldPrimary,
                style = MaterialTheme.typography.labelMedium)
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                color = SroColors.TextPrimary, textAlign = TextAlign.Center)
            body()
        }
    }
}

@Composable
private fun Welcome(delivery: GameDelivery) {
    val activity = LocalActivity.current
    var reading by rememberSaveable { mutableStateOf(false) }
    if (!reading) {
        Frame("SroEM") {
            Text(intro, Modifier.widthIn(max = 550.dp).weight(1f, fill = false)
                .verticalScroll(rememberScrollState()).padding(vertical = 10.dp),
                color = SroColors.TextPrimary, textAlign = TextAlign.Center, lineHeight = 24.sp)
            Button(onClick = { reading = true }) { Text("Termeni și condiții") }
        }
    } else {
        Frame("Termeni și condiții — SroEM") {
            Surface(Modifier.weight(1f), shape = MaterialTheme.shapes.medium, color = SroColors.Surface) {
                Text(terms, Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium, color = SroColors.TextPrimary, lineHeight = 21.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(onClick = { activity?.finishAndRemoveTask() }) { Text("Nu accept") }
                Button(onClick = delivery::agree) { Text("Am citit și accept") }
            }
        }
    }
}

@Composable
private fun ModeCard(title: String, detail: String, recommended: Boolean, click: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = if (recommended) SroColors.SurfaceHigh else SroColors.Surface,
        shape = MaterialTheme.shapes.large) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(detail, style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp,
                color = SroColors.TextPrimary)
            if (recommended) Button(onClick = click, modifier = Modifier.fillMaxWidth()) {
                Text(title, textAlign = TextAlign.Center)
            } else OutlinedButton(onClick = click, modifier = Modifier.fillMaxWidth()) { Text(title) }
        }
    }
}

@Composable
private fun Choose(delivery: GameDelivery, url: String) {
    Frame("Cum doriți să jucați?") {
        Row(Modifier.weight(1f).heightIn(max = 260.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.weight(1f)) {
                ModeCard("Joacă direct", "Intrați imediat în joc. Fișierele se descarcă pe parcurs, în timpul jocului; pe o conexiune slabă pot apărea pauze și întreruperi.", false) { delivery.select(false,url) }
            }
            Box(Modifier.weight(1f)) {
                ModeCard("Descarcă jocul (recomandat)", "Descărcați o singură dată aproximativ 1,9 GB, iar jocul rulează apoi din memoria telefonului: fără întreruperi cauzate de conexiunea slabă și fără consum suplimentar de date.", true) { delivery.select(true,url) }
            }
        }
    }
}

@Composable
private fun Transfer(p: Progress, delivery: GameDelivery) {
    Frame("SroEM") {
        Column(Modifier.widthIn(max = 510.dp).weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(p.status, color = SroColors.TextPrimary)
            if (p.files == 0) LinearProgressIndicator() else {
                LinearProgressIndicator(
                    progress = { (p.done.toFloat() / p.transfer.coerceAtLeast(1)).coerceIn(0f,1f) },
                    modifier = Modifier.fillMaxWidth())
                Text("${p.count} / ${p.files} fișiere   ·   ${mb(p.done)} / ${mb(p.transfer)} MB",
                    color = SroColors.TextPrimary)
                Text("Pachete: ${mb(p.full)} MB   ·   Conținut decodat: ${mb(p.decoded)} MB",
                    color = SroColors.TextMuted, style = MaterialTheme.typography.bodySmall)
            }
            Button(enabled = p.ready && !p.consent, onClick = delivery::playEarly) {
                Text("Joacă în timpul descărcării")
            }
        }
    }
}

@Composable
internal fun GameDataGate(delivery: GameDelivery, url: String, content: @Composable () -> Unit) {
    OpenSroTheme {
        if (!delivery.accepted) {
            Welcome(delivery)
            return@OpenSroTheme
        }
        if (delivery.downloadMode == null) {
            Choose(delivery,url)
            return@OpenSroTheme
        }
        LaunchedEffect(delivery) { delivery.start(url) }
        val p = delivery.progress
        if (delivery.playing) content() else if (p != null) Transfer(p,delivery)
        if (p?.consent == true) {
            val decline = { delivery.select(false,url) }
            val left = mb(p.transfer - p.done)
            val message = if (left in 1850L..1949L) warning else
                warning.replace("aproximativ 1,9 GB", "aproximativ $left MB")
            AlertDialog(onDismissRequest = decline,
                title = { Text("Date mobile · $left MB") },
                text = { Text(message, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { Button(onClick = delivery::accept) { Text("Descarcă acum") } },
                dismissButton = { TextButton(onClick = decline) { Text("Mai târziu") } })
        }
    }
}
