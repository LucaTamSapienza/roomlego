package it.roomlego

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.core.graphics.createBitmap
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.math.BigDecimal

internal fun field(value: Double) = BigDecimal.valueOf(value).setScale(3, java.math.RoundingMode.HALF_UP)
    .stripTrailingZeros().toPlainString().replace('.', ',')

// Preserve unedited values at their original precision.
private fun measure(input: String, original: Double?) =
    if (original != null && field(original) == input) original else meters(input)

internal fun Floorplan.description(target: PlanElement): String = when (target) {
    is PlanElement.Wall -> "${number(geometry.length(target.id))} m"
    is PlanElement.Aperture -> opening(target).let {
        "Centro ${number(it.offsetM)} m · Larghezza ${number(it.widthM)} m"
    }
    is PlanElement.Item -> item(target).let {
        "X ${number(it.xM)} · Y ${number(it.yM)} m · ${number(it.wM)} × ${number(it.dM)} × ${number(it.hM)} m"
    }
}

@Composable
internal fun ElementList(
    plan: Floorplan, selected: PlanElement?, invalid: Set<PlanElement>, editable: Boolean, duplicates: Int,
    close: () -> Unit, select: (PlanElement) -> Unit, review: () -> Unit, clear: () -> Unit,
    clearFurniture: () -> Unit, batch: BatchActions, furnitureFirst: Boolean = false
) {
    val chosen = batch.items
    val multiple = chosen != null
    val targets = remember(plan, multiple) {
        if (multiple) plan.targets().filterNot { it is PlanElement.Wall } else plan.targets()
    }
    val sections = if (multiple) listOf("Tutti", "Aperture", "Arredi") else listOf("Tutti", "Pareti", "Aperture", "Arredi")
    var section by remember(multiple, furnitureFirst) { mutableIntStateOf(if (furnitureFirst) sections.lastIndex else 0) }
    val filtered = remember(targets, section) {
        when (sections[section]) {
            "Pareti" -> targets.filterIsInstance<PlanElement.Wall>()
            "Aperture" -> targets.filterIsInstance<PlanElement.Aperture>()
            "Arredi" -> targets.filterIsInstance<PlanElement.Item>()
            else -> targets
        }
    }
    val canClear = editable && plan.roomName.startsWith("TEST ·") && plan.openings.isNotEmpty()
    val canClearFurniture = editable && plan.furniture.isNotEmpty()
    val colors = MaterialTheme.colorScheme
    EditorPage(
        if (multiple) "${chosen.size} selezionati" else "Elementi",
        plan.objectCounts(), close,
        actions = {
            if (!multiple && (duplicates > 0 || canClear || canClearFurniture)) {
                EditorMenu { dismiss ->
                    if (duplicates > 0) EditorMenuItem("Doppioni · $duplicates", dismiss, action = review)
                    if (canClearFurniture) {
                        EditorMenuItem("Rimuovi tutti gli arredi", dismiss, destructive = true, action = clearFurniture)
                    }
                    if (canClear) {
                        EditorMenuItem("Rimuovi tutte le aperture", dismiss, destructive = true, action = clear)
                    }
                }
            }
        }
    ) {
        EditorChoice(sections[section], sections) { section = it }
        key(multiple, section) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (filtered.isEmpty()) item {
                    Text("Nessun elemento in questa sezione.", style = MaterialTheme.typography.bodyLarge)
                }
                items(filtered) { target ->
                    val warning = when {
                        target in invalid -> "Da correggere"
                        target is PlanElement.Item && plan.item(target).needsReview -> "Da verificare"
                        target is PlanElement.Aperture && plan.opening(target).needsReview -> "Da verificare"
                        else -> null
                    }
                    val active = if (chosen != null) target in chosen else target == selected
                    val click = if (multiple) {
                        Modifier.toggleable(active, role = Role.Checkbox) { batch.toggle(target) }
                    } else {
                        Modifier.clickable { select(target) }.semantics { this.selected = active }
                    }
                    Surface(click.fillMaxWidth(), shape = MaterialTheme.shapes.small,
                        color = if (active) colors.secondaryContainer else colors.surfaceContainer,
                        contentColor = if (active) colors.onSecondaryContainer else colors.onSurface) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (multiple) Checkbox(active, onCheckedChange = null, modifier = Modifier.padding(end = 10.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(plan.label(target), style = MaterialTheme.typography.titleMedium)
                                Text(plan.description(target), style = MaterialTheme.typography.editorMetric,
                                    color = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant)
                                if (warning != null) Text(warning, color = colors.error, style = MaterialTheme.typography.editorAction)
                            }
                            if (!multiple) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                        }
                    }
                }
            }
        }
        if (multiple || editable && targets.any { it !is PlanElement.Wall }) {
            CasaButton(if (multiple) "Fine" else "Seleziona più",
                if (multiple) close else batch.begin, Modifier.fillMaxWidth().padding(bottom = 12.dp))
        }
    }
}

@Composable
internal fun DuplicateReview(
    duplicates: List<FurnitureDuplicate>, close: () -> Unit, apply: (Set<String>) -> Unit
) {
    var index by remember { mutableIntStateOf(0) }
    var removals by remember { mutableStateOf(emptySet<String>()) }
    val pair = duplicates.getOrNull(index)
    val colors = MaterialTheme.colorScheme
    val progress = if (pair != null) "Coppia ${index + 1} di ${duplicates.size}" else "Rimozioni · ${removals.size}"
    EditorPage("Possibili doppioni", progress, close) {
        key(index) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (index == 0) {
                    EditorAction("Seleziona tutti i suggerimenti", {
                        removals = duplicates.map { it.remove.id }.toSet()
                        index = duplicates.size
                    }, Modifier.fillMaxWidth())
                }
                if (pair != null) {
                    Text("${number(pair.overlap * 100)}% in comune",
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
                    DuplicateDetails("Da conservare", pair.keep)
                    DuplicateDetails("Possibile doppione", pair.remove)
                } else {
                    if (removals.isEmpty()) Text("Nessun arredo da rimuovere.")
                    for (match in duplicates.filter { it.remove.id in removals }) {
                        val item = match.remove
                        Text("${item.name} · ${directions.getValue(item.wallId)} · X ${number(item.xM)} · Y ${number(item.yM)} m",
                            style = MaterialTheme.typography.editorMetric)
                    }
                    if (removals.isNotEmpty()) Text("Puoi ripristinare gli arredi finché resti nell’editor.",
                        color = colors.onSurfaceVariant)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pair != null) {
                EditorAction("Tieni entrambi", { index++ }, Modifier.weight(1f))
                EditorAction("Rimuovi il secondo", {
                    removals = removals + pair.remove.id
                    index++
                }, Modifier.weight(1f), primary = true)
            } else {
                if (removals.isEmpty()) EditorAction("Chiudi", close, Modifier.weight(1f))
                if (removals.isNotEmpty()) {
                    EditorAction("Rimuovi ${removals.size}", { apply(removals) }, Modifier.weight(1f), primary = true)
                }
            }
        }
    }
}

@Composable
private fun DuplicateDetails(label: String, item: Furniture) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = colors.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, color = colors.primary, style = MaterialTheme.typography.editorAction)
            Text("${item.name} · ${directions.getValue(item.wallId)}", style = MaterialTheme.typography.titleMedium)
            Text("X ${number(item.xM)} · Y ${number(item.yM)} m · Punteggio ${field(item.confidence)}",
                style = MaterialTheme.typography.editorMetric)
            Text("${number(item.wM)} × ${number(item.dM)} × ${number(item.hM)} m",
                style = MaterialTheme.typography.editorMetric)
        }
    }
}

@Composable
private fun MeasureForm(
    title: String, subtitle: String, close: () -> Unit, valid: Boolean, apply: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    EditorPage(title, subtitle, close) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        CasaButton("Applica", apply, Modifier.fillMaxWidth().padding(bottom = 12.dp), valid)
    }
}

@Composable
private fun MeasurePair(
    first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val minWidth = 272.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth >= minWidth) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun MeasureHeading(label: String) {
    Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun WallField(shape: Geometry, wall: String, select: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ menu = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.small, contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text("${directions.getValue(wall)} · ${number(shape.length(wall))} m", Modifier.weight(1f))
            Icon(Icons.Default.KeyboardArrowDown, null)
        }
        DropdownMenu(menu, { menu = false }) {
            for ((id, name) in directions) {
                DropdownMenuItem(text = { Text("$name · ${number(shape.length(id))} m") },
                    onClick = { select(id); menu = false })
            }
        }
    }
    Text("Centro dall’inizio della parete, in senso orario.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun RoomDimensions(plan: Floorplan, close: () -> Unit, save: (Floorplan) -> Unit) {
    var width by remember { mutableStateOf(field(plan.geometry.widthM)) }
    var depth by remember { mutableStateOf(field(plan.geometry.depthM)) }
    val w = measure(width, plan.geometry.widthM)
    val d = measure(depth, plan.geometry.depthM)
    val resized = if (w != null && d != null) plan.resize(w, d) else null
    MeasureForm("Misure della stanza", plan.roomName, close, resized != null, { resized?.let(save) }) {
        MeasureHeading("Dimensioni")
        MeasurePair(
            { modifier -> Dimension("Larghezza", width, modifier) { width = it } },
            { modifier -> Dimension("Profondità", depth, modifier) { depth = it } }
        )
        val colors = MaterialTheme.colorScheme
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = colors.surfaceContainer) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Superficie", style = MaterialTheme.typography.editorMetric, color = colors.onSurfaceVariant)
                Text(resized?.let { "${number(it.geometry.areaM2)} m²" } ?: "—",
                    style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"))
                if (resized == null) {
                    Text("Inserisci misure valide.", color = colors.error)
                } else if (resized.invalidTargets().isNotEmpty()) {
                    Text("Controlla gli elementi in rosso dopo il ridimensionamento.", color = colors.error)
                }
            }
        }
    }
}

@Composable
internal fun KindChoices(kind: OpeningKind, choose: (OpeningKind) -> Unit) {
    val kinds = OpeningKind.entries
    val labels = kinds.map { if (it == OpeningKind.DOOR) "Porta con anta" else it.label }
    EditorChoice(labels[kind.ordinal], labels) { choose(kinds[it]) }
}

@Composable
internal fun OpeningDialog(plan: Floorplan, current: Opening, close: () -> Unit, save: (Opening) -> Unit) {
    var kind by remember { mutableStateOf(current.kind) }
    var wall by remember { mutableStateOf(current.wallId) }
    var center by remember { mutableStateOf(field(current.offsetM)) }
    var width by remember { mutableStateOf(field(current.widthM)) }
    val offset = measure(center, current.offsetM)
    val span = measure(width, current.widthM)
    val next = if (offset != null && span != null) current.asKind(kind).copy(
        wallId = wall, offsetM = offset, widthM = span, needsReview = false
    ) else null
    val valid = next != null && PlanElement.Aperture(current.id) !in plan.replace(next).invalidTargets()
    MeasureForm("Apertura", plan.roomName, close, valid, { next?.let(save) }) {
        KindChoices(kind) { kind = it }
        WallField(plan.geometry, wall) { wall = it }
        MeasurePair(
            { modifier -> Dimension("Centro", center, modifier) { center = it } },
            { modifier -> Dimension("Larghezza", width, modifier) { width = it } }
        )
        if (!valid) {
            Text("Verifica le misure e lascia spazio tra le aperture.", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
internal fun QuickCatalog(enabled: Boolean, choose: (String) -> Unit, opening: () -> Unit) {
    val items = listOf("sofa" to "Divano", "coffee_table" to "Tavolino", "armchair" to "Poltrona",
        "plant" to "Pianta", "floor_lamp" to "Lampada", null to "Porta")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in items.chunked(3)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((id, name) in row) {
                    Surface(onClick = { if (id == null) opening() else choose(id) },
                        enabled = id == null || enabled, modifier = Modifier.weight(1f).heightIn(min = 93.dp),
                        shape = RoundedCornerShape(15.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = if (enabled || id == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) {
                        Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            if (id == null) Icon(DoorIcon, null, Modifier.size(44.dp))
                            else CatalogSymbol(id, Modifier.size(width = 72.dp, height = 52.dp))
                            Spacer(Modifier.height(6.dp))
                            Text(name, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogSymbol(id: String, modifier: Modifier) {
    val spec = furnitureCatalog.getValue(id)
    Box(modifier.drawWithCache {
        val width = size.width.toInt().coerceAtLeast(1)
        val height = size.height.toInt().coerceAtLeast(1)
        val image = createBitmap(width, height)
        val projection = CasaProjection(spec, width.toDouble(), height.toDouble())
        CasaPainter(android.graphics.Canvas(image), projection, density).drawSample(id, spec)
        val sample = image.asImageBitmap()
        onDrawBehind { drawImage(sample) }
    })
}

@Composable
internal fun FurniturePicker(close: () -> Unit, choose: (String) -> Unit) {
    var group by remember { mutableStateOf(FurnitureGroup.CLASSROOM) }
    var query by remember { mutableStateOf("") }
    val entries = remember(query, group) {
        val search = query.trim()
        furnitureCatalog.filter { (id, spec) ->
            if (query.isBlank()) spec.group == group
            else spec.name.contains(search, ignoreCase = true) ||
                id.replace('_', ' ').contains(search, ignoreCase = true)
        }.keys.toList()
    }
    val colors = MaterialTheme.colorScheme
    EditorPage("Catalogo arredi", "${entries.size} risultati", close) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            label = { Text("Cerca arredi") }, modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) EditorIcon(Icons.Default.Close, "Cancella ricerca") { query = "" }
            },
            shape = MaterialTheme.shapes.small
        )
        EditorChoice(if (query.isBlank()) group.label else "Tutte le categorie", FurnitureGroup.entries.map { it.label }) {
            group = FurnitureGroup.entries[it]
            query = ""
        }
        if (entries.isEmpty()) Text("Prova un altro nome o cancella la ricerca.", style = MaterialTheme.typography.bodyLarge)
        key(group, query) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(132.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(entries, key = { it }) { id ->
                    val spec = furnitureCatalog.getValue(id)
                    Surface(onClick = { choose(id) }, shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            CatalogSymbol(id, Modifier.size(width = 84.dp, height = 58.dp))
                            Text(spec.name, style = MaterialTheme.typography.editorAction, textAlign = TextAlign.Center)
                            Text("${field(spec.width)} × ${field(spec.depth)} × ${field(spec.height)} m",
                                style = MaterialTheme.typography.editorMetric, color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FurnitureDialog(
    plan: Floorplan, current: Furniture?, initialWall: String?, id: String, close: () -> Unit,
    save: (Floorplan) -> Unit
) {
    val shape = plan.geometry
    var initial by remember { mutableStateOf(current) }
    var choosing by remember { mutableStateOf(current == null) }
    if (choosing) {
        FurniturePicker(close = { if (initial == null) close() else choosing = false }) { type ->
            val spec = furnitureCatalog.getValue(type)
            initial = if (current != null) current.copy(type = type) else {
                val item = shape.defaultFurniture(id, type, initialWall ?: "W1")
                if (initialWall == null && !spec.suspended) {
                    item.copy(xM = shape.widthM / 2, yM = shape.depthM / 2)
                } else item
            }
            choosing = false
        }
        return
    }

    val original = initial ?: return
    val wall = original.wallId
    val count = if (current?.type == original.type && furnitureCatalog[original.type]?.suspended == false) {
        plan.furniture.count { it.type == original.type && it.wallId != wall }
    } else 0
    var align by remember(original.type) { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(current != null) }
    var x by remember { mutableStateOf(field(original.xM)) }
    var y by remember { mutableStateOf(field(original.yM)) }
    var width by remember { mutableStateOf(field(original.wM)) }
    var depth by remember { mutableStateOf(field(original.dM)) }
    var height by remember { mutableStateOf(field(original.hM)) }
    val result = runCatching {
        val item = original.copy(
            needsReview = false,
            xM = requireNotNull(measure(x, original.xM)) { "Inserisci X." },
            yM = requireNotNull(measure(y, original.yM)) { "Inserisci Y." },
            wM = requireNotNull(measure(width, original.wM)) { "Inserisci la larghezza." },
            dM = requireNotNull(measure(depth, original.dM)) { "Inserisci la profondità." },
            hM = requireNotNull(measure(height, original.hM)) { "Inserisci l’altezza." }
        )
        item.validate(shape)
        val next = plan.replace(item)
        if (!align) next else requireNotNull(next.alignLike(item)) {
            "Spazio insufficiente per allineare tutti gli arredi."
        }
    }
    val colors = MaterialTheme.colorScheme
    val facing = "Retro verso ${directions.getValue(wall).lowercase()} · ${original.angle}°"
    MeasureForm(original.name, facing, close, result.isSuccess, { save(result.getOrThrow()) }) {
        if (expanded) {
            MeasureHeading("Centro")
            Text("Dall’angolo in alto a sinistra della pianta.", style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
            MeasurePair(
                { modifier -> Dimension("X", x, modifier) { x = it } },
                { modifier -> Dimension("Y", y, modifier) { y = it } }
            )
            Spacer(Modifier.height(4.dp))
            MeasureHeading("Dimensioni")
            MeasurePair(
                { modifier -> Dimension("Larghezza", width, modifier) { width = it } },
                { modifier -> Dimension("Profondità", depth, modifier) { depth = it } }
            )
            Dimension("Altezza", height, Modifier.fillMaxWidth()) { height = it }
        } else {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = colors.surfaceContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MeasureHeading("Centro")
                    Text("X $x · Y $y m", style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
                    MeasureHeading("Larghezza × profondità × altezza")
                    Text("$width × $depth × $height m",
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"))
                }
            }
            EditorAction("Modifica misure", { expanded = true }, Modifier.fillMaxWidth())
        }
        EditorAction("Cambia tipo", { choosing = true }, Modifier.fillMaxWidth())
        if (count > 0) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(align, role = Role.Checkbox) { align = it },
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(align, onCheckedChange = null)
                Text("Ruota anche gli altri $count arredi dello stesso tipo",
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (align) Text("Gli arredi vicino alle pareti potranno spostarsi verso l’interno.",
                style = MaterialTheme.typography.editorMetric, color = colors.onSurfaceVariant)
        }
        if (current != null && current.confidence > 0) {
            Text("Verifica profondità e altezza.", style = MaterialTheme.typography.bodyMedium)
        }
        result.exceptionOrNull()?.message?.let { Text(it, color = colors.error) }
        Spacer(Modifier.height(8.dp))
    }
}
