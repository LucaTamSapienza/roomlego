package it.roomlego

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

@Composable
internal fun DraftReview(ui: Ui, model: RoomModel, draft: Draft, sending: Boolean, send: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val close = { model.reviewDraft(null) }
    BackHandler { if (!ui.busy) close() }
    var selected by rememberSaveable(draft.requestId) { mutableIntStateOf(0) }
    if (sending) {
        CasaSheet(244.dp, collapsed = 204.dp, background = {
            DraftFrame(model, draft, selected, false)
        }, header = {
            Text("Ricostruzione in corso", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.headlineSmall)
        }) {
            Text("L’Edge elabora ${draft.count} scatti di ${draft.name}.", color = colors.onSurfaceVariant)
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                trackColor = colors.surfaceContainerHighest)
            Text("La pianta si aprirà appena pronta.", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    val saved = ui.captures.any { it.id == draft.requestId }
    var confirm by remember { mutableStateOf(false) }
    if (confirm) HomeDialog("Conservare una copia?", { confirm = false }) {
        Text("Le foto e i dati resteranno sul telefono anche dopo l’invio e la disconnessione. Puoi eliminarli da Scansioni salvate.")
        CasaButton("Salva copia", {
            confirm = false
            model.saveCapture(draft)
        }, Modifier.fillMaxWidth(), !ui.busy)
        TextButton({ confirm = false }) { Text("Annulla") }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EditorIcon(Icons.AutoMirrored.Filled.ArrowBack, "Torna alle stanze", !ui.busy, close)
            Text("Controlla il giro", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
            Text("${draft.count} scatti · ${draft.name}", color = colors.onSurfaceVariant)
            if (ui.failed) ui.message?.let {
                Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, color = colors.error)
            }
            Box(Modifier.fillMaxWidth().heightIn(max = 298.dp).aspectRatio(1.35f)
                .clip(MaterialTheme.shapes.large).background(colors.surfaceContainer)) {
                key(selected) { DraftFrame(model, draft, selected, false) }
                Text("${selected + 1} / ${draft.count}", Modifier.align(Alignment.BottomStart)
                    .padding(14.dp).background(Color.Black.copy(alpha = .8f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 7.dp), color = Color.White,
                    style = MaterialTheme.typography.labelMedium)
            }
            LazyRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                items(draft.count) { i ->
                    val shape = MaterialTheme.shapes.extraSmall
                    Box(Modifier.size(64.dp).clip(shape).background(colors.surfaceContainer)
                        .selectable(selected == i, role = Role.Tab) { selected = i }
                        .then(if (selected == i) Modifier.border(3.dp, colors.primary, shape) else Modifier)) {
                        DraftFrame(model, draft, i, true)
                    }
                }
            }
            val degrees = draft.closureDegrees
            val note = if (ui.failed || ui.busy) null else ui.message
            val feedback = note ?: degrees?.let { closureSummary(it, draft.partialClosure) }
            if (feedback != null) Text(feedback, style = MaterialTheme.typography.bodyMedium,
                color = if (degrees != null && degrees > 5) colors.error else colors.onSurfaceVariant)
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().clickable(enabled = !saved && !ui.busy) { confirm = true }
                .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 14.dp)) {
                    Text(if (saved) "Copia privata salvata" else "Conserva una copia",
                        style = MaterialTheme.typography.titleMedium)
                    Text(if (saved) "Solo su questo dispositivo" else "Altrimenti le foto saranno eliminate dopo l’invio.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                Switch(checked = saved, onCheckedChange = null, enabled = !ui.busy && !saved)
            }
        }
        CasaButton("Invia all’Edge", send, Modifier.fillMaxWidth().padding(vertical = 12.dp),
            !ui.busy, Icons.AutoMirrored.Filled.ArrowForward)
    }
}

@Composable
private fun DraftFrame(model: RoomModel, draft: Draft, index: Int, small: Boolean) {
    var loaded by remember { mutableStateOf(false) }
    val bitmap by produceState<Bitmap?>(null, draft.requestId, index) {
        value = model.draftImage(draft, index, small)
        loaded = true
    }
    val image = bitmap
    if (image != null) {
        Image(image.asImageBitmap(), "Scatto ${index + 1}", Modifier.fillMaxSize(),
            contentScale = if (small) ContentScale.Crop else ContentScale.Fit)
    } else if (loaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(if (small) "${index + 1}" else "Scatto non disponibile")
        }
    }
}
