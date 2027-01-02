package it.roomlego

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

internal fun List<Measurement>.trialMedians(): Map<Target, Double> = filter {
    it.status == "200" && it.totalMs != null && it.totalMs.isFinite() && it.totalMs >= 0
}.groupBy { it.target }.mapValues { (_, rows) ->
    val times = rows.map { it.totalMs!! }.sorted()
    (times[(times.size - 1) / 2] + times[times.size / 2]) / 2
}

@Composable
private fun TrialSummary(rows: List<Measurement>) {
    val medians = remember(rows) { rows.trialMedians() }
    val max = (medians.values.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
    val ok = rows.count { it.status == "200" }
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Tempi mediani", style = MaterialTheme.typography.titleMedium)
            Text("$ok di ${rows.size} invii riusciti · ${if (rows.first().synthetic) "test" else "foto private"}")
            for (target in Target.entries) {
                val total = medians[target] ?: continue
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(target.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(String.format(Locale.ITALY, "%.1f ms", total), Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall)
                }
                LinearProgressIndicator(progress = { (total / max).toFloat() }, modifier = Modifier.fillMaxWidth(),
                    color = if (target == Target.EDGE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
fun Lab(ui: Ui, model: RoomModel) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {
        if (it != null) model.export(it)
    }
    var details by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf(ui.report.isEmpty()) }
    ui.progress?.let {
        Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.primary)
    }
    LaunchedEffect(ui.busy, ui.report.isEmpty()) {
        if (!ui.busy && ui.report.isEmpty()) setup = true
    }
    if (ui.report.isNotEmpty()) {
        TrialSummary(ui.report)
        TextButton({ details = !details }) { Text(if (details) "Nascondi prove" else "Singole prove") }
    }
    if (ui.hasCsv) {
        OutlinedButton({ export.launch("roomlego-benchmark.csv") }, enabled = !ui.busy) { Text("Esporta CSV") }
    }
    if (ui.servers.vision.isBlank()) {
        Text("Configura Cloud Vision nelle impostazioni per iniziare.")
    } else if (!ui.busy) {
        if (ui.report.isNotEmpty()) {
            TextButton({ setup = !setup }) { Text(if (setup) "Chiudi configurazione" else "Nuova prova") }
        }
        if (setup) TrialSetup(ui, model) {
            setup = false
            details = false
        }
    }
    if (!details) return
    for (row in ui.report.asReversed()) {
        HorizontalDivider()
        Text("${row.repeat} · ${row.target.label} · ${if (row.synthetic) "test" else "privata"}",
            style = MaterialTheme.typography.titleMedium)
        if (row.status == "200") {
            val total = String.format(Locale.ITALY, "%.1f", row.totalMs)
            Text("$total ms · ${row.sent} B inviati · ${row.received} B ricevuti")
            val resize = String.format(Locale.ITALY, "%.1f", row.resizeMs)
            Text("${row.backend} · riduzione $resize ms · ${if (row.firstInference == "1") "prima inferenza" else "successiva"}",
                style = MaterialTheme.typography.bodyMedium)
        } else Text("Errore · ${row.status}", color = MaterialTheme.colorScheme.error)
    }
}

internal fun List<Draft>.availableForTrials(home: Ui): List<Draft> {
    val allowed = home.buildings.filter { home.uid in it.members }.mapTo(mutableSetOf()) { it.buildingId }
    return filter { it.scope == home.scope && it.count == FRAME_COUNT && it.buildingId in allowed }
}

@Composable
private fun TrialSetup(ui: Ui, model: RoomModel, started: () -> Unit) {
    val complete = ui.drafts.filter { it.count == FRAME_COUNT }
    if (!ui.demo && complete.isEmpty()) {
        Text("Scatta 8 foto manuali e torna qui prima di inviarle.")
        return
    }
    var selected by remember { mutableStateOf<Draft?>(null) }
    var repeats by remember { mutableIntStateOf(1) }
    var network by remember { mutableStateOf(TrialNetwork.UNSPECIFIED) }
    var authorize by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    fun label(draft: Draft): String {
        if (ui.detail != null) return draft.name
        val building = ui.buildings.find { it.buildingId == draft.buildingId }
        return "${building?.name.orEmpty()} · ${draft.name}"
    }
    val source = selected?.let(::label) ?: if (ui.demo) "Immagini di test" else "Scegli una bozza"
    Text("Confronta Edge e Cloud con 8 foto.")
    PlanRow("Scansione", source, scanCameraIcon, true) { choosing = true }
    if (choosing) HomeDialog("Scegli le foto", { choosing = false }) {
        if (ui.demo) TextButton({
            selected = null
            choosing = false
        }) { Text("Immagini di test") }
        for (draft in complete) {
            TextButton({
                selected = draft
                choosing = false
            }) { Text("${label(draft)} · ${if (draft.synthetic) "test" else "foto private"}") }
        }
        TextButton({ choosing = false }) { Text("Annulla") }
    }
    var chooseNetwork by remember { mutableStateOf(false) }
    var chooseRepeats by remember { mutableStateOf(false) }
    PlanRow("Tipo di rete", network.label, NetworkIcon, true) { chooseNetwork = true }
    PlanRow("Ripetizioni", if (repeats == 1) "1 serie" else "5 serie", RotateIcon, true) { chooseRepeats = true }
    if (chooseNetwork) HomeDialog("Rete in uso", { chooseNetwork = false }) {
        Column(Modifier.selectableGroup()) {
            for (choice in TrialNetwork.entries) {
                TrialOption(choice.label, choice == network) {
                    network = choice
                    chooseNetwork = false
                }
            }
        }
        TextButton({ chooseNetwork = false }) { Text("Annulla") }
    }
    if (chooseRepeats) HomeDialog("Numero di serie", { chooseRepeats = false }) {
        Column(Modifier.selectableGroup()) {
            for (n in listOf(1, 5)) {
                TrialOption(if (n == 1) "1 serie" else "5 serie", repeats == n) {
                    repeats = n
                    chooseRepeats = false
                }
            }
        }
        TextButton({ chooseRepeats = false }) { Text("Annulla") }
    }
    CasaButton("Avvia ${repeats * 3} prove", {
        if (ui.demo || selected != null) authorize = true else choosing = true
    }, Modifier.fillMaxWidth())
    TextButton({ help = !help }) { Text(if (help) "Nascondi dettagli" else "Come funziona") }
    if (help) Text("Ogni serie invia le foto a Edge e Cloud Vision, poi le riduce a 960 px sul lato lungo e le invia di nuovo a Cloud Vision.")
    if (authorize) {
        val privatePhotos = selected?.synthetic == false
        var consent by remember { mutableStateOf(false) }
        HomeDialog("Inviare le foto?", { authorize = false }) {
            Text("$source · ${repeats * 3} invii")
            Text("Edge\n${ui.servers.edge}\nCloud Vision · originali e ridotte\n${ui.servers.vision}")
            if (privatePhotos) {
                Row(Modifier.fillMaxWidth().toggleable(consent, role = Role.Checkbox) { consent = it },
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(consent, null)
                    Text("Confermo che le foto sono senza persone e autorizzo l’invio a entrambi i server.")
                }
            }
            Button({
                authorize = false
                started()
                model.benchmark(selected, repeats, network)
            }, Modifier.fillMaxWidth(), enabled = !privatePhotos || consent) { Text("Invia e misura") }
            TextButton({ authorize = false }) { Text("Annulla") }
        }
    }
}

@Composable
private fun TrialOption(label: String, selected: Boolean, select: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected, role = Role.RadioButton, onClick = select),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected, null)
        Text(label)
    }
}
