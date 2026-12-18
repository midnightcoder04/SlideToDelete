package app.slidetodelete.feature.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.map.Box as LayoutBox
import app.slidetodelete.data.map.FileKind
import app.slidetodelete.data.map.MapCoverage
import app.slidetodelete.data.map.MapFile
import app.slidetodelete.data.map.Squarify
import app.slidetodelete.data.map.StorageTotals
import app.slidetodelete.flavor.FlavorUi
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.util.ByteFormat
import java.text.NumberFormat

@Composable
fun StorageMapRoute(
    onBack: () -> Unit,
    onNavigate: (Any) -> Unit,
    viewModel: StorageMapViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val navigate by rememberUpdatedState(onNavigate)
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is MapEvent.Navigate -> navigate(event.route)
                is MapEvent.Staged -> {
                    val result = snackbar.showSnackbar(
                        resources.getQuantityString(R.plurals.smart_staged_done, event.count, NumberFormat.getIntegerInstance().format(event.count)),
                        actionLabel = resources.getString(R.string.smart_go_review),
                    )
                    if (result == SnackbarResult.ActionPerformed) navigate(AppRoute.Review)
                }
            }
        }
    }
    StorageMapScreen(
        state = state,
        snackbar = snackbar,
        onBack = { if (state.path.isNotEmpty()) viewModel.open(state.path.substringBeforeLast('/', "")) else onBack() },
        onClose = onBack,
        vm = viewModel,
        onSettings = { onNavigate(AppRoute.Settings) },
        onAllFiles = { FlavorUi.allFilesRoute?.let(onNavigate) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StorageMapScreen(
    state: MapUiState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onClose: () -> Unit,
    vm: StorageMapViewModel,
    onSettings: () -> Unit,
    onAllFiles: () -> Unit,
) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feature_map_title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    TextButton(onClick = { vm.rescan(full = true) }, enabled = !state.map.scanning) { Text(stringResource(R.string.map_rescan)) }
                },
            )
        },
        bottomBar = {
            if (state.selected.isNotEmpty()) {
                Surface(tonalElevation = 3.dp) {
                    Button(
                        onClick = vm::stageSelected,
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                    ) {
                        val files = state.selectedFiles
                        Text(stringResource(R.string.map_stage_selected, NumberFormat.getIntegerInstance().format(files.size), formatSize(files.sumOf { it.sizeBytes })))
                    }
                }
            }
        },
    ) { padding ->
        val node = state.node
        if (node == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.map_scanning, NumberFormat.getIntegerInstance().format(state.map.scannedFolders)))
                }
            }
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.map.scanning) {
                item(key = "scanning") {
                    Column {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            stringResource(R.string.map_scanning, NumberFormat.getIntegerInstance().format(state.map.scannedFolders)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            item(key = "coverage") { CoverageCard(state.map.coverage, state.map.totals, onSettings, onAllFiles) }
            item(key = "crumbs") { Breadcrumbs(state.crumbs, onOpen = vm::open, onUp = onBack) }
            item(key = "view") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = state.view == MapView.FOLDERS, onClick = { vm.setView(MapView.FOLDERS) }, label = { Text(stringResource(R.string.map_by_folder)) })
                    FilterChip(selected = state.view == MapView.TYPES, onClick = { vm.setView(MapView.TYPES) }, label = { Text(stringResource(R.string.map_by_type)) })
                    Spacer(Modifier.weight(1f))
                    Text(formatSize(node.bytes), style = MaterialTheme.typography.titleMedium)
                }
            }
            item(key = "treemap") {
                if (state.tiles.isEmpty()) {
                    Text(stringResource(R.string.map_empty), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 24.dp))
                } else {
                    Treemap(state.tiles, onTap = vm::onTile, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                }
            }
            item(key = "legend") { Legend(node.byKind) }
            item(key = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::openInBrowse, enabled = !state.busy) { Text(stringResource(R.string.map_open_browse)) }
                }
            }
            item(key = "largest-title") {
                val kind = state.kind
                Text(
                    if (kind != null) stringResource(R.string.map_largest_kind, stringResource(kindLabel(kind))) else stringResource(R.string.map_largest),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            items(state.largest, key = { "f-${it.path}" }) { file ->
                FileRow(file, selected = file.path in state.selected, stageable = vm.stageable(file), onToggle = { vm.toggle(file) })
            }
        }
    }
}

@Composable
private fun CoverageCard(coverage: MapCoverage, totals: StorageTotals?, onSettings: () -> Unit, onAllFiles: () -> Unit) {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (totals != null && totals.usedBytes > 0) {
                val percent = (ByteFormat.fraction(totals.mappedBytes, totals.usedBytes) * 100).toInt()
                Text(
                    stringResource(R.string.map_coverage_share, formatSize(totals.mappedBytes), formatSize(totals.usedBytes), NumberFormat.getIntegerInstance().format(percent)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                totals.appsBytes?.let {
                    Text(stringResource(R.string.map_apps_bytes, formatSize(it)), style = MaterialTheme.typography.bodySmall)
                }
                // Nothing left to explain (the apps figure was clamped to it): no "The rest, 0 B" line.
                if (totals.otherBytes > 0) {
                    Text(
                        stringResource(if (totals.appsBytes != null) R.string.map_other_bytes else R.string.map_other_bytes_with_apps, formatSize(totals.otherBytes)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (coverage == MapCoverage.ALL_FILES) {
                // Only reachable in the `full` flavor; the `play` FlavorUi draws nothing.
                FlavorUi.MapAllFilesNote()
            } else {
                Text(
                    stringResource(if (coverage == MapCoverage.MEDIA) R.string.map_coverage_media else R.string.map_coverage_folders),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (coverage != MapCoverage.ALL_FILES) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onSettings) { Text(stringResource(R.string.map_add_folders)) }
                    FlavorUi.AllFilesPrompt(onAllFiles)
                }
            }
        }
    }
}

@Composable
private fun Breadcrumbs(crumbs: List<String>, onOpen: (String) -> Unit, onUp: () -> Unit) {
    LazyRow(verticalAlignment = Alignment.CenterVertically) {
        item {
            TextButton(onClick = { onOpen("") }) { Text(stringResource(R.string.map_root)) }
        }
        itemsIndexed(crumbs) { index, name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("›", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { onOpen(crumbs.take(index + 1).joinToString("/")) }, enabled = index < crumbs.lastIndex) { Text(name, maxLines = 1) }
            }
        }
        if (crumbs.isNotEmpty()) {
            item { TextButton(onClick = onUp) { Text(stringResource(R.string.map_up)) } }
        }
    }
}

/** Squarified treemap drawn on a Canvas; tap a folder tile to open it. */
@Composable
private fun Treemap(tiles: List<TileItem>, onTap: (TileItem) -> Unit, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val filesHere = stringResource(R.string.map_files_here)
    val otherFolders = stringResource(R.string.map_other_folders)
    val kindNames = FileKind.entries.associateWith { stringResource(kindLabel(it)) }
    val labels = tiles.map { tile ->
        val name = when {
            tile.isRest -> otherFolders
            tile.key == "own" -> filesHere
            tile.label != null -> tile.label
            else -> kindNames.getValue(tile.kind)
        }
        name + "\n" + formatSize(tile.bytes)
    }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val description = pluralStringResource(R.plurals.map_treemap_description, tiles.size, tiles.size)
    val latestTap by rememberUpdatedState(onTap)
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 1.5.dp.toPx() }
    val layoutCache = remember { HashMap<Pair<List<TileItem>, Size>, List<LayoutBox>>() }
    fun layout(size: Size): List<LayoutBox> = layoutCache.getOrPut(tiles to size) {
        layoutCache.clear()
        Squarify.layout(tiles.map { it.bytes.toDouble() }, LayoutBox(0.0, 0.0, size.width.toDouble(), size.height.toDouble()))
    }
    Canvas(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .semantics { contentDescription = description }
            .pointerInput(tiles) {
                detectTapGestures { offset ->
                    val boxes = layout(Size(size.width.toFloat(), size.height.toFloat()))
                    val index = boxes.indexOfFirst { it.contains(offset.x.toDouble(), offset.y.toDouble()) }
                    if (index >= 0) latestTap(tiles[index])
                }
            },
    ) {
        val boxes = layout(size)
        boxes.forEachIndexed { i, box ->
            if (box.width <= gap * 2 || box.height <= gap * 2) return@forEachIndexed
            val tile = tiles[i]
            // Tiles that cannot be opened (files directly here, merged small folders) are drawn lighter.
            val color = kindColor(tile.kind, dark).let { if (tile.key == "own" || tile.isRest) it.copy(alpha = 0.7f) else it }
            drawRect(color, Offset((box.x + gap).toFloat(), (box.y + gap).toFloat()), Size((box.width - 2 * gap).toFloat(), (box.height - 2 * gap).toFloat()))
            if (box.width > 56.dp.toPx() && box.height > 28.dp.toPx()) {
                val text = labels[i]
                val textColor = if (color.luminance() > 0.45f) Color.Black else Color.White
                val result = measurer.measure(
                    text,
                    style = TextStyle(color = textColor, fontSize = 11.sp),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                    constraints = Constraints(maxWidth = (box.width - 8.dp.toPx()).toInt().coerceAtLeast(1), maxHeight = (box.height - 8.dp.toPx()).toInt().coerceAtLeast(1)),
                )
                drawText(result, topLeft = Offset((box.x + 4.dp.toPx()).toFloat(), (box.y + 4.dp.toPx()).toFloat()))
            }
        }
    }
}

@Composable
private fun Legend(byKind: Map<FileKind, Long>) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FileKind.entries.filter { (byKind[it] ?: 0L) > 0 }.forEach { kind ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(kindColor(kind, dark)))
                Spacer(Modifier.width(4.dp))
                Text(
                    stringResource(R.string.map_legend_item, stringResource(kindLabel(kind)), formatSize(byKind[kind] ?: 0L)),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun FileRow(file: MapFile, selected: Boolean, stageable: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = stageable, onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() }, enabled = stageable)
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(kindColor(file.kind, false)))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (stageable) file.folder.ifEmpty { "/" } else stringResource(R.string.map_not_stageable, file.folder.ifEmpty { "/" }),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(formatSize(file.sizeBytes), style = MaterialTheme.typography.labelLarge)
    }
}

fun kindLabel(kind: FileKind): Int = when (kind) {
    FileKind.IMAGE -> R.string.map_kind_image
    FileKind.VIDEO -> R.string.map_kind_video
    FileKind.AUDIO -> R.string.map_kind_audio
    FileKind.DOCUMENT -> R.string.map_kind_document
    FileKind.ARCHIVE -> R.string.map_kind_archive
    FileKind.APK -> R.string.map_kind_apk
    FileKind.OTHER -> R.string.map_kind_other
}

/** Fixed, colour-blind-friendlier palette (Okabe-Ito based), slightly darker in dark theme. */
fun kindColor(kind: FileKind, dark: Boolean): Color {
    val c = when (kind) {
        FileKind.IMAGE -> Color(0xFF0072B2)
        FileKind.VIDEO -> Color(0xFFCC79A7)
        FileKind.AUDIO -> Color(0xFFE69F00)
        FileKind.DOCUMENT -> Color(0xFF009E73)
        FileKind.ARCHIVE -> Color(0xFF8C6D46)
        FileKind.APK -> Color(0xFF56B4E9)
        FileKind.OTHER -> Color(0xFF8A8A8A)
    }
    return if (dark) c.copy(red = c.red * 0.85f, green = c.green * 0.85f, blue = c.blue * 0.85f) else c
}
