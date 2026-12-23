package app.renzoshiori.client.ui.settings

import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.renzoshiori.client.ShioriRuntime
import app.renzoshiori.client.data.model.NsfwVisibility
import app.renzoshiori.client.data.model.ContentPreferencesDto
import app.renzoshiori.client.data.model.ServerSettingsDto
import app.renzoshiori.client.data.model.TestEmailRequestDto
import app.renzoshiori.client.data.network.ServerSettingsApi
import app.renzoshiori.client.ui.components.DragHandle
import app.renzoshiori.client.ui.components.dragReorderHandle
import app.renzoshiori.client.ui.components.dragReorderItem
import app.renzoshiori.client.ui.components.rememberDragReorderState
import app.renzoshiori.client.ui.series.flagForLanguage
import app.renzoshiori.client.ui.theme.RenzoColors
import app.renzoshiori.client.ui.tv.LocalIsTv
import app.renzoshiori.client.ui.util.screenWidthDp
import kotlinx.coroutines.launch

/**
 * The server-wide Settings page — transliteration of
 * RenzoFrontend/src/components/comp/settings-manager.tsx (all eight sections)
 * with settings-section-nav.tsx's narrow-screen drawer as the section picker.
 *
 * The whole DTO is round-tripped on save: PUT /api/settings binds onto a fresh
 * object server-side, so anything not sent reverts to a C# default. GET is open
 * to any signed-in user; PUT is Owner-only and the server's own 403 message is
 * surfaced verbatim if a non-owner ever reaches it.
 *
 * One deliberate departure from the web: the preferred-language list reorders
 * with arrow buttons instead of drag-and-drop.
 */
@Composable
fun ServerSettingsScreen(onBack: () -> Unit) {
    val app = ShioriRuntime.app
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var settings by remember { mutableStateOf<ServerSettingsDto?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var activeSection by remember { mutableStateOf("security") }

    LaunchedEffect(Unit) {
        val api = app.network.currentServiceOf<ServerSettingsApi>()
        runCatching { api?.settings() }
            .onSuccess { settings = it }
            .onFailure { loadError = it.apiMessage("Failed to load settings") }
    }

    val sections = listOf(
        SettingsNavSection("security", "Security", Icons.Filled.Security),
        SettingsNavSection("mihon-repositories", "Mihon Repositories", Icons.Filled.Power),
        SettingsNavSection("download-settings", "Download Settings", Icons.Filled.CloudDownload),
        SettingsNavSection("schedule-tasks", "Schedule Tasks", Icons.Filled.Schedule),
        SettingsNavSection("storage", "Storage", Icons.Filled.FolderOpen),
        SettingsNavSection("flaresolverr", "FlareSolverr Settings", Icons.Filled.Shield),
        SettingsNavSection("socks-settings", "Socks Settings", Icons.Filled.Hub),
    )
    val descriptions = mapOf(
        "security" to "Configure authentication and security settings.",
        "mihon-repositories" to "Configure external repositories for additional sources.",
        "download-settings" to "Configure download behavior and limits.",
        "schedule-tasks" to "Configure automatic update schedules and timings.",
        "storage" to "Configure how archives are stored and organized.",
        "flaresolverr" to "Configure FlareSolverr for bypassing Cloudflare protection.",
        "socks-settings" to "Configure SOCKS proxy settings for sources requests.",
    )

    SettingsScaffold(title = "Settings", onBack = onBack, snackbar = snackbar) { padding ->
        // settings-manager.tsx: `mx-auto max-w-4xl` page column; at lg the nav
        // sits beside the section card (`lg:grid-cols-[220px_1fr] lg:items-start`)
        // and Save joins the description on the header row
        // (`flex items-center justify-between`); below lg the same stack, full
        // width, with the drawer-trigger nav.
        val wide = !LocalIsTv.current && screenWidthDp() >= 1024.dp
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // mx-auto max-w-4xl
            Column(modifier = Modifier.widthIn(max = 896.dp).fillMaxWidth()) {
            val descriptionText: @Composable () -> Unit = {
                Text(
                    "Configure your Renzo Shiori application settings",
                    style = MaterialTheme.typography.bodyMedium,
                    color = RenzoColors.MutedForeground,
                )
            }

            val current = settings
            when {
                loadError != null -> {
                    descriptionText()
                    Spacer(Modifier.height(12.dp))
                    ErrorBox(loadError!!)
                }
                current == null -> {
                    descriptionText()
                    Spacer(Modifier.height(12.dp))
                    LoadingBlock("Loading settings...")
                }
                else -> {
                    val saveButton: @Composable (Modifier) -> Unit = { buttonModifier ->
                    RenzoButton(
                        text = if (saving) "Saving..." else "Save Settings",
                        icon = Icons.Filled.Save,
                        busy = saving,
                        modifier = buttonModifier,
                        onClick = {
                            val domain = current.externalDomain.orEmpty()
                            if (domain.isNotEmpty() && !Regex("^https?://").containsMatchIn(domain)) {
                                scope.launch {
                                    snackbar.showSnackbar(
                                        "External Domain is missing the URL schema (e.g. https://)",
                                    )
                                }
                            } else {
                                saving = true
                                scope.launch {
                                    runCatching {
                                        val api = app.network.currentServiceOf<ServerSettingsApi>()
                                        api?.updateSettings(current)
                                    }
                                        .onSuccess { response ->
                                            // Turning authentication on for an
                                            // account with no password hands
                                            // back a set-password URL — follow
                                            // it or the owner locks themselves
                                            // out on the next request.
                                            val setPasswordUrl = response?.setPasswordUrl
                                            if (!setPasswordUrl.isNullOrBlank()) {
                                                top.levitatemedia.renzo.hub.core.HubPlatform.openExternal(setPasswordUrl)
                                            }
                                            snackbar.showSnackbar(
                                                response?.message ?: "Settings saved successfully",
                                            )
                                        }
                                        .onFailure {
                                            snackbar.showSnackbar(it.apiMessage("Failed to save settings"))
                                        }
                                    saving = false
                                }
                            }
                        },
                    )
                    }

                    if (wide) {
                        // Header row: description left, Save right.
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.weight(1f)) { descriptionText() }
                            saveButton(Modifier)
                        }
                    } else {
                        descriptionText()
                        Spacer(Modifier.height(12.dp))
                        saveButton(Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(14.dp))

                    val sectionNav: @Composable () -> Unit = {
                        SettingsSectionNav(
                            sections = sections,
                            activeId = activeSection,
                            onChange = { activeSection = it },
                            drawerTitle = "Settings",
                        )
                    }
                    val sectionCard: @Composable () -> Unit = {
                        val title = sections.firstOrNull { it.id == activeSection }?.title ?: ""
                        SettingsCard(title = title, description = descriptions[activeSection]) {
                            val update: (ServerSettingsDto) -> Unit = { settings = it }
                            when (activeSection) {
                                "security" -> SecuritySection(current, update, snackbar)
                                "mihon-repositories" -> MihonRepositoriesSection(current, update)
                                "download-settings" -> DownloadSettingsSection(current, update)
                                "schedule-tasks" -> ScheduleTasksSection(current, update)
                                "storage" -> StorageSection(current, update)
                                "flaresolverr" -> FlareSolverrSection(current, update)
                                "socks-settings" -> SocksSettingsSection(current, update)
                            }
                        }
                    }
                    if (wide) {
                        // lg:grid-cols-[220px_1fr] lg:items-start, gap-6
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.width(220.dp)) { sectionNav() }
                            Spacer(Modifier.width(24.dp))
                            Column(modifier = Modifier.weight(1f)) { sectionCard() }
                        }
                    } else {
                        sectionNav()
                        Spacer(Modifier.height(14.dp))
                        sectionCard()
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
            }
        }
    }
}

// ── Security ─────────────────────────────────────────────────────────────

@Composable
private fun ColumnScope.SecuritySection(
    s: ServerSettingsDto,
    update: (ServerSettingsDto) -> Unit,
    snackbar: SnackbarHostState,
) {
    val app = ShioriRuntime.app
    val scope = rememberCoroutineScope()

    SwitchRow(
        checked = s.authenticationEnabled ?: false,
        onCheckedChange = { update(s.copy(authenticationEnabled = it)) },
        label = "Enable Authentication",
    )

    val domain = s.externalDomain.orEmpty()
    LabelledField(
        label = "External Domain",
        value = domain,
        onValueChange = { update(s.copy(externalDomain = it)) },
        placeholder = "https://renzo.example.com",
        hint = "Used for invite links and OPDS URLs when accessed from outside your local network.",
    )
    if (domain.isNotEmpty() && !Regex("^https?://").containsMatchIn(domain)) {
        WarningLine("URL is missing the schema (e.g. https://)")
    }

    val originsText = s.allowedOrigins.orEmpty().joinToString("\n")
    FieldLabel("Allowed Origins (CORS)")
    RenzoTextField(
        value = originsText,
        onValueChange = { raw ->
            update(
                s.copy(
                    allowedOrigins = raw.split("\n")
                        .map { it.trim().trimEnd('/') }
                        .filter { it.isNotEmpty() },
                ),
            )
        },
        // settings-manager.tsx:1356 — a two-line example showing the one-per-line format.
        placeholder = "https://renzo.example.com\nhttp://192.168.1.10:9833",
        singleLine = false,
        minLines = 3,
    )
    val badOrigin = s.allowedOrigins.orEmpty().firstOrNull { !Regex("^https?://.").containsMatchIn(it) }
    if (badOrigin != null) {
        WarningLine("\"$badOrigin\" is not a valid origin (e.g. https://renzo.example.com)")
    }
    Hint(
        "One origin per line. Browsers may only call the API from these origins. Leave empty to " +
            "allow any origin (without credentials). Changes apply immediately, no restart needed.",
    )
    Spacer(Modifier.height(12.dp))

    // Web: `grid grid-cols-1 sm:grid-cols-2 gap-4`.
    FieldPair(
        breakpoint = 640.dp,
        left = {
            NumberField(
                label = "Session Expiration (hours)",
                value = s.sessionExpirationHours ?: 24,
                min = 1, max = 8760,
                onValueChange = { update(s.copy(sessionExpirationHours = it)) },
                hint = "How long a login token stays valid.",
            )
        },
        right = {
            NumberField(
                label = "Remember Me Expiration (days)",
                value = s.rememberMeExpirationDays ?: 90,
                min = 1, max = 3650,
                onValueChange = { update(s.copy(rememberMeExpirationDays = it)) },
                hint = "How long \"Remember Me\" sessions stay signed in. The timer resets each time the " +
                    "session refreshes.",
            )
        },
    )

    CardDivider()
    Text("Email (SMTP)", style = MaterialTheme.typography.titleSmall, color = RenzoColors.Foreground)
    Hint(
        "Outbound relay for password-reset emails (e.g. Gmail with an app password, Brevo, " +
            "SendGrid). Renzo Shiori only submits mail to the relay — it never hosts an email " +
            "server, so ISP hosting blocks don't apply. Leave the host empty to disable email " +
            "features.",
    )
    Spacer(Modifier.height(12.dp))

    // Web: the SMTP block is one `grid grid-cols-1 sm:grid-cols-2 gap-4`.
    FieldPair(
        breakpoint = 640.dp,
        left = {
            LabelledField(
                label = "SMTP Host",
                value = s.smtpHost.orEmpty(),
                onValueChange = { update(s.copy(smtpHost = it.trim())) },
                placeholder = "smtp.gmail.com",
            )
        },
        right = {
            NumberField(
                label = "Port",
                value = s.smtpPort ?: 587,
                min = 1, max = 65535,
                onValueChange = { update(s.copy(smtpPort = it)) },
            )
        },
    )
    FieldPair(
        breakpoint = 640.dp,
        left = {
            LabelledField(
                label = "Username",
                value = s.smtpUsername.orEmpty(),
                onValueChange = { update(s.copy(smtpUsername = it)) },
                placeholder = "you@gmail.com",
            )
        },
        right = {
            Column {
                LabelledField(
                    label = "Password",
                    value = s.smtpPassword.orEmpty(),
                    onValueChange = { update(s.copy(smtpPassword = it)) },
                    placeholder = if (s.smtpPasswordSet == true) "Saved — leave blank to keep" else "App password / API key",
                    password = true,
                )
                if (s.smtpPasswordSet == true) SavedPasswordNote()
            }
        },
    )
    FieldPair(
        breakpoint = 640.dp,
        left = {
            LabelledField(
                label = "From Address",
                value = s.smtpFromAddress.orEmpty(),
                onValueChange = { update(s.copy(smtpFromAddress = it.trim())) },
                placeholder = "renzo@yourdomain.com",
                keyboardType = KeyboardType.Email,
            )
        },
        right = {
            SwitchRow(
                checked = s.smtpUseSsl ?: true,
                onCheckedChange = { update(s.copy(smtpUseSsl = it)) },
                label = "Use TLS (STARTTLS, port 587)",
            )
        },
    )

    // Standalone test row — it uses the SAVED settings on the server.
    var testAddress by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    FieldLabel("Send Test Email")
    val testField: @Composable () -> Unit = {
        RenzoTextField(
            value = testAddress,
            onValueChange = { testAddress = it },
            placeholder = "you@example.com",
            keyboardType = KeyboardType.Email,
        )
    }
    // Web `disabled={sending || !testAddress.trim()}`: always visible, inert
    // until an address is typed.
    val testButton: @Composable () -> Unit = {
        RenzoButton(
            text = if (sending) "Sending…" else "Send Test",
            variant = "secondary",
            small = true,
            busy = sending,
            enabled = testAddress.isNotBlank(),
            onClick = {
                sending = true
                scope.launch {
                    runCatching {
                        app.network.currentServiceOf<ServerSettingsApi>()
                            ?.testEmail(TestEmailRequestDto(testAddress.trim()))
                    }
                        .onSuccess { snackbar.showSnackbar(it?.message ?: "Test email sent") }
                        .onFailure { snackbar.showSnackbar(it.apiMessage("Test email failed")) }
                    sending = false
                }
            },
        )
    }
    // Web `flex gap-2`: field and button share one row at sm (>=640dp).
    if (!LocalIsTv.current && screenWidthDp() >= 640.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.weight(1f)) { testField() }
            Spacer(Modifier.width(8.dp))
            testButton()
        }
    } else {
        testField()
        Spacer(Modifier.height(8.dp))
        testButton()
    }
    // Web italicizes "saved" — the test uses the server's saved settings.
    Text(
        buildAnnotatedString {
            append("Uses the last ")
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("saved") }
            append(" SMTP settings — save your changes first.")
        },
        style = MaterialTheme.typography.bodySmall,
        color = RenzoColors.MutedForeground,
        modifier = Modifier.padding(top = 4.dp),
    )
}

// ── Content preferences ──────────────────────────────────────────────────

/**
 * These three are PER USER, unlike every other section on this screen — one
 * person's language order or 18+ choice must not change what anyone else sees.
 * So this section edits [ContentPreferencesDto] and saves through its own
 * endpoint; the server-wide blob keeps only the defaults new accounts inherit.
 * Shown on the Account screen (AccountContentPreferences), like the web.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.ContentPreferencesSection(
    s: ContentPreferencesDto,
    update: (ContentPreferencesDto) -> Unit,
    availableLanguages: List<String>,
) {
    val preferred = s.preferredLanguages

    Text("Language", style = MaterialTheme.typography.titleSmall, color = RenzoColors.Foreground)
    Spacer(Modifier.height(8.dp))

    preferred.forEachIndexed { index, language ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, RenzoColors.Border, RoundedCornerShape(8.dp))
                .background(RenzoColors.Secondary.copy(alpha = 0.4f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                "${index + 1}.",
                style = MaterialTheme.typography.labelSmall,
                color = RenzoColors.MutedForeground,
                modifier = Modifier.width(22.dp),
            )
            // settings-manager.tsx:168-176 — ReactCountryFlag on the selected badge.
            Text(
                flagForLanguage(language),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(end = 6.dp),
            )
            Text(
                language,
                style = MaterialTheme.typography.bodyMedium,
                color = RenzoColors.Foreground,
                modifier = Modifier.weight(1f),
            )
            if (index > 0) {
                IconGhostButton(Icons.Filled.ArrowUpward, "Move up", RenzoColors.MutedForeground) {
                    val next = preferred.toMutableList()
                    next.add(index - 1, next.removeAt(index))
                    update(s.copy(preferredLanguages = next))
                }
            }
            if (index < preferred.size - 1) {
                IconGhostButton(Icons.Filled.ArrowDownward, "Move down", RenzoColors.MutedForeground) {
                    val next = preferred.toMutableList()
                    next.add(index + 1, next.removeAt(index))
                    update(s.copy(preferredLanguages = next))
                }
            }
            IconGhostButton(Icons.Filled.Close, "Remove $language", RenzoColors.Red) {
                update(s.copy(preferredLanguages = preferred.filter { it != language }))
            }
        }
    }

    val addable = availableLanguages.filter { it !in preferred }
    if (addable.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        FieldLabel("Available languages (Derived from your sources):")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            addable.forEach { language ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, RenzoColors.Border, RoundedCornerShape(50))
                        .clickable { update(s.copy(preferredLanguages = preferred + language)) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Icon(
                        Icons.Filled.Add, contentDescription = null,
                        tint = RenzoColors.MutedForeground, modifier = Modifier.size(12.dp),
                    )
                    // settings-manager.tsx:332-340 — ReactCountryFlag on the add-chip.
                    Text(
                        flagForLanguage(language),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    Text(
                        language,
                        style = MaterialTheme.typography.labelSmall,
                        color = RenzoColors.Foreground,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }

    CardDivider()
    Text("NSFW", style = MaterialTheme.typography.titleSmall, color = RenzoColors.Foreground)
    Spacer(Modifier.height(6.dp))
    val nsfw = s.nsfwVisibility
    RadioRow(nsfw == NsfwVisibility.ALWAYS_HIDE, "Always hide", "NSFW sources are never shown") {
        update(s.copy(nsfwVisibility = NsfwVisibility.ALWAYS_HIDE))
    }
    RadioRow(
        nsfw == NsfwVisibility.HIDE_BY_DEFAULT,
        "Hide by default",
        "Hidden by default, but can be toggled in source lists",
    ) {
        update(s.copy(nsfwVisibility = NsfwVisibility.HIDE_BY_DEFAULT))
    }
    RadioRow(nsfw == NsfwVisibility.SHOW, "Show", "NSFW sources are always visible") {
        update(s.copy(nsfwVisibility = NsfwVisibility.SHOW))
    }


    CardDivider()
    SwitchRow(
        checked = s.downloadAllChapters,
        onCheckedChange = { update(s.copy(downloadAllChapters = it)) },
        label = "Download all chapters",
        hint = "Pull every chapter of every series, ignoring each series' start-point cutoff — " +
            "including gaps below the newest downloaded. The update scan then fills the whole " +
            "library instead of only new chapters. This can queue a very large number of downloads.",
    )
}

// ── Mihon repositories ───────────────────────────────────────────────────

@Composable
private fun ColumnScope.MihonRepositoriesSection(
    s: ServerSettingsDto,
    update: (ServerSettingsDto) -> Unit,
) {
    var newRepository by remember { mutableStateOf("") }
    val repositories = s.mihonRepositories.orEmpty()

    repositories.forEach { repository ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                RenzoTextField(value = repository, onValueChange = {}, readOnly = true)
            }
            Spacer(Modifier.width(8.dp))
            RenzoButton(
                text = "",
                icon = Icons.Filled.Close,
                variant = "outline",
                small = true,
                onClick = { update(s.copy(mihonRepositories = repositories.filter { it != repository })) },
            )
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.weight(1f)) {
            RenzoTextField(
                value = newRepository,
                onValueChange = { newRepository = it },
                placeholder = "Enter repository URL",
                keyboardType = KeyboardType.Uri,
            )
        }
        Spacer(Modifier.width(8.dp))
        // Web: always visible, disabled until the URL is valid.
        RenzoButton(
            text = "",
            icon = Icons.Filled.Add,
            small = true,
            enabled = isValidUrl(newRepository),
            onClick = {
                if (newRepository !in repositories) {
                    update(s.copy(mihonRepositories = repositories + newRepository))
                }
                newRepository = ""
            },
        )
    }
}

// ── Downloads ────────────────────────────────────────────────────────────

@Composable
private fun ColumnScope.DownloadSettingsSection(
    s: ServerSettingsDto,
    update: (ServerSettingsDto) -> Unit,
) {
    // Web: the section's master switch, above the grid (settings-manager.tsx).
    // Null means an older server that predates the setting — treated as on.
    SwitchRow(
        checked = s.autoDownloadNewChapters != false,
        onCheckedChange = { update(s.copy(autoDownloadNewChapters = it)) },
        label = "Auto-download new chapters",
        hint = "Download new chapters as soon as a source reports them. Turn this off on a " +
            "capped or metered connection: chapter lists still update and new chapters can be " +
            "read by streaming, but nothing is saved to disk until you ask for it (Download all, " +
            "re-download, or re-applying source priority). Automatic re-downloads from a " +
            "higher-priority source stop too.",
    )
    CardDivider()
    SwitchRow(
        checked = s.redownloadFromTopSource != false,
        onCheckedChange = { update(s.copy(redownloadFromTopSource = it)) },
        label = "Re-download from the top source",
        hint = "When a chapter on disk came from a lower-priority source and a higher one has it " +
            "free, download it again from the higher one and remove the old copy. This uses " +
            "extra bandwidth and briefly extra storage. While it is on, each user can still turn " +
            "it off for their own series under Sources › Default Priority Order.",
    )
    CardDivider()
    // Web: disabled while re-downloading from the top source is off.
    val upgradesOn = s.redownloadFromTopSource != false
    SwitchRow(
        checked = s.replacePermanentCopies == true,
        onCheckedChange = { if (upgradesOn) update(s.copy(replacePermanentCopies = it)) },
        label = "Let the top source replace permanent copies",
        hint = "Off: a chapter from a permanent source is kept even when a higher temporary " +
            "source has it. On: users get a “Replace permanent copies” switch (on by default) " +
            "under Sources › Default Priority Order, so the top source's copy replaces the " +
            "permanent file for their series. Your own account has the same switch, so you can " +
            "offer this to others and keep it off for yourself.",
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).alpha(if (upgradesOn) 1f else 0.5f),
    )
    CardDivider()
    // Web: one `grid gap-4 md:grid-cols-2`, paired in source order.
    FieldPair(
        left = {
            NumberField(
                label = "Number of Simultaneous Downloads",
                value = s.numberOfSimultaneousDownloads ?: 10,
                min = 1, max = 20,
                onValueChange = { update(s.copy(numberOfSimultaneousDownloads = it)) },
                hint = "Maximum number of downloads that can run simultaneously",
            )
        },
        right = {
            NumberField(
                label = "Downloads Per Source",
                value = s.numberOfSimultaneousDownloadsPerProvider ?: 3,
                min = 1, max = 10,
                onValueChange = { update(s.copy(numberOfSimultaneousDownloadsPerProvider = it)) },
                hint = "Maximum number of simultaneous downloads per source",
            )
        },
    )
    FieldPair(
        left = {
            NumberField(
                label = "Pages In Parallel (per chapter)",
                value = s.pagesInParallelPerChapter ?: 5,
                min = 1, max = 16,
                onValueChange = { update(s.copy(pagesInParallelPerChapter = it)) },
                hint = "How many page images are fetched at once within a single chapter. Pages are still " +
                    "saved in order. This is the biggest lever on download speed — 1 is the old " +
                    "one-page-at-a-time behaviour. Lower it for sources that rate-limit or return errors " +
                    "under load.",
            )
        },
        right = {
            NumberField(
                label = "Download Memory Budget (MB)",
                value = s.downloadMemoryBudgetMB ?: 2048,
                min = 128, max = 32768,
                onValueChange = { update(s.copy(downloadMemoryBudgetMB = it)) },
                hint = "Hard ceiling on page images held in memory across all downloads at once. Fetches " +
                    "wait for room instead of piling up, so high concurrency throttles itself rather than " +
                    "exhausting RAM. Keep it comfortably below the container's memory limit.",
            )
        },
    )
    FieldPair(
        left = {
            NumberField(
                label = "Max Requests Per Host (5–12)",
                value = s.maxRequestsPerHost ?: 5,
                min = 5, max = 12,
                onValueChange = { update(s.copy(maxRequestsPerHost = it)) },
                hint = "The real ceiling on per-source download speed: every request to one site shares " +
                    "this budget, no matter how many chapters run at once. 5 is the default. Raise it to " +
                    "drain a large backlog on a single source faster.",
                warning = "⚠ Ban risk: higher values hammer a single host harder. Values near 12 make " +
                    "rate-limiting or an IP ban materially more likely on strict sources — raise this " +
                    "gradually and back off if a source starts failing.",
            )
        },
        right = {
            NumberField(
                label = "Number of Simultaneous Searches",
                value = s.numberOfSimultaneousSearches ?: 10,
                min = 1, max = 20,
                onValueChange = { update(s.copy(numberOfSimultaneousSearches = it)) },
                hint = "Maximum number of searches that can run simultaneously",
            )
        },
    )
    FieldPair(
        left = {
            TimeSpanField(
                label = "Chapter Download Retry Time",
                timeSpan = s.chapterDownloadFailRetryTime,
                hint = "How long to wait before retrying a failed chapter download",
                onChange = { update(s.copy(chapterDownloadFailRetryTime = it)) },
            )
        },
        right = {
            NumberField(
                label = "Chapter Download Max Retries",
                value = s.chapterDownloadFailRetries ?: 144,
                min = 0, max = 1000,
                onValueChange = { update(s.copy(chapterDownloadFailRetries = it)) },
                hint = "Maximum number of retry attempts for failed chapter downloads",
            )
        },
    )
}

// ── Schedules ────────────────────────────────────────────────────────────

@Composable
private fun ColumnScope.ScheduleTasksSection(
    s: ServerSettingsDto,
    update: (ServerSettingsDto) -> Unit,
) {
    // Web: one `grid gap-4 md:grid-cols-2`, paired in source order.
    FieldPair(
        left = {
            TimeSpanField(
                label = "Per Title Update Schedule",
                timeSpan = s.perTitleUpdateSchedule,
                hint = "How often to check for updates per title",
                onChange = { update(s.copy(perTitleUpdateSchedule = it)) },
            )
        },
        right = {
            NumberField(
                label = "Library Rolling Scan (3–12 h)",
                value = s.libraryScanIntervalHours ?: 6,
                min = 3, max = 12,
                onValueChange = { update(s.copy(libraryScanIntervalHours = it)) },
                hint = "Full library check for new chapters on every source, every N hours. \"Update now\" " +
                    "on the Updates page runs the same scan immediately.",
            )
        },
    )
    FieldPair(
        left = {
            TimeSpanField(
                label = "Per Source Update Schedule",
                timeSpan = s.perSourceUpdateSchedule,
                hint = "How often to check for updates per source",
                onChange = { update(s.copy(perSourceUpdateSchedule = it)) },
            )
        },
        right = {
            TimeSpanField(
                label = "Extensions Update Check Schedule",
                timeSpan = s.extensionsCheckForUpdateSchedule,
                hint = "How often to check for extension updates",
                onChange = { update(s.copy(extensionsCheckForUpdateSchedule = it)) },
            )
        },
    )
}

// ── Storage ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.StorageSection(
    s: ServerSettingsDto,
    update: (ServerSettingsDto) -> Unit,
) {
    var newCategory by remember { mutableStateOf("") }
    val categories = s.categories.orEmpty()

    LabelledField(
        label = "Storage Folder",
        value = s.storageFolder.orEmpty(),
        onValueChange = {},
        readOnly = true,
        hint = "Current folder where series archives are stored",
    )
    SwitchRow(
        checked = s.categorizedFolders ?: true,
        onCheckedChange = { update(s.copy(categorizedFolders = it)) },
        label = "Enable Categorized Folders",
    )

    if (s.categorizedFolders != false) {
        FieldLabel("Categories")
        Hint(
            "Define categories for organizing series. Category will be selectable when adding series. " +
                "Drag to reorder them; the library and the series page list them in this order.",
        )
        Spacer(Modifier.height(8.dp))
        // settings-manager.tsx StorageSection: a SortableRows list. The arrows
        // are the Hub's own, for a TV remote, which can't drag (the language
        // rows above have them for the same reason).
        val drag = rememberDragReorderState<String>()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            categories.forEachIndexed { index, category ->
                key(category) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .dragReorderItem(drag, category)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, RenzoColors.Border, RoundedCornerShape(8.dp))
                            .background(RenzoColors.Card)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        DragHandle(
                            "Drag to reorder $category",
                            Modifier.dragReorderHandle(drag, category, categories, 6.dp, onReorder = {
                                update(s.copy(categories = it))
                            }),
                        )
                        Text(
                            category,
                            style = MaterialTheme.typography.bodyMedium,
                            color = RenzoColors.Foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 4.dp),
                        )
                        if (index > 0) {
                            IconGhostButton(Icons.Filled.ArrowUpward, "Move up", RenzoColors.MutedForeground) {
                                val next = categories.toMutableList()
                                next.add(index - 1, next.removeAt(index))
                                update(s.copy(categories = next))
                            }
                        }
                        if (index < categories.size - 1) {
                            IconGhostButton(Icons.Filled.ArrowDownward, "Move down", RenzoColors.MutedForeground) {
                                val next = categories.toMutableList()
                                next.add(index + 1, next.removeAt(index))
                                update(s.copy(categories = next))
                            }
                        }
                        IconGhostButton(Icons.Filled.Close, "Remove $category", RenzoColors.MutedForeground) {
                            update(s.copy(categories = categories.filter { it != category }))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.weight(1f)) {
                RenzoTextField(
                    value = newCategory,
                    onValueChange = { newCategory = it },
                    placeholder = "Enter category name",
                )
            }
            Spacer(Modifier.width(8.dp))
            // Web: always visible, disabled until a name is typed.
            RenzoButton(
                text = "",
                icon = Icons.Filled.Add,
                small = true,
                enabled = newCategory.isNotBlank(),
                onClick = {
                    if (newCategory !in categories) {
                        update(s.copy(categories = categories + newCategory))
                    }
                    newCategory = ""
                },
            )
        }
    }
}

// ── FlareSolverr ─────────────────────────────────────────────────────────

@Composable
private fun ColumnScope.FlareSolverrSection(
    s: ServerSettingsDto,
    update: (ServerSettingsDto) -> Unit,
) {
    SwitchRow(
        checked = s.flareSolverrEnabled ?: false,
        onCheckedChange = { update(s.copy(flareSolverrEnabled = it)) },
        label = "Enable FlareSolverr",
    )
    if (s.flareSolverrEnabled == true) {
        LabelledField(
            label = "FlareSolverr URL",
            value = s.flareSolverrUrl.orEmpty(),
            onValueChange = { update(s.copy(flareSolverrUrl = it)) },
            placeholder = "http://localhost:8191",
            keyboardType = KeyboardType.Uri,
        )
        TimeSpanField(
            label = "FlareSolverr Timeout",
            timeSpan = s.flareSolverrTimeout,
            withSeconds = true,
            hint = "Request timeout for FlareSolverr operations",
            onChange = { update(s.copy(flareSolverrTimeout = it)) },
        )
        TimeSpanField(
            label = "Session TTL",
            timeSpan = s.flareSolverrSessionTtl,
            hint = "How long FlareSolverr sessions should remain active",
            onChange = { update(s.copy(flareSolverrSessionTtl = it)) },
        )
        SwitchRow(
            checked = s.flareSolverrAsResponseFallback ?: false,
            onCheckedChange = { update(s.copy(flareSolverrAsResponseFallback = it)) },
            label = "Use as Response Fallback",
        )
    }
}

// ── SOCKS proxy ──────────────────────────────────────────────────────────

@Composable
private fun ColumnScope.SocksSettingsSection(
    s: ServerSettingsDto,
    update: (ServerSettingsDto) -> Unit,
) {
    SwitchRow(
        checked = s.socksProxyEnabled ?: false,
        onCheckedChange = { update(s.copy(socksProxyEnabled = it)) },
        label = "Enable SOCKS Proxy",
    )
    // The web greys these out when the proxy is off; here they stay live so the
    // details can be filled in before flipping the switch.
    // Web: one `grid gap-4 md:grid-cols-2`; Password is the odd fifth cell.
    FieldPair(
        left = {
            NumberField(
                label = "SOCKS Version",
                value = s.socksProxyVersion ?: 5,
                min = 4, max = 5,
                onValueChange = { update(s.copy(socksProxyVersion = it)) },
            )
        },
        right = {
            LabelledField(
                label = "Host",
                value = s.socksProxyHost.orEmpty(),
                onValueChange = { update(s.copy(socksProxyHost = it)) },
                placeholder = "127.0.0.1",
            )
        },
    )
    FieldPair(
        left = {
            NumberField(
                label = "Port",
                value = s.socksProxyPort ?: 0,
                min = 0, max = 65535,
                onValueChange = { update(s.copy(socksProxyPort = it)) },
            )
        },
        right = {
            LabelledField(
                label = "Username",
                value = s.socksProxyUsername.orEmpty(),
                onValueChange = { update(s.copy(socksProxyUsername = it)) },
                placeholder = "Optional",
            )
        },
    )
    FieldPair(
        left = {
            Column {
                LabelledField(
                    label = "Password",
                    value = s.socksProxyPassword.orEmpty(),
                    onValueChange = { update(s.copy(socksProxyPassword = it)) },
                    placeholder = if (s.socksProxyPasswordSet == true) "Saved — leave blank to keep" else "Optional",
                    password = true,
                )
                if (s.socksProxyPasswordSet == true) SavedPasswordNote()
            }
        },
    )
    Hint("Configure a SOCKS4/5 proxy for provider requests.")
}

// ── Helpers ──────────────────────────────────────────────────────────────

/** settings-manager.tsx: the note under a password the server has stored. */
@Composable
private fun SavedPasswordNote() {
    Text(
        "A password is saved. Type a new one to replace it; clear the username to remove it.",
        style = MaterialTheme.typography.labelSmall,
        color = RenzoColors.MutedForeground,
        modifier = Modifier.padding(top = 4.dp),
    )
}

// FieldPair (the web's `sm:/md:grid-cols-2` pairing) lives in SettingsCommon.kt,
// shared with AccountScreen's password grid.

/**
 * A TimeSpan-backed field that keeps the raw keystrokes locally and only pushes
 * the normalised "hh:mm:ss" upward. Deriving the text straight from the DTO (as
 * the web does) makes the box fight the user: typing "1" reformats to "01:00"
 * before the second digit lands.
 */
@Composable
private fun TimeSpanField(
    label: String,
    timeSpan: String?,
    onChange: (String) -> Unit,
    withSeconds: Boolean = false,
    hint: String? = null,
) {
    var text by remember {
        mutableStateOf(if (withSeconds) timeSpanToTimeInputSeconds(timeSpan) else timeSpanToTimeInput(timeSpan))
    }
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        FieldLabel(label)
        RenzoTextField(
            value = text,
            onValueChange = { raw ->
                text = raw.filter { it.isDigit() || it == ':' }
                onChange(if (withSeconds) timeInputToTimeSpanSeconds(text) else timeInputToTimeSpan(text))
            },
            placeholder = if (withSeconds) "HH:MM:SS" else "HH:MM",
        )
        if (hint != null) Hint(hint)
    }
}

@Composable
private fun WarningLine(text: String) {
    Text(
        "⚠ $text",
        style = MaterialTheme.typography.bodySmall,
        color = RenzoColors.Amber,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

private fun isValidUrl(value: String): Boolean =
    Regex("^https?://[^\\s]+$").matches(value.trim())

/**
 * TimeSpan helpers — direct ports of settings-manager.tsx. The backend
 * serializes TimeSpans as "hh:mm:ss" (or "d.hh:mm:ss" once a day is involved),
 * which is why the day part is split off before parsing.
 */
internal fun timeSpanToTimeInput(timeSpan: String?): String {
    if (timeSpan.isNullOrEmpty()) return "00:00"
    val parts = timeSpan.split(".")
    val timePart = if (parts.size == 2 && parts[1].isNotEmpty()) parts[1] else timeSpan
    val pieces = timePart.split(":")
    val hours = pieces.getOrNull(0)?.toIntOrNull() ?: 0
    val minutes = pieces.getOrNull(1)?.toIntOrNull() ?: 0
    return "%02d:%02d".format(hours, minutes)
}

internal fun timeSpanToTimeInputSeconds(timeSpan: String?): String {
    if (timeSpan.isNullOrEmpty()) return "00:00:00"
    val parts = timeSpan.split(".")
    val timePart = if (parts.size == 2 && parts[1].isNotEmpty()) parts[1] else timeSpan
    val pieces = timePart.split(":")
    val hours = pieces.getOrNull(0)?.toIntOrNull() ?: 0
    val minutes = pieces.getOrNull(1)?.toIntOrNull() ?: 0
    val seconds = pieces.getOrNull(2)?.toIntOrNull() ?: 0
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}

internal fun timeInputToTimeSpan(timeInput: String): String {
    if (timeInput.isEmpty()) return "00:00:00"
    val pieces = timeInput.split(":")
    val hours = pieces.getOrNull(0)?.toIntOrNull() ?: 0
    val minutes = pieces.getOrNull(1)?.toIntOrNull() ?: 0
    return "%02d:%02d:00".format(hours, minutes)
}

internal fun timeInputToTimeSpanSeconds(timeInput: String): String {
    if (timeInput.isEmpty()) return "00:00:00"
    val pieces = timeInput.split(":")
    val hours = pieces.getOrNull(0)?.toIntOrNull() ?: 0
    val minutes = pieces.getOrNull(1)?.toIntOrNull() ?: 0
    val seconds = pieces.getOrNull(2)?.toIntOrNull() ?: 0
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}
