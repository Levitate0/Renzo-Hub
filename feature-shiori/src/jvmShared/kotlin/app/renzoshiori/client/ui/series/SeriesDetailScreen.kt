package app.renzoshiori.client.ui.series

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.renzoshiori.client.ui.theme.RenzoColors
import top.levitatemedia.renzo.hub.core.tour.TourAnchors
import top.levitatemedia.renzo.hub.core.tour.tourAnchor
import kotlinx.coroutines.flow.first
import app.renzoshiori.client.ui.tv.LocalIsTv
import app.renzoshiori.client.ui.util.screenWidthDp

/**
 * Native port of RenzoFrontend/src/app/library/series/page.tsx.
 *
 * The web page is a full-width hero over a two-column grid (sources +
 * downloads on the left, chapters on the right). On a phone that grid
 * collapses to the same vertical order the web itself uses at mobile widths —
 * hero, chapters, sources, latest downloads — with every control, label and
 * dialog carried over unchanged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesDetailScreen(
    seriesId: String,
    onBack: () -> Unit,
    onReadChapter: (seriesId: String, chapterNumber: Double) -> Unit,
    vm: SeriesDetailViewModel = viewModel(
        key = "series-$seriesId",
        factory = SeriesDetailViewModel.factory(seriesId),
    ),
) {
    val state by vm.state.collectAsState()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deletePhysicalFiles by remember { mutableStateOf(false) }

    // Navigating away is the web's router.push('/library') after a delete.
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }

    // Auto-dismiss the toast the way the web's toaster does.
    LaunchedEffect(state.toast) {
        if (state.toast != null) {
            kotlinx.coroutines.delay(4000)
            vm.dismissToast()
        }
    }

    val wide = !LocalIsTv.current && screenWidthDp() >= 1024.dp
    val narrowList = androidx.compose.foundation.lazy.rememberLazyListState()
    // The tour's steps on a phone: the sources card sits below every chapter,
    // out of reach of bringIntoView, and the hero scrolls away from it.
    val tourTarget = TourAnchors.requested
    LaunchedEffect(tourTarget, wide) {
        if (wide) return@LaunchedEffect
        when (tourTarget) {
            "series-actions" -> narrowList.scrollToItem(0)
            "series-sources" -> {
                androidx.compose.runtime.snapshotFlow { narrowList.layoutInfo.totalItemsCount }.first { it > 3 }
                narrowList.scrollToItem(narrowList.layoutInfo.totalItemsCount - 2)
            }
        }
    }

    Scaffold(
        containerColor = RenzoColors.Background,
        topBar = {
            if (wide) {
                // The old exe's ribbon: "‹ Back to Library" hugging the left
                // edge, series title dead centre.
                Box(Modifier.fillMaxWidth().height(48.dp).background(RenzoColors.Background)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 8.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClick = onBack)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            Icons.Filled.ChevronLeft,
                            contentDescription = null,
                            tint = RenzoColors.MutedForeground,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            "Back to Library",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = RenzoColors.MutedForeground,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                    Text(
                        state.title.ifEmpty { "Series" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        color = RenzoColors.Foreground,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .widthIn(max = maxOf(screenWidthDp() * 0.5f, 0.dp)),
                    )
                }
            } else {
                TopAppBar(
                    title = {
                        Text(
                            state.title.ifEmpty { "Series" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = RenzoColors.Background,
                        titleContentColor = RenzoColors.Foreground,
                        navigationIconContentColor = RenzoColors.Foreground,
                    ),
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading && state.series == null -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Loading series details...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = RenzoColors.Foreground,
                    )
                }

                state.error != null && state.series == null -> Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        state.error ?: "Error loading series",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Red500,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineDialogButton(text = "Retry") { vm.refresh() }
                        OutlineDialogButton(text = "Back to Library") { onBack() }
                    }
                }

                // Web lg: fixed hero over a centred two-column grid (sources +
                // downloads left, chapters right), each column scrolling
                // internally so the page itself never does. Narrow keeps the
                // web's mobile order: hero, chapters, sources, downloads.
                wide -> Column(Modifier.fillMaxSize()) {
                    SeriesHeroSection(
                        state = state,
                        baseUrl = vm.baseUrl,
                        vm = vm,
                        onOpenChapter = { number -> onReadChapter(seriesId, number) },
                        onRequestDeleteSeries = { showDeleteDialog = true },
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 1280.dp)
                            .fillMaxWidth()
                            .align(Alignment.CenterHorizontally)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        // Left rail — source management + latest downloads
                        // (the sections carry their own 16dp inset).
                        Column(
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier
                                .width(380.dp)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Box(Modifier.tourAnchor("series-sources")) {
                                SeriesSourcesSection(state = state, baseUrl = vm.baseUrl, vm = vm)
                            }
                            // TODO(nav): no queue route reachable from here yet — link hidden.
                            SeriesDownloadsPanel(state = state, baseUrl = vm.baseUrl, onOpenQueue = null)
                            Spacer(Modifier.height(16.dp))
                        }
                        // Right column — the always-visible chapters list.
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxHeight().tourAnchor("series-chapters"),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            chapterListItems(state, vm, seriesId, onReadChapter, anchorHeader = false)
                        }
                    }
                }

                else -> LazyColumn(
                    state = narrowList,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // ── Cinematic hero ──
                    item(key = "hero") {
                        SeriesHeroSection(
                            state = state,
                            baseUrl = vm.baseUrl,
                            vm = vm,
                            onOpenChapter = { number -> onReadChapter(seriesId, number) },
                            onRequestDeleteSeries = { showDeleteDialog = true },
                        )
                    }

                    // ── Chapters (leads on mobile, like the web's order-1) ──
                    chapterListItems(state, vm, seriesId, onReadChapter)

                    // ── Sources ──
                    item(key = "sources") {
                        Spacer(Modifier.height(16.dp))
                        Box(Modifier.tourAnchor("series-sources")) {
                            SeriesSourcesSection(state = state, baseUrl = vm.baseUrl, vm = vm)
                        }
                    }

                    // ── Latest downloads ──
                    item(key = "downloads") {
                        Spacer(Modifier.height(16.dp))
                        // TODO(nav): no queue route reachable from here yet — link hidden.
                        SeriesDownloadsPanel(state = state, baseUrl = vm.baseUrl, onOpenQueue = null)
                    }
                }
            }

            // ── Toast ──
            state.toast?.let { toast ->
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .background(RenzoColors.Popover)
                        .border(
                            1.dp,
                            if (toast.destructive) DestructiveText.copy(alpha = 0.6f) else Border60,
                            MaterialTheme.shapes.large,
                        )
                        .padding(16.dp),
                ) {
                    Text(
                        toast.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (toast.destructive) DestructiveText else RenzoColors.Foreground,
                    )
                    toast.description?.let {
                        Text(
                            it,
                            fontSize = 12.sp,
                            color = Muted,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }

    // ── Delete Series Confirmation ──
    if (showDeleteDialog) {
        RenzoDialog(
            title = "Delete Series",
            onDismiss = { showDeleteDialog = false; deletePhysicalFiles = false },
            description = "Are you sure you want to delete \"${state.title}\"? This action cannot be undone.",
            body = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RenzoSwitch(
                        checked = deletePhysicalFiles,
                        onCheckedChange = { deletePhysicalFiles = it },
                    )
                    Text(
                        "Also delete Physical Files",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = RenzoColors.Foreground,
                    )
                }
            },
            footer = {
                OutlineDialogButton(text = "Cancel", enabled = !state.deletePending) {
                    showDeleteDialog = false
                    deletePhysicalFiles = false
                }
                DestructiveDialogButton(
                    text = if (state.deletePending) "Deleting..." else "Delete",
                    icon = Icons.Filled.Delete,
                    enabled = !state.deletePending,
                ) {
                    vm.deleteSeries(deletePhysicalFiles)
                    showDeleteDialog = false
                }
            },
        )
    }

    // ── Verify Integrity Success ──
    if (state.showVerifyDialog && state.verifyResult?.success == true) {
        RenzoDialog(
            title = "Integrity Verification Complete",
            onDismiss = { vm.dismissVerifyDialog() },
            titleLeading = {
                Icon(
                    Icons.Filled.VerifiedUser,
                    contentDescription = null,
                    tint = Green500,
                    modifier = Modifier.size(20.dp),
                )
            },
            description = "The integrity verification completed successfully. All files are in good condition.",
            footer = { PrimaryDialogButton(text = "OK") { vm.dismissVerifyDialog() } },
        )
    }

    // ── Cleanup Confirmation (verification found issues) ──
    val verify = state.verifyResult
    if (state.showCleanupDialog && verify != null && !verify.success) {
        RenzoDialog(
            title = "File Issues Found",
            onDismiss = { vm.dismissCleanupDialog() },
            titleLeading = {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = null,
                    tint = Red500,
                    modifier = Modifier.size(20.dp),
                )
            },
            description = "The following issues were found with the series files. You can delete " +
                "these problematic files to clean up the series.",
            body = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    verify.badFiles.forEach { bad ->
                        val (text, color) = archiveResultDisplay(bad.result)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(RenzoColors.Secondary)
                                .padding(8.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(PillShape)
                                    .background(Red500.copy(alpha = 0.15f)),
                            ) { StatusDot(Red500, size = 10) }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    bad.filename,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = RenzoColors.Foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(text, fontSize = 11.sp, color = color)
                            }
                        }
                    }
                }
            },
            footer = {
                OutlineDialogButton(text = "Cancel") { vm.dismissCleanupDialog() }
                DestructiveDialogButton(
                    text = if (state.cleanupPending) "Cleaning..." else "Delete Files",
                    icon = Icons.Filled.Delete,
                    enabled = !state.cleanupPending,
                ) { vm.confirmCleanup() }
            },
        )
    }

    // ── Delete-downloads confirmation (chapters toolbar) ──
    DeleteDownloadsDialog(state, vm)
}

/**
 * The chapters card (header + loading/empty/rows), written once and mounted
 * either in the mobile page stream or the desktop right column.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun LazyListScope.chapterListItems(
    state: SeriesDetailUiState,
    vm: SeriesDetailViewModel,
    seriesId: String,
    onReadChapter: (seriesId: String, chapterNumber: Double) -> Unit,
    anchorHeader: Boolean = true,
) {
    // Sticky, not a plain item: this header carries the filter, the action
    // chips and the whole multi-select toolbar, and a series can run to
    // hundreds of chapters. Scrolling to chapter 300 and then having to scroll
    // all the way back to the top to press "Mark read" on what you just
    // selected is the thing that makes bulk actions painful.
    //
    // It needs its own opaque background while pinned — the rest of this list
    // scrolls UNDER it, and the card's 40%-alpha fill would let chapter rows
    // show through the toolbar.
    stickyHeader(key = "chapters-header") {
        Column(
            modifier = Modifier
                .then(if (anchorHeader) Modifier.tourAnchor("series-chapters") else Modifier)
                .fillMaxWidth()
                .background(RenzoColors.Background)
                .padding(horizontal = 16.dp)
                .clip(MaterialTheme.shapes.large)
                .background(RenzoColors.Card.copy(alpha = 0.4f))
                .border(1.dp, Border60, MaterialTheme.shapes.large),
        ) {
            ChaptersSectionHeader(state, vm)
        }
    }

    if (state.chaptersLoading && state.chapters.isEmpty()) {
        item(key = "chapters-loading") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
            ) {
                Spacer(Modifier.weight(1f))
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                    "Loading chapters…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
                Spacer(Modifier.weight(1f))
            }
        }
    } else if (state.filteredChapters.isEmpty()) {
        item(key = "chapters-empty") { ChaptersEmptyState(state) }
    } else {
        // Gap rows ("Missing · Ch. …") go just BEFORE the chapter whose
        // missingAfter they come from: the list is newest first, so the gap
        // above chapter N is the run between N and the next higher chapter.
        // Highest run first; unfiltered list only (filters break adjacency).
        // Keys carry the owning chapter + index so they can never collide with
        // each other or with "ch-" rows. Twin: shiori/RenzoFrontend/src/
        // components/comp/series/detail/chapters-section.tsx.
        val showGaps = state.showGaps
        state.filteredChapters.forEach { chapter ->
            if (showGaps) {
                chapter.missingAfter.asReversed().forEachIndexed { i, range ->
                    item(key = "gap-${chapter.number}-$i", contentType = "gap") {
                        MissingRangeRow(range)
                    }
                }
            }
            item(key = "ch-${chapter.number}", contentType = "chapter") {
                ChapterRow(
                    chapter = chapter,
                    state = state,
                    isOffline = chapterKey(seriesId, chapter.number) in state.offlineKeys,
                    vm = vm,
                    onOpenChapter = { number -> onReadChapter(seriesId, number) },
                )
            }
        }
    }
}
