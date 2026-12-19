package app.renzoshiori.client.ui.browse

import androidx.compose.foundation.background
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import app.renzoshiori.client.ui.series.flagForLanguage
import top.levitatemedia.renzo.hub.core.FrauncesFamily
import top.levitatemedia.renzo.hub.core.MonoFamily
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.renzoshiori.client.ShioriRuntime
import app.renzoshiori.client.data.model.LinkedSeriesRowDto
import app.renzoshiori.client.data.model.SearchSourceDto
import app.renzoshiori.client.data.network.BrowseApi
import app.renzoshiori.client.data.network.LibraryExtrasApi
import app.renzoshiori.client.data.network.serverErrorMessage
import app.renzoshiori.client.data.network.absoluteUrl
import app.renzoshiori.client.ui.components.TvSearchBar
import app.renzoshiori.client.ui.components.tvFocusTarget
import app.renzoshiori.client.ui.tv.LocalIsTv
import app.renzoshiori.client.ui.tv.focusRing
import app.renzoshiori.client.ui.tv.rememberFocusState
import app.renzoshiori.client.ui.tv.tvClickable
import app.renzoshiori.client.ui.tv.tvContentColor
import app.renzoshiori.client.ui.util.screenHeightDp
import app.renzoshiori.client.ui.util.screenWidthDp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.renzoshiori.client.ui.library.formatChapter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.renzoshiori.client.ui.theme.RenzoColors
import app.renzoshiori.client.ui.util.oneLine

private val looseJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/**
 * Add Series — the two-stage flow from
 * RenzoFrontend src/components/comp/series/add-series (STAGE 01 / SEARCH →
 * STAGE 02 / CONFIRM), transliterated as a full-screen sheet.
 *
 * Stage 1 searches every enabled source (3-character minimum, 800ms debounce),
 * lets the user tick the matching entries and shows the same "✓ added" tail.
 * Stage 2 augments the picks and exposes the per-source Storage / Cover /
 * Title / Status switches plus the selection checkbox, then POSTs the whole
 * augmented payload back verbatim.
 */
@Composable
fun AddSeriesSheet(
    initialTitle: String?,
    canAddSeries: Boolean,
    onDismiss: () -> Unit,
    onAdded: () -> Unit,
    /**
     * Add-sources mode, matching the web UI's `isAddSourcesMode`: attach the
     * chosen sources to THIS series instead of creating a new one.
     *
     * This is the difference between a deliberate merge and a surprise one. If
     * the client sends no series id, the server falls back to
     * FindExistingSeriesAsync — a fuzzy title match against the whole library —
     * and silently attaches to whatever it picks. Naming the target removes the
     * guess.
     */
    existingSeriesId: String? = null,
    existingSeriesTitle: String? = null,
) {
    val renzoApp = ShioriRuntime.app
    val scope = rememberCoroutineScope()
    val api = remember { renzoApp.network.currentServiceOf<BrowseApi>() }
    val baseUrl = renzoApp.tokenStore.serverUrl ?: ""
    val isTv = LocalIsTv.current

    var stage by remember { mutableStateOf(0) }
    var searchValue by remember { mutableStateOf(initialTitle ?: "") }
    var debounced by remember { mutableStateOf(initialTitle ?: "") }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(false) }

    var sources by remember { mutableStateOf<List<SearchSourceDto>>(emptyList()) }
    val selectedSources = remember { mutableStateListOf<String>() }
    var sourcesExpanded by remember { mutableStateOf(false) }

    // Raw search rows, kept verbatim so augment gets exactly what the API sent.
    var rawResults by remember { mutableStateOf<JsonArray?>(null) }
    var results by remember { mutableStateOf<List<LinkedSeriesRowDto>>(emptyList()) }
    val selectedRows = remember { mutableStateListOf<String>() }
    /** The follow-up altNames=true search is in flight ("Also searching other names…"). */
    var searchingAltNames by remember { mutableStateOf(false) }

    // Stage 2 state — the augmented payload plus the per-source toggles.
    var augmented by remember { mutableStateOf<JsonObject?>(null) }
    var confirmRows by remember { mutableStateOf<List<ConfirmRow>>(emptyList()) }
    /** "More options" storage path; null = the server's suggestion untouched. */
    var storagePath by remember { mutableStateOf<String?>(null) }
    /** Set when the server says this add will land on an existing series. */
    var mergeWarning by remember { mutableStateOf<String?>(null) }

    // Which sources to search, remembered between visits — the web keeps the
    // same choice in localStorage. Preselecting EVERY source (what this did
    // before) fans a single keystroke out across every installed extension;
    // that takes long enough that a reverse proxy in front of the server
    // returns 502 before the search finishes.
    LaunchedEffect(Unit) {
        runCatching { api?.searchSources() }.getOrNull()?.let { list ->
            sources = list.sortedBy { it.provider.lowercase() }
            val available = list.mapNotNull { it.mihonProviderId.takeIf(String::isNotBlank) }.toSet()
            selectedSources.clear()
            selectedSources.addAll(loadSearchSources().filter { it in available })
            // A source installed since the choice was saved starts selected, or
            // a new source (a sideloaded extension) never shows in results.
            // The first visit with this records the list without adding any.
            val known = loadKnownSources()
            if (known != null && selectedSources.isNotEmpty())
                selectedSources.addAll(available.filter { it !in known && it !in selectedSources })
            saveKnownSources(available)
        }
    }
    LaunchedEffect(selectedSources.size, selectedSources.toList()) {
        if (sources.isNotEmpty()) saveSearchSources(selectedSources.toList())
    }

    LaunchedEffect(searchValue) {
        delay(800)
        debounced = searchValue
    }

    LaunchedEffect(debounced, selectedSources.size) {
        // A new search invalidates the confirm stage. Without this, `augmented`
        // and `confirmRows` keep the PREVIOUS series' payload while the results
        // list shows the new one — and pressing Add submits the old series.
        // Re-adding something already in the library is a no-op server-side, so
        // it looks exactly like "Add did nothing, with no error".
        stage = 0
        augmented = null
        confirmRows = emptyList()
        mergeWarning = null
        searchingAltNames = false

        if (debounced.trim().length < 3 || selectedSources.isEmpty()) {
            results = emptyList()
            rawResults = null
            return@LaunchedEffect
        }
        val keyword = debounced.trim()
        val searchIn = selectedSources.toList()
        // Rows are kept raw (augment gets them verbatim) and decoded for display.
        fun show(arr: JsonArray?) {
            rawResults = arr
            results = arr?.mapNotNull { element ->
                runCatching { looseJson.decodeFromJsonElement(LinkedSeriesRowDto.serializer(), element) }.getOrNull()
            }.orEmpty()
            val valid = results.map { it.rowId }.toSet()
            selectedRows.retainAll { it in valid }
        }
        searching = true
        error = null
        var firstOk = false
        runCatching {
            api?.searchRaw(keyword, searchIn)
        }
            .onSuccess { arr ->
                show(arr)
                firstOk = true
            }
            .onFailure { cause ->
                val code = (cause as? retrofit2.HttpException)?.code()
                error = when {
                    code == 502 || code == 504 ->
                        "The search took too long and the connection timed out. " +
                            "Try fewer sources, or a longer keyword."
                    code != null -> "Search failed (HTTP $code)."
                    cause is java.net.SocketTimeoutException ->
                        "The sources are taking too long to answer. Try fewer of them."
                    cause is java.io.IOException -> "Can't reach the server."
                    else -> cause.message ?: "Search failed."
                }
            }
        searching = false

        // ── Other names (twin: web search-series-step.tsx) ──────────────────
        // Once the plain results are on screen, the same search again with
        // altNames=true: it adds the rows a source lists under the series'
        // other names. Its answer replaces the list; selection is kept by
        // mihonId (rowId) through show(). On error the first results stay,
        // silently. A new search cancels this one (the effect restarts).
        if (firstOk) {
            searchingAltNames = true
            val alt = try {
                api?.searchRaw(keyword, searchIn, altNames = true)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (alt != null) show(alt)
            searchingAltNames = false
        }
    }

    // Web: mobile keeps the full-screen sheet; a desktop window gets the
    // centred glass command card (`cmd-card`: w-[min(980px,·)], top-[10vh],
    // max-h min(88dvh, 900px)). One content stack serves both containers.
    // globals.css @media (max-width: 640px): tighter card, cards not a table.
    val narrow = screenWidthDp() < 640.dp
    val padH = if (narrow) 16.dp else 24.dp
    val sheetContent: @Composable ColumnScope.() -> Unit = {
            // ── Stage label + close (.stage-label .eyebrow, .cmd-close) ──
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = padH, end = 14.dp, top = 14.dp),
            ) {
                Text(
                    if (stage == 0) "STAGE 01 / SEARCH" else "STAGE 02 / CONFIRM",
                    fontFamily = MonoFamily,
                    fontSize = if (narrow) 9.5.sp else 10.5.sp,
                    letterSpacing = if (narrow) 1.14.sp else 1.68.sp,
                    color = Cmd.FgDim,
                    modifier = Modifier.weight(1f).padding(top = 6.dp),
                )
                if (existingSeriesTitle != null) {
                    Text(
                        existingSeriesTitle,
                        fontSize = 11.sp,
                        fontStyle = FontStyle.Italic,
                        color = Cmd.FgMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp).widthIn(max = 260.dp),
                    )
                }
                val closeFocus = rememberFocusState()
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (isTv) 44.dp else if (narrow) 30.dp else 32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Cmd.Bg2)
                        .border(1.dp, Cmd.Border, RoundedCornerShape(8.dp))
                        .then(
                            if (isTv) {
                                Modifier
                                    .focusRing(closeFocus.focused, 8.dp)
                                    .tvClickable(onFocused = closeFocus::set, onClick = onDismiss)
                            } else {
                                Modifier.clickable(onClick = onDismiss)
                            },
                        ),
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Close",
                        tint = if (closeFocus.focused) Cmd.Fg else Cmd.FgMuted,
                        modifier = Modifier.size(if (isTv) 22.dp else 16.dp),
                    )
                }
            }
            // .editorial-rule: a 1px line fading out to the right.
            Box(
                Modifier
                    .padding(start = padH, end = padH, top = 6.dp, bottom = 16.dp)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Brush.horizontalGradient(listOf(Cmd.BorderStrong, Color.Transparent))),
            )

            Box(modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = padH)) {
                if (stage == 0) {
                    SearchStage(
                        searchValue = searchValue,
                        onSearchValue = { searchValue = it },
                        // IME Search / a voice result skips the 800ms debounce —
                        // the user has explicitly said "go".
                        onSubmitSearch = {
                            searchValue = it
                            debounced = it
                        },
                        searching = searching,
                        searchingAltNames = searchingAltNames,
                        sources = sources,
                        selectedSources = selectedSources,
                        sourcesExpanded = sourcesExpanded,
                        onToggleSourcesExpanded = { sourcesExpanded = !sourcesExpanded },
                        results = results,
                        selectedRows = selectedRows,
                        baseUrl = baseUrl,
                    )
                } else {
                    ConfirmStage(
                        rows = confirmRows,
                        onRows = { confirmRows = it },
                        baseUrl = baseUrl,
                        augmented = augmented,
                        showMoreOptions = existingSeriesId == null,
                        storagePath = storagePath,
                        onStoragePath = { storagePath = it },
                    )
                }
            }

            // ── Merge notice ─────────────────────────────────────────────
            // Not an error: the add is legitimate, it just will not create a new
            // series. Shown before the user commits, because after the fact it
            // is invisible — the sheet closes and nothing appears to happen.
            val merge = mergeWarning
            if (merge != null && stage == 1) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .border(1.dp, RenzoColors.Primary.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = RenzoColors.Primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        merge,
                        color = RenzoColors.Foreground,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }

            // ── Error banner ─────────────────────────────────────────────
            val err = error
            if (err != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .border(1.dp, RenzoColors.Red.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = RenzoColors.Red,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        err,
                        style = MaterialTheme.typography.bodySmall,
                        color = RenzoColors.Red,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }

            // ── CTA row (.cta-row: bg-1, top hairline, mono meta) ────────
            // Phones stack it: meta centred over full-width buttons.
            val metaText = if (stage == 0) {
                "${results.size} results · ${selectedRows.size} selected"
            } else {
                val sel = confirmRows.filter { it.isSelected }
                "${sel.size} sources · ${sel.sumOf { it.chapterCount }} chapters"
            }
            val ctaButtons: @Composable RowScope.() -> Unit = {
                val backFocus = rememberFocusState()
                val backEnabled = stage > 0 && !pending
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .then(if (narrow) Modifier.weight(1f) else Modifier)
                        .height(if (isTv) 44.dp else 38.dp)
                        .alpha(if (backEnabled) 1f else 0.5f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .border(1.dp, Cmd.BorderStrong, RoundedCornerShape(8.dp))
                        .then(
                            if (isTv) {
                                Modifier
                                    .focusRing(backFocus.focused, 8.dp)
                                    .tvClickable(onFocused = backFocus::set, onClick = { if (backEnabled) stage = 0 })
                            } else {
                                Modifier.clickable(enabled = backEnabled) { stage = 0 }
                            },
                        )
                        .padding(horizontal = 14.dp),
                ) {
                    Text("Back", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Cmd.Fg)
                }
                val canProgress = if (stage == 0) selectedRows.isNotEmpty() else confirmRows.any { it.isSelected }
                val ctaFocus = rememberFocusState()
                val ctaEnabled = canProgress && !pending
                run {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .padding(start = 10.dp)
                            .then(if (narrow) Modifier.weight(1f) else Modifier)
                            .height(if (isTv) 44.dp else 38.dp)
                            .alpha(if (ctaEnabled) 1f else 0.5f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(RenzoColors.Primary)
                            // The CTA's onClick is a long coroutine block, so it
                            // keeps its clickable (already D-pad activatable) and
                            // only gains the ring + focus reporting.
                            .then(
                                if (isTv) {
                                    Modifier
                                        .focusRing(ctaFocus.focused, 8.dp)
                                        .onFocusChanged { ctaFocus.set(it.isFocused) }
                                } else {
                                    Modifier
                                },
                            )
                            .clickable(enabled = ctaEnabled) {
                                scope.launch {
                                    pending = true
                                    error = null
                                    if (stage == 0) {
                                        val picks = buildJsonArrayOfSelected(rawResults, selectedRows.toSet())
                                        // Surface the server's OWN words. This
                                        // used to swallow the exception with
                                        // getOrNull(), so a 500, a timeout and a
                                        // dead source all read as one generic
                                        // line with nothing to act on.
                                        val attempt = runCatching {
                                            api?.augment(picks)
                                                ?: error("Not connected to a server.")
                                        }
                                        val response = attempt.getOrNull()
                                        if (response == null) {
                                            error = attempt.exceptionOrNull()
                                                ?.serverErrorMessage("Failed to load series details.")
                                                ?: "Failed to load series details."
                                        } else {
                                            val rows = buildConfirmRows(response)
                                            if (rows.isEmpty()) {
                                                error = droppedMessage(response)
                                            } else {
                                                augmented = response
                                                confirmRows = rows
                                                storagePath = null
                                                stage = 1
                                                // The augment response reports whether this
                                                // already matches something in the library.
                                                // Say so BEFORE the user commits: otherwise
                                                // "Add" silently becomes "edit that other
                                                // series", which is how a Hourglass source
                                                // ended up attached to Backstabbed.
                                                mergeWarning = if (
                                                    existingSeriesId == null &&
                                                    runCatching {
                                                        response["existingSeries"]?.jsonPrimitive?.content == "true"
                                                    }.getOrNull() == true
                                                ) {
                                                    "This matches a series already in your library. " +
                                                        "Adding will attach these sources to it rather than " +
                                                        "creating a new series."
                                                } else {
                                                    null
                                                }
                                            }
                                        }
                                    } else {
                                        // confirmRows are indexed into augmented["series"]; if
                                        // they ever disagree the payload silently loses sources.
                                        val augmentedSize = augmented?.get("series")
                                            ?.let { runCatching { it.jsonArray.size }.getOrNull() } ?: 0
                                        val payload = augmented
                                            ?.takeIf { confirmRows.isNotEmpty() && confirmRows.size == augmentedSize }
                                            ?.let { buildSubmitPayload(it, confirmRows, existingSeriesId, storagePath) }
                                        val chosen = payload?.get("series")
                                            ?.let { runCatching { it.jsonArray.size }.getOrNull() } ?: 0
                                        if (payload == null) {
                                            error = "Series details are out of date — go back and press Next again."
                                        } else if (chosen == 0) {
                                            // The server answers 400 "No series provided
                                            // to add" for this, which surfaces as a bare
                                            // failure. Catch it here where we can say
                                            // what the user actually needs to do.
                                            error = "Select at least one source to add."
                                        } else {
                                            // NOT `api?.addSeries(...)`: with a
                                            // safe-call, a null api makes the whole
                                            // expression null, runCatching SUCCEEDS,
                                            // and the sheet closes as though the
                                            // series had been added — while nothing
                                            // was ever sent.
                                            val browse = api
                                            if (browse == null) {
                                                error = "Not connected to a server."
                                                pending = false
                                                return@launch
                                            }
                                            runCatching { browse.addSeries(payload) }
                                                .onSuccess { resp ->
                                                    // A 2xx is not proof it was stored. The
                                                    // endpoint answers {"id": ...}; without
                                                    // one, something accepted the request
                                                    // and did nothing — which is precisely
                                                    // the "it says it added but the server
                                                    // never got it" symptom. Do not close
                                                    // the sheet on that.
                                                    val newId = runCatching {
                                                        resp["id"]?.jsonPrimitive?.content
                                                    }.getOrNull()
                                                    // Server-side merge report (additive field,
                                                    // 2026-08-13): the add matched a series that
                                                    // already existed and UPDATED it instead of
                                                    // creating one. In add-sources mode that is
                                                    // exactly what was asked for; on a normal add
                                                    // it is the silent-edit damage — say so and
                                                    // keep the sheet open.
                                                    val merged = runCatching {
                                                        resp["merged"]?.jsonPrimitive?.content == "true"
                                                    }.getOrNull() ?: false
                                                    if (merged && existingSeriesId == null) {
                                                        error = "That matched a series already in " +
                                                            "your library, so its sources were " +
                                                            "updated instead of a new series " +
                                                            "being added."
                                                    } else if (newId.isNullOrBlank()) {
                                                        error = "The server accepted the request " +
                                                            "but returned no series id. Response: " +
                                                            resp.toString().take(200)
                                                    } else {
                                                        // The server said it stored this. Prove it
                                                        // appears in THIS account's library before
                                                        // claiming success — "added, id returned,
                                                        // still not there" is the whole symptom,
                                                        // and it usually means the add landed under
                                                        // a different user than the one you are
                                                        // browsing with elsewhere.
                                                        val extras = renzoApp.network
                                                            .currentServiceOf<LibraryExtrasApi>()
                                                        val present = runCatching {
                                                            extras?.library(false)?.any { it.id == newId }
                                                        }.getOrNull()
                                                        if (present == false) {
                                                            val who = runCatching {
                                                                renzoApp.network.currentApi()?.me()?.username
                                                            }.getOrNull().orEmpty()
                                                            error = buildString {
                                                                append("Server created the series (id ")
                                                                append(newId.take(8))
                                                                append("…) but it is not in this account's library")
                                                                if (who.isNotBlank()) append(", signed in as $who")
                                                                append(". Check whether the web UI is signed in as the same user.")
                                                            }
                                                        } else {
                                                            onAdded()
                                                        }
                                                    }
                                                }
                                                .onFailure {
                                                    // it.message on an HttpException is just
                                                    // "HTTP 500 Internal Server Error"; the
                                                    // status and body carry the real reason,
                                                    // and there is no adb here to read them.
                                                    error = it.addFailureDetail()
                                                }
                                        }
                                    }
                                    pending = false
                                }
                            }
                            .padding(horizontal = 18.dp),
                    ) {
                        if (pending) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 1.5.dp,
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            Icon(
                                if (stage == 0) Icons.Filled.Check else Icons.Filled.Add,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            if (stage == 0) "Next" else if (canAddSeries) "Add Series" else "Request Series",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Cmd.Border))
            val ctaBg = Modifier.fillMaxWidth().background(Cmd.Bg1)
            if (narrow) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = ctaBg.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(metaText, fontFamily = MonoFamily, fontSize = 11.sp, color = Cmd.FgMuted)
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), content = ctaButtons)
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = ctaBg.padding(horizontal = 24.dp, vertical = 14.dp),
                ) {
                    Text(
                        metaText,
                        fontFamily = MonoFamily,
                        fontSize = 12.sp,
                        color = Cmd.FgMuted,
                        modifier = Modifier.weight(1f),
                    )
                    ctaButtons()
                }
            }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        if (!isTv) {
            // index.tsx DialogContent: a floating card on every screen size —
            // top 10vh (8vh on phones), w min(980, 100vw-48) / 100vw-24 on
            // phones. Outside taps dismiss on phones only; the web blocks
            // them on desktop so a stray click doesn't lose a search.
            Box(
                contentAlignment = Alignment.TopCenter,
                modifier = Modifier
                    .fillMaxSize()
                    .background(RenzoColors.DialogScrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { if (narrow) onDismiss() },
                    )
                    .padding(
                        top = screenHeightDp() * (if (narrow) 0.08f else 0.1f),
                        bottom = 24.dp,
                        start = if (narrow) 12.dp else 24.dp,
                        end = if (narrow) 12.dp else 24.dp,
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 980.dp)
                        .fillMaxWidth()
                        .height(minOf(screenHeightDp() * 0.86f, 900.dp))
                        // .cmd-card: translucent glass over the dimmed page
                        // (Compose has no backdrop blur, so the page shows
                        // through slightly sharper than on the web).
                        .clip(RoundedCornerShape(if (narrow) 12.dp else 14.dp))
                        .background(Cmd.Glass)
                        .border(1.dp, Cmd.BorderStrong, RoundedCornerShape(if (narrow) 12.dp else 14.dp))
                        // Swallow clicks so interacting with the card never
                        // falls through to the overlay's dismiss.
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {},
                ) {
                    sheetContent()
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(RenzoColors.Background),
            ) {
                sheetContent()
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Stage 1
// ---------------------------------------------------------------------------

@Composable
private fun SearchStage(
    searchValue: String,
    onSearchValue: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    searching: Boolean,
    searchingAltNames: Boolean,
    sources: List<SearchSourceDto>,
    selectedSources: MutableList<String>,
    sourcesExpanded: Boolean,
    onToggleSourcesExpanded: () -> Unit,
    results: List<LinkedSeriesRowDto>,
    selectedRows: MutableList<String>,
    baseUrl: String,
) {
    val isTv = LocalIsTv.current
    Column(modifier = Modifier.fillMaxSize()) {
        // Search input row. On TV this becomes the bordered field + mic (voice
        // fills the field and searches, but the transcript stays editable — a
        // romanised title comes back mangled often enough that the user has to
        // be able to fix it in place).
        if (isTv) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(modifier = Modifier.weight(1f)) {
                    TvSearchBar(
                        value = searchValue,
                        onValueChange = onSearchValue,
                        onSubmit = onSubmitSearch,
                        placeholder = "Search for a series…",
                        voicePrompt = "Say the series title",
                    )
                }
                if (searching) {
                    CircularProgressIndicator(
                        color = RenzoColors.MutedForeground,
                        strokeWidth = 2.dp,
                        modifier = Modifier.padding(end = 16.dp).size(20.dp),
                    )
                }
            }
        } else {
            // .cmd-input-wrap: big Fraunces input over a hairline.
            val narrow = screenWidthDp() < 640.dp
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (narrow) 6.dp else 8.dp, bottom = if (narrow) 12.dp else 14.dp),
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = Cmd.FgMuted,
                    modifier = Modifier.size(22.dp),
                )
                val inputStyle = TextStyle(
                    fontFamily = FrauncesFamily,
                    fontSize = if (narrow) 21.sp else 26.sp,
                    letterSpacing = (if (narrow) -0.42 else -0.52).sp,
                    color = Cmd.Fg,
                )
                val focusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
                BasicTextField(
                    value = searchValue,
                    onValueChange = { onSearchValue(it.oneLine()) },
                    singleLine = true,
                    textStyle = inputStyle,
                    cursorBrush = SolidColor(RenzoColors.Primary),
                    decorationBox = { inner ->
                        Box(modifier = Modifier.padding(start = if (narrow) 10.dp else 14.dp, top = 4.dp, bottom = 4.dp)) {
                            if (searchValue.isEmpty()) {
                                Text(
                                    "Search for a series…",
                                    style = inputStyle.copy(color = Cmd.FgDim, fontStyle = FontStyle.Italic),
                                    maxLines = 1,
                                )
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f).focusRequester(focusRequester),
                )
                Box(Modifier.padding(start = 10.dp).size(18.dp), contentAlignment = Alignment.Center) {
                    if (searching) {
                        CircularProgressIndicator(
                            color = Cmd.FgMuted,
                            strokeWidth = 1.5.dp,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Cmd.Border))
        }

        // Sources selector — its own row, right-aligned (.cmd-sources-row):
        // the MultiSelectSources trigger and its dropdown. TV keeps the
        // inline list below, which a D-pad can walk.
        if (sources.isNotEmpty() && !isTv) {
            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
            ) {
                Box {
                    val count = selectedSources.size
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .height(34.dp)
                            .widthIn(max = 220.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Cmd.Bg2)
                            .border(1.dp, Cmd.BorderStrong, RoundedCornerShape(8.dp))
                            .clickable(onClick = onToggleSourcesExpanded)
                            .padding(horizontal = 14.dp),
                    ) {
                        Text(
                            when (count) {
                                0 -> "Select sources"
                                sources.size -> "All sources"
                                1 -> "1 source"
                                else -> "$count sources"
                            },
                            fontFamily = MonoFamily,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.23.sp,
                            color = Cmd.Fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = Cmd.Fg.copy(alpha = 0.5f),
                            modifier = Modifier.padding(start = 8.dp).size(16.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = sourcesExpanded,
                        onDismissRequest = onToggleSourcesExpanded,
                        containerColor = RenzoColors.Popover,
                    ) {
                        // Fixed width INSIDE the menu: DropdownMenu sizes by
                        // intrinsics, which must not descend into a lazy list
                        // (same trap as BrowseScreen's tag popover).
                        Column(Modifier.width(320.dp)) {
                            val allSelected = selectedSources.size == sources.size
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val wasAll = allSelected
                                        selectedSources.clear()
                                        if (!wasAll) {
                                            selectedSources.addAll(
                                                sources.mapNotNull { it.mihonProviderId.takeIf(String::isNotBlank) },
                                            )
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                CheckBox(allSelected)
                                Text(
                                    "Select All",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Cmd.Fg,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                            HorizontalDivider(color = RenzoColors.Border)
                            Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                                sources.forEach { source ->
                                    val checked = selectedSources.contains(source.mihonProviderId)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (checked) {
                                                    selectedSources.remove(source.mihonProviderId)
                                                } else {
                                                    selectedSources.add(source.mihonProviderId)
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        CheckBox(checked)
                                        Text(
                                            if (source.language == "all") "🌐" else flagForLanguage(source.language),
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(start = 8.dp),
                                        )
                                        Text(
                                            source.provider,
                                            fontSize = 14.sp,
                                            color = Cmd.Fg,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(start = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (sources.isNotEmpty() && isTv) {
            val expandFocus = rememberFocusState()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isTv) {
                            Modifier
                                .padding(horizontal = 12.dp)
                                .tvFocusTarget(
                                    focused = expandFocus.focused,
                                    onFocused = expandFocus::set,
                                    radius = 8.dp,
                                    fill = RenzoColors.Card,
                                    onClick = onToggleSourcesExpanded,
                                )
                        } else {
                            Modifier.clickable(onClick = onToggleSourcesExpanded)
                        },
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    "Sources: ${selectedSources.size}/${sources.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = RenzoColors.MutedForeground,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (sourcesExpanded) "Hide" else "Choose…",
                    style = MaterialTheme.typography.labelMedium,
                    color = RenzoColors.Primary,
                )
            }
            if (sourcesExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = if (isTv) 320.dp else 220.dp)
                        .padding(horizontal = 16.dp),
                ) {
                    // Select all / none. Note that selecting everything makes
                    // each search query every installed extension live, which
                    // is slow enough to trip a proxy's gateway timeout — hence
                    // the count next to it rather than a silent toggle.
                    val allSelected = selectedSources.size == sources.size && sources.isNotEmpty()
                    val allFocus = rememberFocusState()
                    val toggleAll = {
                        if (allSelected) {
                            selectedSources.clear()
                        } else {
                            selectedSources.clear()
                            selectedSources.addAll(
                                sources.mapNotNull { it.mihonProviderId.takeIf(String::isNotBlank) },
                            )
                        }
                        Unit
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isTv) {
                                    Modifier.tvFocusTarget(
                                        focused = allFocus.focused,
                                        onFocused = allFocus::set,
                                        radius = 8.dp,
                                        fill = RenzoColors.Card,
                                        onClick = toggleAll,
                                    )
                                } else {
                                    Modifier.clickable(onClick = toggleAll)
                                },
                            )
                            .padding(horizontal = if (isTv) 8.dp else 0.dp, vertical = if (isTv) 10.dp else 6.dp),
                    ) {
                        CheckBox(allSelected)
                        Text(
                            if (allSelected) "Select none" else "Select all",
                            style = MaterialTheme.typography.bodyMedium,
                            color = RenzoColors.Primary,
                            modifier = Modifier.padding(start = 8.dp).weight(1f),
                        )
                        Text(
                            "${selectedSources.size}/${sources.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = RenzoColors.MutedForeground,
                        )
                    }
                    HorizontalDivider(color = RenzoColors.Border)
                    LazyColumn {
                        items(sources, key = { it.mihonProviderId }) { source ->
                            val checked = selectedSources.contains(source.mihonProviderId)
                            val sourceFocus = rememberFocusState()
                            val toggleSource = {
                                if (checked) {
                                    selectedSources.remove(source.mihonProviderId)
                                } else {
                                    selectedSources.add(source.mihonProviderId)
                                }
                                Unit
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isTv) {
                                            // Ticked (colour + box) is state and
                                            // survives the cursor moving on; the
                                            // ring is only ever focus.
                                            Modifier.tvFocusTarget(
                                                focused = sourceFocus.focused,
                                                onFocused = sourceFocus::set,
                                                radius = 8.dp,
                                                fill = RenzoColors.Card,
                                                onClick = toggleSource,
                                            )
                                        } else {
                                            Modifier.clickable(onClick = toggleSource)
                                        },
                                    )
                                    .padding(
                                        horizontal = if (isTv) 8.dp else 0.dp,
                                        vertical = if (isTv) 10.dp else 6.dp,
                                    ),
                            ) {
                                CheckBox(checked)
                                Text(
                                    source.provider,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isTv) {
                                        tvContentColor(checked, sourceFocus.focused)
                                    } else {
                                        RenzoColors.Foreground
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                                )
                                Text(
                                    source.language.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RenzoColors.MutedForeground,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isTv) HorizontalDivider(color = RenzoColors.Border)

        // Results.
        when {
            selectedSources.isEmpty() -> CenteredNote("Pick at least one source to search")
            searchValue.isEmpty() -> CenteredNote("Start typing to search…")
            results.isEmpty() && !searching && !searchingAltNames -> CenteredNote(
                if (searchValue.trim().length < 3) {
                    "Keep typing — search starts at 3 characters"
                } else {
                    "No results found"
                },
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
            ) {
                items(results, key = { it.rowId }) { series ->
                    val isSelected = selectedRows.contains(series.rowId)
                    val rowFocus = rememberFocusState()
                    val toggleRow = {
                        if (isSelected) {
                            selectedRows.remove(series.rowId)
                        } else {
                            selectedRows.add(series.rowId)
                            // First pick also brings in its linked ids.
                            if (selectedRows.size == 1) {
                                series.linkedIds.forEach { linked ->
                                    if (!selectedRows.contains(linked)) selectedRows.add(linked)
                                }
                            }
                        }
                        Unit
                    }
                    // .res-row: accent bar / 48x72 cover / body / "✓ added".
                    val narrow = screenWidthDp() < 640.dp
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp)
                            .clip(RoundedCornerShape(6.dp))
                            // The primary wash is selection ("picked"); the ring
                            // is focus. A row can be both, and reads as both.
                            .then(
                                if (isSelected) {
                                    Modifier
                                        .background(Color.White.copy(alpha = 0.02f))
                                        .background(
                                            Brush.horizontalGradient(
                                                0f to RenzoColors.Primary.copy(alpha = 0.08f),
                                                0.6f to RenzoColors.Primary.copy(alpha = 0.02f),
                                                1f to Color.Transparent,
                                            ),
                                        )
                                        .border(1.dp, RenzoColors.Primary.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                } else {
                                    Modifier
                                },
                            )
                            .then(
                                if (isTv) {
                                    Modifier
                                        .focusRing(rowFocus.focused, 8.dp)
                                        .tvClickable(onFocused = rowFocus::set, onClick = toggleRow)
                                } else {
                                    Modifier.clickable(onClick = toggleRow)
                                },
                            )
                            .padding(horizontal = if (narrow) 8.dp else 10.dp, vertical = 8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(if (narrow) 66.dp else 72.dp)
                                .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                                .background(if (isSelected) RenzoColors.Primary else Color.Transparent),
                        )
                        Box(
                            modifier = Modifier
                                .padding(start = if (narrow) 11.dp else 14.dp)
                                .width(if (narrow) 44.dp else 48.dp)
                                .height(if (narrow) 66.dp else 72.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Cmd.Bg2)
                                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(4.dp)),
                        ) {
                            if (!series.thumbnailUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = absoluteUrl(baseUrl, series.thumbnailUrl),
                                    contentDescription = series.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            CoverSheen(Modifier.matchParentSize(), bottom = 0.55f)
                        }
                        Column(modifier = Modifier.padding(start = if (narrow) 11.dp else 14.dp).weight(1f)) {
                            Text(
                                series.title,
                                fontSize = 14.sp,
                                color = if (isSelected) Color.White else Cmd.Fg,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            // Found under another name (twin: web search-series-step.tsx):
                            // the title above is the searched name; say what the source calls it.
                            series.foundAs?.let { foundAs ->
                                Text(
                                    "Listed as “${series.sourceTitle ?: series.title}” · found as “$foundAs”",
                                    fontSize = 11.5.sp,
                                    color = Cmd.FgMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
                                SrcBadge(series.provider)
                                Text(
                                    flagForLanguage(series.lang),
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                        if (isSelected && !narrow) {
                            Text(
                                "✓ added",
                                fontFamily = MonoFamily,
                                fontSize = 10.5.sp,
                                color = RenzoColors.Primary,
                                modifier = Modifier
                                    .padding(start = 14.dp)
                                    .border(1.dp, RenzoColors.Primary.copy(alpha = 0.3f), RoundedCornerShape(50))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (searchingAltNames) {
                    item(key = "alt-names-pending") {
                        Text(
                            "Also searching other names…",
                            style = MaterialTheme.typography.bodySmall,
                            color = RenzoColors.MutedForeground,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Stage 2
// ---------------------------------------------------------------------------

/** One augmented source, with the four per-source switches the web exposes. */
data class ConfirmRow(
    val index: Int,
    val provider: String,
    val scanlator: String,
    val lang: String,
    val title: String,
    val thumbnailUrl: String?,
    val chapterCount: Int,
    /** Highest chapter number the source lists; null when none parses. */
    val maxChapter: Double? = null,
    /** How many listed chapters are decimals (57.1): snipers pad the count with them. */
    val decimalChapters: Int = 0,
    val isSelected: Boolean,
    val author: String = "",
    val artist: String = "",
    val genres: List<String> = emptyList(),
    val description: String = "",
    val suggestedFilename: String = "",
    val type: String = "",
    val isStorage: Boolean,
    val useCover: Boolean,
    val useTitle: Boolean,
    val useStatus: Boolean,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfirmStage(
    rows: List<ConfirmRow>,
    onRows: (List<ConfirmRow>) -> Unit,
    baseUrl: String,
    augmented: JsonObject?,
    showMoreOptions: Boolean,
    storagePath: String?,
    onStoragePath: (String) -> Unit,
) {
    // Transliterated from confirm-series-step.tsx: the series title in
    // Fraunces, then the meta panel (cover, author, genres, synopsis) beside
    // the source table. Phones stack them and swap the table for cards.
    val narrow = screenWidthDp() < 640.dp
    val titleRow = rows.firstOrNull { it.useTitle }
    val coverRow = rows.firstOrNull { it.useCover } ?: rows.firstOrNull()
    val displayTitle = titleRow?.title ?: coverRow?.title.orEmpty()

    // Cover / Title / Status belong to one source at a time (checking one
    // clears the others); Permanent Source is per source.
    fun setStorage(row: ConfirmRow, on: Boolean) =
        onRows(rows.map { if (it.index == row.index) it.copy(isStorage = on) else it })
    fun setCover(row: ConfirmRow, on: Boolean) =
        onRows(rows.map { it.copy(useCover = if (it.index == row.index) on else if (on) false else it.useCover) })
    fun setTitle(row: ConfirmRow, on: Boolean) =
        onRows(rows.map { it.copy(useTitle = if (it.index == row.index) on else if (on) false else it.useTitle) })
    fun setStatus(row: ConfirmRow, on: Boolean) =
        onRows(rows.map { it.copy(useStatus = if (it.index == row.index) on else if (on) false else it.useStatus) })
    fun toggle(row: ConfirmRow) =
        onRows(rows.map { if (it.index == row.index) it.copy(isSelected = !it.isSelected) else it })

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        if (displayTitle.isNotBlank()) {
            Text(
                displayTitle,
                fontFamily = FrauncesFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (narrow) 28.sp else 34.sp,
                lineHeight = if (narrow) 29.sp else 35.sp,
                letterSpacing = (if (narrow) -0.7 else -0.85).sp,
                color = Cmd.Fg,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
        val meta: @Composable () -> Unit = { ConfirmMeta(coverRow, displayTitle, baseUrl, narrow) }
        val table: @Composable () -> Unit = {
            Column {
                if (!narrow) SourceTableHead(rows, onRows)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.25f))
                        .border(1.dp, Cmd.Border, RoundedCornerShape(8.dp)),
                ) {
                    if (!narrow) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.White.copy(alpha = 0.02f))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Spacer(Modifier.width(80.dp))
                            TableHeadText("Source", Modifier.weight(1f))
                            TableHeadText("Chapters", Modifier.width(90.dp), TextAlign.End)
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Cmd.BorderStrong))
                    }
                    rows.forEachIndexed { i, row ->
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Cmd.Border))
                        if (narrow) SourceCard(row, baseUrl) { toggle(row) } else SourceTableRow(row, baseUrl) { toggle(row) }
                        if (row.isSelected) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(Cmd.Border))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(if (narrow) 10.dp else 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.15f))
                                    .padding(start = if (narrow) 12.dp else 94.dp, end = 14.dp, top = 8.dp, bottom = 12.dp),
                            ) {
                                LabeledSwitch(if (narrow) "Permanent" else "Permanent Source", row.isStorage) { setStorage(row, it) }
                                LabeledSwitch(if (narrow) "Cover" else "Use as Cover", row.useCover) { setCover(row, it) }
                                LabeledSwitch(if (narrow) "Title" else "Use as Title", row.useTitle) { setTitle(row, it) }
                                LabeledSwitch(if (narrow) "Status" else "Use as Status", row.useStatus) { setStatus(row, it) }
                            }
                        }
                    }
                }
                if (showMoreOptions && titleRow != null && augmented != null) {
                    MoreOptions(titleRow, augmented, storagePath, onStoragePath)
                }
            }
        }
        if (narrow) {
            meta()
            Spacer(Modifier.height(18.dp))
            table()
        } else {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.width(180.dp)) { meta() }
                Spacer(Modifier.width(24.dp))
                Box(Modifier.weight(1f)) { table() }
            }
        }
        Box(Modifier.padding(top = 18.dp).fillMaxWidth().height(1.dp).background(Cmd.Border))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfirmMeta(coverRow: ConfirmRow?, displayTitle: String, baseUrl: String, narrow: Boolean) {
    Column(horizontalAlignment = if (narrow) Alignment.CenterHorizontally else Alignment.Start, modifier = Modifier.fillMaxWidth()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .then(if (narrow) Modifier.widthIn(max = 240.dp).fillMaxWidth() else Modifier.width(180.dp))
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.linearGradient(listOf(Cmd.Bg2, Cmd.Bg1)))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp)),
        ) {
            val url = coverRow?.thumbnailUrl
            if (!url.isNullOrBlank()) {
                AsyncImage(
                    model = absoluteUrl(baseUrl, url),
                    contentDescription = displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                CoverSheen(Modifier.matchParentSize(), bottom = 0.7f)
            } else {
                Text(
                    displayTitle.split(" ").take(2).mapNotNull { it.firstOrNull() }.joinToString("").uppercase(),
                    color = Cmd.FgDim,
                )
            }
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            val author = coverRow?.author.orEmpty()
            val artist = coverRow?.artist.orEmpty()
            if (author.isNotBlank()) {
                Text(
                    "by $author" + if (artist.isNotBlank() && artist != author) " · art $artist" else "",
                    fontSize = 14.sp,
                    fontStyle = FontStyle.Italic,
                    color = RenzoColors.MutedForeground,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            val genres = coverRow?.genres.orEmpty().take(4)
            if (genres.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    genres.forEach { g ->
                        Text(
                            g,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = Cmd.FgMuted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.04f))
                                .border(1.dp, Cmd.Border, RoundedCornerShape(50))
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            val synopsis = coverRow?.description.orEmpty()
            if (synopsis.isNotBlank()) {
                Text(
                    synopsis,
                    fontSize = 12.5.sp,
                    lineHeight = 19.4.sp,
                    color = Cmd.FgMuted,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/** .src-table-head: "Track from these sources", the N OF M pill, Select all. */
@Composable
private fun SourceTableHead(rows: List<ConfirmRow>, onRows: (List<ConfirmRow>) -> Unit) {
    val selected = rows.count { it.isSelected }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
    ) {
        Text(
            buildAnnotatedString {
                append("Track from ")
                withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = Cmd.FgMuted)) { append("these sources") }
            },
            fontFamily = FrauncesFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            color = Cmd.Fg,
            modifier = Modifier.weight(1f),
        )
        if (selected > 0) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(RenzoColors.Primary.copy(alpha = 0.12f))
                    .border(1.dp, RenzoColors.Primary.copy(alpha = 0.3f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(RenzoColors.Primary))
                Text(
                    "$selected OF ${rows.size}",
                    fontFamily = MonoFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.44.sp,
                    color = lerp(RenzoColors.Primary, Color.White, 0.55f),
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
        if (rows.size > 1) {
            val all = selected == rows.size
            Text(
                if (all) "DESELECT ALL" else "SELECT ALL",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                color = Cmd.FgMuted,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(RoundedCornerShape(50))
                    .border(1.dp, RenzoColors.Border, RoundedCornerShape(50))
                    .pressable(50.dp) { onRows(rows.map { it.copy(isSelected = !all) }) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun TableHeadText(text: String, modifier: Modifier, align: TextAlign = TextAlign.Start) {
    Text(
        text.uppercase(),
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        color = Cmd.FgDim,
        textAlign = align,
        modifier = modifier,
    )
}

/** .src-trow: checkbox / 32x48 cover / name + flag / chapter cell. */
@Composable
private fun SourceTableRow(row: ConfirmRow, baseUrl: String, onToggle: () -> Unit) {
    val active = row.isSelected
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (active) {
                    Modifier
                        .background(
                            Brush.horizontalGradient(
                                0f to RenzoColors.Primary.copy(alpha = 0.06f),
                                0.6f to Color.Transparent,
                            ),
                        )
                        .drawBehind { drawRect(RenzoColors.Primary, size = Size(2.dp.toPx(), size.height)) }
                } else {
                    Modifier
                },
            )
            .pressable(0.dp, onToggle)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(Modifier.width(24.dp)) { CheckBox(active) }
        MiniCover(row, baseUrl, Modifier.padding(start = 12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
        ) {
            Text(
                row.provider,
                fontSize = 13.sp,
                color = Cmd.Fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(flagForLanguage(row.lang), fontSize = 12.sp, modifier = Modifier.padding(start = 10.dp))
            if (row.scanlator.isNotBlank() && row.scanlator != row.provider) {
                Text(
                    "· ${row.scanlator}",
                    fontSize = 10.sp,
                    color = RenzoColors.MutedForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(90.dp)) {
            Text(
                "${row.chapterCount} ch",
                fontFamily = MonoFamily,
                fontSize = 11.5.sp,
                color = Cmd.FgMuted.copy(alpha = 0.5f),
            )
            row.maxChapter?.let {
                Text("up to ${formatChapter(it)}", fontFamily = MonoFamily, fontSize = 10.sp, color = Cmd.FgDim, maxLines = 1)
            }
            if (row.decimalChapters > 0) {
                Text("${row.decimalChapters} decimal", fontFamily = MonoFamily, fontSize = 10.sp, color = Cmd.FgDim, maxLines = 1)
            }
        }
    }
}

/** .src-card: the phone layout of one source. */
@Composable
private fun SourceCard(row: ConfirmRow, baseUrl: String, onToggle: () -> Unit) {
    val active = row.isSelected
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(if (active) RenzoColors.Primary.copy(alpha = 0.15f) else Cmd.Bg2)
            .pressable(0.dp, onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        CheckBox(active)
        MiniCover(row, baseUrl, Modifier.padding(start = 10.dp))
        Column(modifier = Modifier.padding(start = 10.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.provider,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Cmd.Fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(flagForLanguage(row.lang), fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
                if (row.scanlator.isNotBlank() && row.scanlator != row.provider) {
                    Text(
                        "· ${row.scanlator}",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Cmd.FgMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            val num = SpanStyle(color = Cmd.Fg, fontWeight = FontWeight.Bold)
            val sep = SpanStyle(color = Cmd.FgMuted.copy(alpha = 0.4f))
            Text(
                buildAnnotatedString {
                    append(row.lang.uppercase())
                    withStyle(sep) { append("  ·  ") }
                    withStyle(num) { append(row.chapterCount.toString()) }
                    append(" chapters")
                    row.maxChapter?.let {
                        withStyle(sep) { append("  ·  ") }
                        append("up to ch ")
                        withStyle(num) { append(formatChapter(it)) }
                    }
                    if (row.decimalChapters > 0) {
                        withStyle(sep) { append("  ·  ") }
                        withStyle(num) { append(row.decimalChapters.toString()) }
                        append(" decimal")
                    }
                },
                fontFamily = MonoFamily,
                fontSize = 11.sp,
                color = Cmd.FgMuted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun MiniCover(row: ConfirmRow, baseUrl: String, modifier: Modifier) {
    Box(
        modifier
            .width(32.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Brush.linearGradient(listOf(Cmd.Bg2, Cmd.Bg1)))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(3.dp)),
    ) {
        if (!row.thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = absoluteUrl(baseUrl, row.thumbnailUrl),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.45f)),
            ),
        )
    }
}

/** The shadcn Switch (h-5 w-9) with its text-xs label; the label toggles too. */
@Composable
private fun LabeledSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(50)).pressable(50.dp) { onChange(!checked) },
    ) {
        val thumbX by animateDpAsState(if (checked) 16.dp else 0.dp)
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .width(36.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(50))
                .background(if (checked) RenzoColors.Primary else RenzoColors.Secondary)
                .padding(2.dp),
        ) {
            Box(
                Modifier
                    .offset(x = thumbX)
                    .size(16.dp)
                    .clip(RoundedCornerShape(50))
                    .background(RenzoColors.Background),
            )
        }
        Text(label, fontSize = 12.sp, color = Cmd.Fg, modifier = Modifier.padding(start = 6.dp, end = 2.dp))
    }
}

/** "More options": Storage Path + Category (add mode only, as on the web). */
@Composable
private fun MoreOptions(
    titleRow: ConfirmRow,
    augmented: JsonObject,
    storagePath: String?,
    onStoragePath: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val categories = remember(augmented) {
        runCatching {
            augmented["categories"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }
        }.getOrNull().orEmpty()
    }
    val useCategories = runCatching { augmented["useCategoriesForPath"]?.jsonPrimitive?.content == "true" }
        .getOrNull() == true
    val basePath = runCatching { augmented["storageFolderPath"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
    var category by remember(titleRow.index, categories) {
        mutableStateOf(titleRow.type.takeIf { it in categories } ?: categories.firstOrNull().orEmpty())
    }
    // The web recomputes the path whenever the title source or category
    // changes; a hand edit holds until one of those does.
    LaunchedEffect(titleRow.index, titleRow.suggestedFilename, category) {
        if (basePath.isBlank() || titleRow.suggestedFilename.isBlank()) return@LaunchedEffect
        val sep = if ('\\' in basePath) "\\" else "/"
        onStoragePath(
            if (categories.isNotEmpty() && useCategories && category.isNotBlank()) {
                "$basePath$sep$category$sep${titleRow.suggestedFilename}"
            } else {
                "$basePath$sep${titleRow.suggestedFilename}"
            },
        )
    }
    val arrow by animateFloatAsState(if (open) 180f else 0f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(top = 16.dp)
            .clip(RoundedCornerShape(6.dp))
            .pressable(6.dp) { open = !open }
            .padding(vertical = 2.dp),
    ) {
        Icon(
            Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = RenzoColors.MutedForeground,
            modifier = Modifier.size(14.dp).rotate(arrow),
        )
        Text("More options", fontSize = 12.sp, color = RenzoColors.MutedForeground, modifier = Modifier.padding(start = 6.dp))
    }
    if (!open) return
    Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text("Storage Path", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Cmd.Fg)
        BasicTextField(
            value = storagePath ?: basePath,
            onValueChange = { onStoragePath(it.oneLine()) },
            singleLine = true,
            textStyle = TextStyle(fontSize = 13.sp, color = RenzoColors.Foreground),
            cursorBrush = SolidColor(RenzoColors.Foreground),
            modifier = Modifier
                .padding(top = 4.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(RenzoColors.Card)
                .border(1.dp, RenzoColors.Border, RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
        if (categories.isNotEmpty()) {
            Text(
                "Category",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = Cmd.Fg,
                modifier = Modifier.padding(top = 10.dp),
            )
            var menu by remember { mutableStateOf(false) }
            Box(Modifier.padding(top = 4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .widthIn(min = 192.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(RenzoColors.Card)
                        .border(1.dp, RenzoColors.Border, RoundedCornerShape(6.dp))
                        .pressable(6.dp) { menu = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        category.ifBlank { "Select category" },
                        fontSize = 13.sp,
                        color = RenzoColors.Foreground,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = RenzoColors.MutedForeground,
                        modifier = Modifier.padding(start = 8.dp).size(16.dp),
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = RenzoColors.Popover) {
                    categories.forEach { c ->
                        DropdownMenuItem(
                            text = { Text(c, fontSize = 13.sp, color = RenzoColors.Foreground) },
                            onClick = {
                                category = c
                                menu = false
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Click on touch/mouse; focus ring + D-pad select on TV. */
@Composable
private fun Modifier.pressable(radius: Dp, onClick: () -> Unit): Modifier {
    if (!LocalIsTv.current) return this.clickable(onClick = onClick)
    val focus = rememberFocusState()
    return this.focusRing(focus.focused, radius).tvClickable(onFocused = focus::set, onClick = onClick)
}

// ---------------------------------------------------------------------------
// Small pieces
// ---------------------------------------------------------------------------

@Composable
private fun CheckBox(checked: Boolean) {
    // .src-check: 16px, 3px radius, faint white box; filled primary when on.
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(16.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(if (checked) RenzoColors.Primary else Color.White.copy(alpha = 0.03f))
            .border(
                1.dp,
                if (checked) RenzoColors.Primary else Color.White.copy(alpha = 0.22f),
                RoundedCornerShape(3.dp),
            ),
    ) {
        if (checked) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(11.dp),
            )
        }
    }
}

@Composable
private fun CenteredNote(text: String) {
    // .res-list > p: 13px muted, centred, 24px down from the top.
    Text(
        text,
        fontSize = 13.sp,
        color = Cmd.FgMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 24.dp),
    )
}

/** .src-badge: tiny boxed uppercase source name. */
@Composable
private fun SrcBadge(provider: String) {
    Text(
        provider.uppercase(),
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.4.sp,
        color = Cmd.Fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Cmd.Border, RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

/** The ::after sheen on the web's covers: a soft top highlight, a darker foot. */
@Composable
private fun CoverSheen(modifier: Modifier, bottom: Float) {
    Box(
        modifier
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.08f),
                    0.35f to Color.Transparent,
                ),
            )
            .background(
                Brush.verticalGradient(
                    0.5f to Color.Transparent,
                    1f to Color.Black.copy(alpha = bottom),
                ),
            ),
    )
}

/** The web's `--as-*` command-card palette (globals.css). */
private object Cmd {
    val Glass = Color(0xB8121216)       // hsla(240 10% 8% / 0.72)
    val Bg1 = Color(0xFF0E0E11)         // --as-bg-1: 240 9% 6%
    val Bg2 = Color(0xFF131316)         // --as-bg-2: 240 8% 8%
    val Fg = Color(0xFFFAFAFA)          // --as-fg: 0 0% 98%
    val FgMuted = Color(0xFFA3A3A3)     // --as-fg-muted: 0 0% 64%
    val FgDim = Color(0xFF757575)       // --as-fg-dim: 0 0% 46%
    val Border = Color(0x0FFFFFFF)      // --as-border: white 6%
    val BorderStrong = Color(0x1FFFFFFF) // --as-border-strong: white 12%
}

// ---------------------------------------------------------------------------
// JSON plumbing — the augment payload is round-tripped verbatim
// ---------------------------------------------------------------------------

private fun buildJsonArrayOfSelected(raw: JsonArray?, selected: Set<String>): JsonArray {
    val picks = raw.orEmpty().filter { element ->
        val obj = runCatching { element.jsonObject }.getOrNull() ?: return@filter false
        val id = runCatching { obj["mihonId"]?.jsonPrimitive?.content }.getOrNull()
            ?: runCatching { obj["providerId"]?.jsonPrimitive?.content }.getOrNull()
        id != null && selected.contains(id)
    }
    return JsonArray(picks)
}

/**
 * Web handleNext(): pick the first source whose language is in
 * preferredLanguages and default Storage/Cover/Title/Status to it. The confirm
 * step then guarantees at least one selected row.
 */
private fun buildConfirmRows(response: JsonObject): List<ConfirmRow> {
    val series = response["series"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: return emptyList()
    if (series.isEmpty()) return emptyList()
    val preferred = response["preferredLanguages"]?.let { runCatching { it.jsonArray }.getOrNull() }
        ?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }
        .orEmpty()

    var preferredIndex = 0
    outer@ for (lang in preferred) {
        series.forEachIndexed { index, element ->
            val l = runCatching { element.jsonObject["lang"]?.jsonPrimitive?.content }.getOrNull()
            if (l != null && l.equals(lang, ignoreCase = true)) {
                preferredIndex = index
                break@outer
            }
        }
    }

    return series.mapIndexed { index, element ->
        val obj = element.jsonObject
        fun str(key: String): String =
            runCatching { obj[key]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        val numbers = runCatching {
            obj["chapters"]?.jsonArray?.mapNotNull { c ->
                val o = c.jsonObject
                // PascalCase on the wire: the server sets no JSON naming policy.
                (o["Number"] ?: o["ChapterNumber"] ?: o["number"] ?: o["chapterNumber"])
                    ?.jsonPrimitive?.content?.toDoubleOrNull()
            }?.filter { it >= 0 && it.isFinite() }
        }.getOrNull().orEmpty()
        ConfirmRow(
            index = index,
            provider = str("provider"),
            scanlator = str("scanlator"),
            lang = str("lang"),
            title = str("title"),
            thumbnailUrl = str("thumbnailUrl").takeIf { it.isNotBlank() },
            chapterCount = runCatching { obj["chapterCount"]?.jsonPrimitive?.content?.toDouble()?.toInt() }
                .getOrNull() ?: 0,
            maxChapter = numbers.maxOrNull(),
            decimalChapters = numbers.count { it != kotlin.math.floor(it) },
            author = str("author"),
            artist = str("artist"),
            genres = runCatching {
                obj["genre"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }
            }.getOrNull().orEmpty(),
            description = str("description"),
            suggestedFilename = str("suggestedFilename"),
            type = str("type"),
            // At least one row must be selected — default to every returned
            // source, with the preferred one owning storage/cover/title/status.
            isSelected = true,
            isStorage = index == preferredIndex,
            useCover = index == preferredIndex,
            useTitle = index == preferredIndex,
            useStatus = index == preferredIndex,
        )
    }
}

/**
 * The on-screen failure text, made specific enough to diagnose from a photo of
 * the screen. Status code first, then the server's own words, then a snippet of
 * whatever it actually sent — a proxy error page and an application rejection
 * look identical without it.
 */
private fun Throwable.addFailureDetail(): String {
    val http = this as? retrofit2.HttpException
    if (http != null) {
        val body = runCatching { http.response()?.errorBody()?.string() }.getOrNull().orEmpty()
        val friendly = serverErrorMessage("")
        return buildString {
            append("Add failed — HTTP ${http.code()}")
            if (friendly.isNotBlank()) append(": ").append(friendly)
            else if (body.isNotBlank()) append(": ").append(body.take(200))
        }
    }
    if (this is java.io.IOException) {
        return "Add failed — couldn't reach the server (${this::class.simpleName}: ${message.orEmpty().take(120)})"
    }
    return "Add failed — ${this::class.simpleName}: ${message.orEmpty().take(160)}"
}

/** The backend tags each dropped source with a reason; explain it like the web. */
private fun droppedMessage(response: JsonObject): String {
    val dropped = response["droppedSeries"]?.let { runCatching { it.jsonArray }.getOrNull() }.orEmpty()
    val providers = dropped.mapNotNull {
        runCatching { it.jsonObject["provider"]?.jsonPrimitive?.content }.getOrNull()
    }.filter { it.isNotBlank() }.distinct()
    val providerList = if (providers.isEmpty()) "the selected source" else providers.joinToString(", ")
    val langs = response["preferredLanguages"]?.let { runCatching { it.jsonArray }.getOrNull() }
        ?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }
        ?.joinToString(", ")?.uppercase().orEmpty()
    val reasons = dropped.mapNotNull { runCatching { it.jsonObject["reason"]?.jsonPrimitive?.content }.getOrNull() }
    val hasNoChapters = reasons.contains("no-chapters")
    val hasUnreachable = reasons.contains("unreachable")
    return when {
        hasNoChapters && !hasUnreachable ->
            "No chapters available from $providerList" +
                (if (langs.isNotEmpty()) " in your enabled languages ($langs)" else "") +
                ". This title likely isn't translated in those languages — pick a different source, " +
                "or add the language in the source's settings."
        hasUnreachable && !hasNoChapters ->
            "Couldn't reach $providerList — it may be down or rate-limited. " +
                "Try again in a moment, or pick a different source."
        else ->
            "Couldn't load chapters for $providerList — either no chapters in your enabled languages" +
                (if (langs.isNotEmpty()) " ($langs)" else "") +
                ", or the source is down/rate-limited. Try again, or pick a different source."
    }
}

/**
 * Rebuilds the augmented response with only the selected sources and the
 * user's switch choices — every other field is carried over untouched, which
 * is why the payload stays raw JSON all the way through.
 */
private fun buildSubmitPayload(
    original: JsonObject,
    rows: List<ConfirmRow>,
    existingSeriesId: String? = null,
    storagePath: String? = null,
): JsonObject {
    val series = original["series"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: JsonArray(emptyList())
    val byIndex = rows.associateBy { it.index }
    val updated = series.mapIndexedNotNull { index, element ->
        val row = byIndex[index] ?: return@mapIndexedNotNull null
        if (!row.isSelected) return@mapIndexedNotNull null
        val obj = element.jsonObject
        JsonObject(
            obj.toMutableMap().apply {
                put("isSelected", JsonPrimitive(true))
                put("isStorage", JsonPrimitive(row.isStorage))
                put("useCover", JsonPrimitive(row.useCover))
                put("useTitle", JsonPrimitive(row.useTitle))
                put("useStatus", JsonPrimitive(row.useStatus))
            },
        )
    }
    return JsonObject(
        original.toMutableMap().apply {
            put("series", JsonArray(updated))
            // web handleSubmit: formState.storagePath || the server's own.
            if (!storagePath.isNullOrBlank()) put("storageFolderPath", JsonPrimitive(storagePath))
            // Name the target explicitly in add-sources mode; the server then
            // skips its fuzzy library match entirely.
            if (existingSeriesId != null) {
                put("existingSeries", JsonPrimitive(true))
                put("existingSeriesId", JsonPrimitive(existingSeriesId))
            }
        },
    )
}

/**
 * The source selection for Add Series, remembered between visits — the native
 * twin of the web step's localStorage entry. Persisting it is what keeps a
 * search scoped to a handful of sources instead of every installed extension.
 */
private const val SEARCH_SOURCES_PREFS = "renzo_prefs"
private const val SEARCH_SOURCES_KEY = "renzo_add_series_sources"

// Stored joined by newline: KeyValuePrefs is a plain string store, and source
// ids cannot contain newlines. The Android pref FILE stays the same
// ("renzo_prefs") so existing installs keep their selection.
private fun loadSearchSources(): List<String> =
    top.levitatemedia.renzo.hub.core.keyValuePrefs(SEARCH_SOURCES_PREFS)
        .getString(SEARCH_SOURCES_KEY + "_v2", null)
        ?.split('\n')?.filter { it.isNotBlank() }
        .orEmpty()

/** Every source id seen when the choice was last loaded; null before the first time. */
private fun loadKnownSources(): Set<String>? =
    top.levitatemedia.renzo.hub.core.keyValuePrefs(SEARCH_SOURCES_PREFS)
        .getString(SEARCH_SOURCES_KEY + "_known", null)
        ?.split('\n')?.filter { it.isNotBlank() }?.toSet()

private fun saveKnownSources(ids: Set<String>) {
    top.levitatemedia.renzo.hub.core.keyValuePrefs(SEARCH_SOURCES_PREFS)
        .putString(SEARCH_SOURCES_KEY + "_known", ids.joinToString("\n"))
}

private fun saveSearchSources(ids: List<String>) {
    top.levitatemedia.renzo.hub.core.keyValuePrefs(SEARCH_SOURCES_PREFS)
        .putString(SEARCH_SOURCES_KEY + "_v2", ids.joinToString("\n"))
}
