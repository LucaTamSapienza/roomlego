package it.roomlego

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeading("Tempi mediani", "$ok di ${rows.size} invii riusciti · ${if (rows.first().synthetic) "test" else "foto private"}")
            for (target in Target.entries) {
                val total = medians[target] ?: continue
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(target.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(String.format(Locale.ITALY, "%.1f ms", total), style = MaterialTheme.typography.titleSmall)
                }
                LinearProgressIndicator(progress = { (total / max).toFloat() }, modifier = Modifier.fillMaxWidth(),
                    color = if (target == Target.EDGE) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Lab(ui: Ui, model: RoomModel) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {
        if (it != null) model.export(it)
    }
    BlueprintHeader("BENCHMARK LAB", "Edge e Cloud",
        "Confronta gli stessi 8 scatti su due server. Per la terza prova il telefono riduce le immagini a 960 px sul lato lungo.")
    if (ui.report.isNotEmpty()) TrialSummary(ui.report)
    if (ui.hasCsv) {
        OutlinedButton({ export.launch("roomlego-benchmark.csv") }, enabled = !ui.busy) {
            Text("Esporta tutte le misure · CSV")
        }
    }
    if (ui.servers.vision.isBlank()) {
        Text("Configura Cloud Vision in Server prima di iniziare.")
        return
    }
    val complete = ui.drafts.filter { it.mode == "assisted" && it.count == FRAME_COUNT }
    var selected by remember { mutableStateOf<Draft?>(null) }
    var repeats by remember { mutableIntStateOf(1) }
    var network by remember { mutableStateOf(TrialNetwork.UNSPECIFIED) }
    var authorize by remember { mutableStateOf(false) }
    SectionHeading("1   Scegli le foto", "Solo scansioni manuali da 8 scatti e immagini di test.")
    if (ui.demo) {
        FilterChip(selected == null, { selected = null }, { Text("8 immagini sintetiche") }, enabled = !ui.busy)
    }
    for (draft in complete) {
        FilterChip(selected == draft, { selected = draft },
            { Text("${draft.name} · ${if (draft.synthetic) "test" else "foto private"}") },
            enabled = !ui.busy)
    }
    if (!ui.demo && complete.isEmpty()) {
        Text("Completa le 8 foto manuali e apri il laboratorio prima di inviarle all’Edge.")
        return
    }
    SectionHeading("2   Rete e ripetizioni", "Indica la rete in uso. Ogni serie esegue tre invii.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (choice in TrialNetwork.entries) {
            FilterChip(network == choice, { network = choice }, { Text(choice.label) }, enabled = !ui.busy)
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (n in listOf(1, 5)) {
            FilterChip(repeats == n, { repeats = n }, { Text(if (n == 1) "1 serie" else "5 serie") }, enabled = !ui.busy)
        }
    }
    Button({ authorize = true }, Modifier.fillMaxWidth(), enabled = !ui.busy && (ui.demo || selected != null)) {
        Text("Avvia ${repeats * 3} prove")
    }
    if (authorize) {
        val privatePhotos = selected?.synthetic == false
        var consent by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { authorize = false },
            title = { Text(if (privatePhotos) "Autorizza le foto private" else "Invia immagini di test?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${selected?.name ?: "Immagini sintetiche"} · $repeats × 3 invii")
                    Text("Edge\n${ui.servers.edge}\nCloud Vision · originali e ridotte\n${ui.servers.vision}")
                    if (privatePhotos) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(consent, { consent = it })
                            Text("Confermo che le foto sono senza persone e autorizzo l’invio a entrambi i server.")
                        }
                    }
                }
            },
            confirmButton = {
                Button({
                    authorize = false
                    model.benchmark(selected, repeats, network)
                }, enabled = !privatePhotos || consent) { Text("Invia e misura") }
            },
            dismissButton = { TextButton({ authorize = false }) { Text("Annulla") } }
        )
    }
    ui.progress?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    if (ui.report.isNotEmpty()) SectionHeading("Singole prove", "Dalla più recente.")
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
