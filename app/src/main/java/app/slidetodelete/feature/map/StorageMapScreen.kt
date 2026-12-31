package app.slidetodelete.feature.map

import androidx.compose.animation.AnimatedVisibility
import app.slidetodelete.ui.components.stagedMessage
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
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
import app.slidetodelete.feature.settings.SettingsPage
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.components.AnimatedSizeText
import app.slidetodelete.ui.components.AppCard
import app.slidetodelete.ui.components.AppInsets
import app.slidetodelete.ui.components.AppTopBar
import app.slidetodelete.ui.components.BottomActionBar
import app.slidetodelete.ui.components.CenteredMessage
import app.slidetodelete.ui.components.ContentPhase
import app.slidetodelete.ui.components.DestructiveButton
import app.slidetodelete.ui.components.LoadingState
import app.slidetodelete.ui.components.PhaseContent
import app.slidetodelete.ui.components.SectionHeader
import app.slidetodelete.ui.components.formatSize
import app.slidetodelete.ui.components.listPadding
import app.slidetodelete.ui.theme.Spacing
import app.slidetodelete.ui.theme.StorageCategory
import app.slidetodelete.ui.theme.appColors
import app.slidetodelete.ui.theme.numberLarge
import app.slidetodelete.ui.theme.numberMedium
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
                        stagedMessage(resources, R.plurals.smart_staged_done, event.outcome),
                        actionLabel = resources.getString(R.string.smart_go_review).takeIf { event.outcome.staged > 0 },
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
        onSettings = { onNavigate(AppRoute.SettingsPage(SettingsPage.FOLDERS.key)) },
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
        contentWindowInsets = AppInsets.content,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.feature_map_title),
                onBack = onClose,
                actions = {
                    TextButton(onClick = { vm.rescan(full = true) }, enabled = !state.map.scanning) { Text(stringResource(R.string.map_rescan)) }
                },
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = state.selected.isNotEmpty(),
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                BottomActionBar {
                    Text(
                        stringResource(R.string.smart_review_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val files = state.selectedFiles
                    DestructiveButton(
                        text = stringResource(R.string.map_stage_selected, NumberFormat.getIntegerInstance().format(files.size), formatSize(files.sumOf { it.sizeBytes })),
                        onClick = vm::stageSelected,
                        enabled = !state.busy,
                    )
                }
            }
        },
    ) { padding ->
        val node = state.node
        PhaseContent(
            phase = if (node == null) ContentPhase.LOADING else ContentPhase.CONTENT,
            modifier = Modifier.fillMaxSize(),
            loading = {
                LoadingState(
                    Modifier.padding(padding),
                    text = stringResource(R.string.map_scanning, NumberFormat.getIntegerInstance().format(state.map.scannedFolders)),
                )
            },
        ) {
            if (node != null) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = listPadding(padding),
                    verticalArrangement = Arrangement.spacedBy(Spacing.m),
                ) {
                    if (state.map.scanning) {
                        item(key = "scanning") {
                            Column(Modifier.animateItem(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                LinearProgressIndicator(Modifier.fillMaxWidth(), strokeCap = StrokeCap.Round)
                                Text(
                                    stringResource(R.string.map_scanning, NumberFormat.getIntegerInstance().format(state.map.scannedFolders)),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                )
                            }
                        }
                    }
                    item(key = "coverage") { CoverageCard(state.map.coverage, state.map.totals, onSettings, onAllFiles, Modifier.animateItem()) }
                    item(key = "crumbs") { Breadcrumbs(state.crumbs, onOpen = vm::open, onUp = onBack) }
                    item(key = "view") {
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(selected = state.view == MapView.FOLDERS, onClick = { vm.setView(MapView.FOLDERS) }, label = { Text(stringResource(R.string.map_by_folder)) })
                            FilterChip(selected = state.view == MapView.TYPES, onClick = { vm.setView(MapView.TYPES) }, label = { Text(stringResource(R.string.map_by_type)) })
                            Spacer(Modifier.weight(1f))
                            Text(formatSize(node.bytes), style = MaterialTheme.typography.numberMedium, modifier = Modifier.padding(vertical = Spacing.s))
                        }
                    }
                    item(key = "treemap") {
                        if (state.tiles.isEmpty()) {
                            CenteredMessage(stringResource(R.string.map_empty))
                        } else {
                            Treemap(state.tiles, onTap = vm::onTile, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                        }
                    }
                    item(key = "legend") { Legend(node.byKind) }
                    item(key = "actions") {
                        OutlinedButton(onClick = vm::openInBrowse, enabled = !state.busy) { Text(stringResource(R.string.map_open_browse)) }
                    }
                    item(key = "largest-title") {
                        val kind = state.kind
                        SectionHeader(
                            if (kind != null) stringResource(R.string.map_largest_kind, stringResource(kindLabel(kind))) else stringResource(R.string.map_largest),
                        )
                    }
                    items(state.largest, key = { "f-${it.path}" }) { file ->
                        FileRow(
                            file,
                            selected = file.path in state.selected,
                            stageable = vm.stageable(file),
                            onToggle = { vm.toggle(file) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverageCard(coverage: MapCoverage, totals: StorageTotals?, onSettings: () -> Unit, onAllFiles: () -> Unit, modifier: Modifier = Modifier) {
    AppCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (totals != null && totals.usedBytes > 0) {
                val percent = (ByteFormat.fraction(totals.mappedBytes, totals.usedBytes) * 100).toInt()
                AnimatedSizeText(totals.mappedBytes, style = MaterialTheme.typography.numberLarge, color = MaterialTheme.colorScheme.primary)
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    TextButton(onClick = onSettings) { Text(stringResource(R.string.map_add_folders)) }
                    FlavorUi.AllFilesPrompt(onAllFiles)
                }
            }
        }
    }
}

/**
 * Where we are in the folder tree. Wraps onto more lines instead of scrolling sideways, so every level stays
 * visible and tappable at large font sizes; very long folder names are cut with an ellipsis.
 */
@Composable
private fun Breadcrumbs(crumbs: List<String>, onOpen: (String) -> Unit, onUp: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onOpen("") }) { Text(stringResource(R.string.map_root)) }
        crumbs.forEachIndexed { index, name ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                TextButton(
                    onClick = { onOpen(crumbs.take(index + 1).joinToString("/")) },
                    enabled = index < crumbs.lastIndex,
                    modifier = Modifier.widthIn(max = 240.dp),
                ) { Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (crumbs.isNotEmpty()) {
            OutlinedButton(onClick = onUp, modifier = Modifier.padding(start = Spacing.s)) { Text(stringResource(R.string.map_up)) }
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
    val names = tiles.map { tile ->
        when {
            tile.isRest -> otherFolders
            tile.key == "own" -> filesHere
            tile.label != null -> tile.label
            else -> kindNames.getValue(tile.kind)
        }
    }
    val labels = tiles.mapIndexed { i, tile -> names[i] + "\n" + formatSize(tile.bytes) }
    val kindColors = kindColors()
    val behind = MaterialTheme.colorScheme.surface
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
            .clip(MaterialTheme.shapes.medium)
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
            val color = kindColors.getValue(tile.kind).let { if (tile.key == "own" || tile.isRest) it.copy(alpha = 0.7f) else it }
            drawRect(color, Offset((box.x + gap).toFloat(), (box.y + gap).toFloat()), Size((box.width - 2 * gap).toFloat(), (box.height - 2 * gap).toFloat()))
            // Labels use sp (they follow the font size), so they are measured against the tile: two lines (name
            // and size), else just the name on one line, else nothing. A label never spills out of its tile.
            val pad = 4.dp.toPx()
            val availW = (box.width - 2 * pad).toInt()
            val availH = (box.height - 2 * pad).toInt()
            if (availW > MIN_LABEL_PX && availH > MIN_LABEL_PX) {
                // Black or white, whichever contrasts more with the tile as it shows on screen.
                val textColor = if (color.compositeOver(behind).luminance() > EQUAL_CONTRAST_LUMINANCE) Color.Black else Color.White
                val style = TextStyle(color = textColor, fontSize = 11.sp)
                val result = listOf(labels[i] to 2, names[i] to 1).firstNotNullOfOrNull { (text, lines) ->
                    measurer.measure(
                        text,
                        style = style,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = lines,
                        softWrap = lines > 1,
                        constraints = Constraints(maxWidth = availW),
                    ).takeIf { it.size.height <= availH }
                }
                if (result != null) {
                    drawText(result, topLeft = Offset((box.x + pad).toFloat(), (box.y + pad).toFloat()))
                }
            }
        }
    }
}

private const val MIN_LABEL_PX = 12

/** The luminance at which black and white text contrast equally with a background. */
private const val EQUAL_CONTRAST_LUMINANCE = 0.179f

@Composable
private fun Legend(byKind: Map<FileKind, Long>) {
    val kindColors = kindColors()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FileKind.entries.filter { (byKind[it] ?: 0L) > 0 }.forEach { kind ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(kindColors.getValue(kind)))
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
private fun FileRow(file: MapFile, selected: Boolean, stageable: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.appColors.destructiveContainer.copy(alpha = 0.35f) else Color.Transparent)
            .toggleable(value = selected, enabled = stageable, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(end = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = null, enabled = stageable, modifier = Modifier.padding(Spacing.m))
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(kindColor(file.kind)))
        Spacer(Modifier.width(Spacing.s))
        Column(Modifier.weight(1f).padding(vertical = Spacing.xs)) {
            Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                if (stageable) file.folder.ifEmpty { "/" } else stringResource(R.string.map_not_stageable, file.folder.ifEmpty { "/" }),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(Spacing.s))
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

/** The storage category a file kind is charted as (its colour is the same on Home, Stats and here). */
fun FileKind.category(): StorageCategory = when (this) {
    FileKind.IMAGE -> StorageCategory.PHOTOS
    FileKind.VIDEO -> StorageCategory.VIDEOS
    FileKind.AUDIO -> StorageCategory.AUDIO
    FileKind.DOCUMENT -> StorageCategory.DOCUMENTS
    FileKind.ARCHIVE -> StorageCategory.ARCHIVES
    FileKind.APK -> StorageCategory.APPS
    FileKind.OTHER -> StorageCategory.OTHER
}

/** The fixed category colour of a file kind in the current theme. */
@Composable
@ReadOnlyComposable
fun kindColor(kind: FileKind): Color = MaterialTheme.appColors.category(kind.category()).fill

@Composable
@ReadOnlyComposable
private fun kindColors(): Map<FileKind, Color> = FileKind.entries.associateWith { kindColor(it) }
