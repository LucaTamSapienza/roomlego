package it.roomlego

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun Lab(ui: Ui, model: RoomModel) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) {
        if (it != null) model.export(it)
    }
    Title("Benchmark Lab")
    Text("Confronta Edge e Cloud Vision con gli stessi JPEG. La terza prova riduce il lato lungo a 960 px sul telefono.")
    if (ui.hasCsv) {
        OutlinedButton({ export.launch("roomlego-benchmark.csv") }, enabled = !ui.busy) {
            Text("Esporta tutte le misure · CSV")
        }
    }
    if (ui.servers.vision.isBlank()) {
        Text("Configura Cloud Vision in Server prima di iniziare.")
        return
    }
    val complete = ui.drafts.filter { it.count == FRAME_COUNT }
    var selected by remember { mutableStateOf<Draft?>(null) }
    var repeats by remember { mutableIntStateOf(1) }
    var network by remember { mutableStateOf(TrialNetwork.UNSPECIFIED) }
    var authorize by remember { mutableStateOf(false) }
    Text("Sorgente", style = MaterialTheme.typography.titleMedium)
    Text("Le prove Edge e Cloud usano solo bozze da 8 foto. I video da 16 fotogrammi sono esclusi.")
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
    Text("Rete di prova", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (choice in TrialNetwork.entries) {
            FilterChip(network == choice, { network = choice }, { Text(choice.label) }, enabled = !ui.busy)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
