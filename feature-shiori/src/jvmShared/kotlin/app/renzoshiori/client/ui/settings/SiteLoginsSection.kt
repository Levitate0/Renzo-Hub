package app.renzoshiori.client.ui.settings

import app.renzoshiori.client.data.model.UpdatePreferencesRequestDto
import app.renzoshiori.client.data.network.SourcesApi
import app.renzoshiori.client.ui.util.AutoBuyPrefs
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.renzoshiori.client.ShioriRuntime
import app.renzoshiori.client.data.model.SaveSiteCookieDto
import app.renzoshiori.client.data.model.SaveSiteLoginDto
import app.renzoshiori.client.data.model.SiteCredentialDto
import app.renzoshiori.client.data.model.SiteInfoDto
import app.renzoshiori.client.data.model.SiteLoginResultDto
import app.renzoshiori.client.data.network.SiteAuthApi
import app.renzoshiori.client.ui.theme.RenzoColors
import app.renzoshiori.client.ui.tv.LocalIsTv
import app.renzoshiori.client.ui.util.screenWidthDp
import kotlinx.coroutines.launch

/**
 * Account → Site Logins, transliterated from
 * RenzoFrontend/src/components/comp/settings/site-logins-section.tsx.
 *
 * Logins for coin/paid scanlation sites: the password is stored encrypted
 * server-side, Renzo Shiori logs in for you and re-logs-in when the session
 * lapses; sites that can't be automated take a pasted session cookie. The
 * Site/Method and Username/Password pairs sit side by side at sm (>=640dp),
 * exactly like the web's `sm:grid-cols-2` grids, and stack below it.
 */
@Composable
fun SiteLoginsSection(snackbar: SnackbarHostState) {
    val app = ShioriRuntime.app
    val scope = rememberCoroutineScope()

    var sites by remember { mutableStateOf<List<SiteInfoDto>>(emptyList()) }
    var creds by remember { mutableStateOf<List<SiteCredentialDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    var provider by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var cookie by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("password") }
    var busy by remember { mutableStateOf(false) }
    var pendingId by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<SiteCredentialDto?>(null) }

    // Account-wide auto-buy (site-logins-section.tsx); a series can override it.
    var preferences by remember { mutableStateOf<String?>(null) }
    var savingAutoBuy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        preferences = runCatching {
            app.network.currentServiceOf<SourcesApi>()?.me()?.preferences
        }.getOrNull()
    }
    val autoBuy = AutoBuyPrefs.parse(preferences)

    // Spending limits (site-logins-section.tsx): saved a moment after typing stops.
    var maxCoins by remember { mutableStateOf("") }
    var maxPerDay by remember { mutableStateOf("") }
    LaunchedEffect(preferences) {
        if (preferences != null) {
            maxCoins = AutoBuyPrefs.limit(preferences, AutoBuyPrefs.MAX_COINS).toString()
            maxPerDay = AutoBuyPrefs.limit(preferences, AutoBuyPrefs.MAX_PER_DAY).toString()
        }
    }
    val limitJobs = remember { mutableMapOf<String, kotlinx.coroutines.Job>() }
    fun saveLimit(key: String, raw: String) {
        limitJobs[key]?.cancel()
        val n = raw.trim().toIntOrNull() ?: return
        if (n < 1 || n == AutoBuyPrefs.limit(preferences, key)) return
        limitJobs[key] = scope.launch {
            kotlinx.coroutines.delay(800)
            val api = app.network.currentServiceOf<SourcesApi>()
            runCatching {
                api?.updateMe(UpdatePreferencesRequestDto(
                    AutoBuyPrefs.mergeLimit(runCatching { api?.me()?.preferences }.getOrNull() ?: preferences, key, n)))
            }.onSuccess { user -> if (user != null) preferences = user.preferences }
                .onFailure { snackbar.showSnackbar("Couldn't save the auto-buy limit") }
        }
    }

    suspend fun refresh() {
        val api = app.network.currentServiceOf<SiteAuthApi>() ?: return
        runCatching {
            val s = api.sites()
            val c = api.credentials()
            sites = s
            creds = c
            if (provider.isEmpty() && s.isNotEmpty()) provider = s.first().provider
        }.onFailure { snackbar.showSnackbar(it.apiMessage("Failed to load site logins")) }
        loading = false
    }

    LaunchedEffect(Unit) { refresh() }

    suspend fun report(result: SiteLoginResultDto) {
        snackbar.showSnackbar(
            result.detail ?: if (result.success) "Logged in" else "Login failed",
        )
    }

    val configured = creds.map { it.provider }.toSet()
    val availableSites = sites.filter { it.provider !in configured }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            "Log in to coin/paid scanlation sites so Renzo Shiori can load the chapters you've " +
                "paid for. Your password is encrypted and never shown again; Renzo Shiori logs in " +
                "for you and re-logs-in automatically when the site's session expires. For sites " +
                "that can't be automated (CAPTCHA / Google sign-in), paste a session cookie instead.",
            style = MaterialTheme.typography.bodySmall,
            color = RenzoColors.MutedForeground,
        )
        Spacer(Modifier.height(16.dp))

        // ── Auto-buy, account-wide ──────────────────────────────────────
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, RenzoColors.Border.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                .background(RenzoColors.Muted.copy(alpha = 0.2f))
                .padding(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                Text("Auto-buy paid chapters", style = MaterialTheme.typography.titleSmall, color = RenzoColors.Foreground)
                Text(
                    "When you open, scroll or step into a paid chapter in the reader, buy it on the source " +
                        "with your coins there. Needs a working login for that site. If it can't (signed " +
                        "out, not enough coins, no buy button), the purchase screen says why. Each series " +
                        "can override this from its page.",
                    style = MaterialTheme.typography.labelSmall,
                    color = RenzoColors.MutedForeground,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            androidx.compose.material3.Switch(
                checked = autoBuy,
                enabled = !savingAutoBuy && preferences != null,
                onCheckedChange = { on ->
                    scope.launch {
                        savingAutoBuy = true
                        val api = app.network.currentServiceOf<SourcesApi>()
                        runCatching {
                            api?.updateMe(UpdatePreferencesRequestDto(
                                // Merged into the blob as it is now, not as this screen last saw it.
                                AutoBuyPrefs.merge(runCatching { api?.me()?.preferences }.getOrNull() ?: preferences, on)))
                        }.onSuccess { user -> if (user != null) preferences = user.preferences }
                            .onFailure { snackbar.showSnackbar("Couldn't save the auto-buy setting") }
                        savingAutoBuy = false
                    }
                },
            )
        }
        Spacer(Modifier.height(12.dp))
        // Web: `grid grid-cols-1 gap-3 sm:grid-cols-2` — the two limits.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, RenzoColors.Border.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                .background(RenzoColors.Muted.copy(alpha = 0.2f))
                .padding(12.dp),
        ) {
            PairRow(
                stackedGap = 12,
                left = {
                    LabelledField(
                        label = "Most coins per chapter",
                        value = maxCoins,
                        onValueChange = { maxCoins = it; saveLimit(AutoBuyPrefs.MAX_COINS, it) },
                        hint = "A chapter that costs more, or whose price can't be read, is left for you to buy.",
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                    )
                },
                right = {
                    LabelledField(
                        label = "Most chapters per day",
                        value = maxPerDay,
                        onValueChange = { maxPerDay = it; saveLimit(AutoBuyPrefs.MAX_PER_DAY, it) },
                        hint = "Counted over the last 24 hours, including buys the site didn't confirm.",
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                    )
                },
            )
        }
        Spacer(Modifier.height(16.dp))

        // ── Existing logins ─────────────────────────────────────────────
        when {
            loading -> LoadingBlock()
            creds.isEmpty() -> EmptyNote("No site logins yet.")
            else -> creds.forEach { credential ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, RenzoColors.Border.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .background(RenzoColors.Card.copy(alpha = 0.5f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    StatusIcon(credential.status)
                    Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                credential.provider,
                                style = MaterialTheme.typography.titleSmall,
                                color = RenzoColors.Foreground,
                            )
                            Text(
                                "· ${credential.username}",
                                style = MaterialTheme.typography.bodySmall,
                                color = RenzoColors.MutedForeground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                        if (!credential.statusDetail.isNullOrBlank()) {
                            Text(
                                credential.statusDetail!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = RenzoColors.MutedForeground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (credential.supportsAutoLogin) {
                        if (pendingId == credential.id) {
                            CircularProgressIndicator(
                                color = RenzoColors.MutedForeground, strokeWidth = 2.dp,
                                modifier = Modifier.padding(end = 8.dp).size(16.dp),
                            )
                        } else {
                            IconGhostButton(
                                Icons.Filled.Refresh, "Test / re-login now", RenzoColors.Foreground,
                            ) {
                                pendingId = credential.id
                                scope.launch {
                                    val api = app.network.currentServiceOf<SiteAuthApi>()
                                    runCatching { api?.relogin(credential.id) }
                                        .onSuccess { it?.let { r -> report(r.result) } }
                                        .onFailure { snackbar.showSnackbar(it.apiMessage("Re-login failed")) }
                                    pendingId = null
                                    refresh()
                                }
                            }
                        }
                    }
                    IconGhostButton(Icons.Filled.Delete, "Remove login", RenzoColors.Red) {
                        confirmDelete = credential
                    }
                }
            }
        }

        // ── Add a login ─────────────────────────────────────────────────
        if (availableSites.isNotEmpty()) {
            CardDivider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                Icon(
                    Icons.Filled.VpnKey, contentDescription = null,
                    tint = RenzoColors.MutedForeground, modifier = Modifier.size(16.dp),
                )
                Text(
                    "Add a site login",
                    style = MaterialTheme.typography.titleSmall,
                    color = RenzoColors.Foreground,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }

            // Web: `grid grid-cols-1 gap-3 sm:grid-cols-2` — Site | Method.
            PairRow(
                stackedGap = 12,
                left = {
                    FieldLabel("Site")
                    RenzoSelect(
                        options = availableSites.map { site ->
                            site.provider to buildString {
                                append(site.provider)
                                if (site.domain.isNotBlank()) append(" · ${site.domain}")
                            }
                        },
                        value = provider,
                        onChange = { provider = it },
                        placeholder = "Choose a site",
                        // site-logins-section.tsx:167-169 — coin sites carry a "paid" pill.
                        trailing = { value ->
                            if (availableSites.firstOrNull { it.provider == value }?.coin == true) PaidPill()
                        },
                    )
                },
                right = {
                    FieldLabel("Method")
                    RenzoSelect(
                        options = listOf(
                            "password" to "Username & password (auto-login)",
                            "cookie" to "Paste session cookie",
                        ),
                        value = mode,
                        onChange = { mode = it },
                    )
                },
            )
            Spacer(Modifier.height(12.dp))

            if (mode == "password") {
                // Web: `sm:grid-cols-2` — Username | Password.
                PairRow(
                    left = { LabelledField("Username / email", username, { username = it }) },
                    right = { LabelledField("Password", password, { password = it }, password = true) },
                )
            } else {
                LabelledField(
                    label = "Session cookie",
                    value = cookie,
                    onValueChange = { cookie = it },
                    placeholder = "name=value; name2=value2",
                    hint = "In your browser, log in to the site, open DevTools → Application → " +
                        "Cookies, and paste the cookie string (or the specific session cookie).",
                )
            }

            val canSubmit = provider.isNotEmpty() &&
                if (mode == "password") username.isNotBlank() && password.isNotEmpty() else cookie.isNotBlank()

            // Web: always visible, disabled until the form is complete.
            RenzoButton(
                text = if (mode == "password") "Log in & save" else "Save cookie",
                icon = Icons.Filled.VpnKey,
                busy = busy,
                enabled = canSubmit,
                onClick = {
                    busy = true
                    scope.launch {
                        val api = app.network.currentServiceOf<SiteAuthApi>()
                        runCatching {
                            if (mode == "password") {
                                api?.save(SaveSiteLoginDto(provider, username.trim(), password))
                            } else {
                                api?.saveCookie(SaveSiteCookieDto(provider, username.trim(), cookie.trim()))
                            }
                        }
                            .onSuccess { it?.let { r -> report(r.result) } }
                            .onFailure { snackbar.showSnackbar(it.apiMessage("Failed to save login")) }
                        username = ""; password = ""; cookie = ""
                        busy = false
                        refresh()
                    }
                },
            )
        } else if (!loading && creds.isNotEmpty()) {
            CardDivider()
            Text(
                "All known coin sites are configured. Remove one above to switch accounts.",
                style = MaterialTheme.typography.bodySmall,
                color = RenzoColors.MutedForeground,
            )
        }
    }

    confirmDelete?.let { target ->
        RenzoDialog(
            onDismiss = { confirmDelete = null },
            title = "Remove login",
            description = "Remove the saved login for ${target.provider}? Locked chapters will stop loading.",
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Box(modifier = Modifier.weight(1f))
                RenzoButton("Cancel", variant = "outline", onClick = { confirmDelete = null })
                Spacer(Modifier.width(8.dp))
                RenzoButton(
                    text = "Remove",
                    variant = "destructive",
                    onClick = {
                        confirmDelete = null
                        scope.launch {
                            val api = app.network.currentServiceOf<SiteAuthApi>()
                            runCatching { api?.remove(target.id) }
                                .onFailure { snackbar.showSnackbar(it.apiMessage("Failed to remove login")) }
                            refresh()
                        }
                    },
                )
            }
        }
    }
}

/**
 * site-logins-section.tsx `grid grid-cols-1 gap-3 sm:grid-cols-2`: two equal
 * columns with a 16dp gap at sm (>=640dp), the plain stacked column below —
 * [stackedGap] dp apart when the halves don't pad themselves.
 */
@Composable
private fun PairRow(
    stackedGap: Int = 0,
    left: @Composable () -> Unit,
    right: @Composable () -> Unit,
) {
    val sideBySide = !LocalIsTv.current && screenWidthDp() >= 640.dp
    if (sideBySide) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) { left() }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) { right() }
        }
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            left()
            if (stackedGap > 0) Spacer(Modifier.height(stackedGap.dp))
            right()
        }
    }
}

/**
 * site-logins-section.tsx:167-169 — `rounded-full bg-primary/15 px-1.5 py-0.5
 * text-[9px] font-medium uppercase tracking-wide text-primary`.
 */
@Composable
private fun PaidPill() {
    Text(
        "PAID",
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp,
        ),
        color = RenzoColors.Primary,
        modifier = Modifier
            .padding(start = 6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(RenzoColors.Primary.copy(alpha = 0.15f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** The web's StatusIcon: ok/manual_cookie ✓, failed ⚠, anything else ⏱. */
@Composable
private fun StatusIcon(status: String) {
    val (icon, tint) = when (status) {
        "ok" -> Icons.Filled.Check to RenzoColors.Emerald
        "manual_cookie" -> Icons.Filled.Check to RenzoColors.Blue
        "failed" -> Icons.Filled.Warning to RenzoColors.Red
        else -> Icons.Filled.Schedule to RenzoColors.Amber
    }
    Icon(icon, contentDescription = status, tint = tint, modifier = Modifier.size(16.dp))
}
