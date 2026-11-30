package app.renzoshiori.client.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VpnKey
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.renzoshiori.client.ShioriRuntime
import app.renzoshiori.client.ui.util.rememberImagePicker
import app.renzoshiori.client.ui.util.rememberOfflineFolderPicker
import app.renzoshiori.client.data.model.ChangePasswordRequestDto
import app.renzoshiori.client.data.model.UpdateUserDto
import app.renzoshiori.client.data.model.UserDto
import app.renzoshiori.client.data.model.UserLevel
import app.renzoshiori.client.data.network.AccountApi
import app.renzoshiori.client.ui.theme.RenzoColors
import app.renzoshiori.client.ui.tv.LocalIsTv
import top.levitatemedia.renzo.hub.core.notify.ReleaseAlerts
import app.renzoshiori.client.ui.util.screenWidthDp
import kotlinx.coroutines.launch

/**
 * Per-user Account page — transliterated from
 * RenzoFrontend/src/app/account/page.tsx.
 *
 * Same three sections behind the same section nav (Account / Site Logins /
 * Scrobbler), with the web's Profile picture and Security cards inline under
 * "Account". Everything here only ever reads or writes the caller's own data.
 *
 * The one addition over the web is the offline download folder, which is a
 * native-only concern (SAF tree) and has always lived on this screen, plus the
 * Sign out button the shell hands us via [onLogout].
 */
@Composable
fun AccountScreen(
    username: String,
    onBack: () -> Unit,
    onLogout: () -> Unit,
) {
    val app = ShioriRuntime.app
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var user by remember { mutableStateOf<UserDto?>(null) }
    var activeSection by remember { mutableStateOf("account") }

    // ── Profile picture ─────────────────────────────────────────────────
    var avatarBase64 by remember { mutableStateOf<String?>(null) }
    var avatarContentType by remember { mutableStateOf<String?>(null) }
    var previewBase64 by remember { mutableStateOf<String?>(null) }
    var gravatarEmail by remember { mutableStateOf("") }
    var avatarError by remember { mutableStateOf("") }
    var savingAvatar by remember { mutableStateOf(false) }

    // ── Email + password ────────────────────────────────────────────────
    var email by remember { mutableStateOf("") }
    var savingEmail by remember { mutableStateOf(false) }
    // Reset links go to this address, so changing it needs the password (web emailNeedsPassword).
    var emailPassword by remember { mutableStateOf("") }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordError by remember { mutableStateOf("") }
    var savingPassword by remember { mutableStateOf(false) }

    // ── Native-only: offline download folder ────────────────────────────
    val store = ShioriRuntime.app.offlineStore
    var folderLabel by remember { mutableStateOf(store.folderLabel()) }
    val folderPicker = rememberOfflineFolderPicker { label ->
        if (label != null) folderLabel = label
    }

    suspend fun reload() {
        runCatching { app.network.currentServiceOf<AccountApi>()?.me() }
            .onSuccess {
                user = it
                previewBase64 = it?.avatarBase64
                email = it?.email ?: ""
            }
    }

    LaunchedEffect(Unit) { reload() }

    val avatarPicker = rememberImagePicker { bytes, mime ->
        if (bytes != null) {
            when (val loaded = validatePickedAvatar(bytes, mime)) {
                is AvatarLoad.Ok -> {
                    avatarBase64 = loaded.base64
                    avatarContentType = loaded.contentType
                    previewBase64 = loaded.base64
                    avatarError = ""
                }
                is AvatarLoad.Failed -> avatarError = loaded.message
            }
        }
    }

    val notificationsHere = ReleaseAlerts.supported && !LocalIsTv.current
    // account/page.tsx: site logins write the ONE browser session the server
    // shares (and the auto-buy switch spends it), so the section is the
    // Owner's alone; the server refuses those writes below Owner.
    val canOwner = (user?.level ?: UserLevel.USER) >= UserLevel.OWNER
    val sections = listOfNotNull(
        SettingsNavSection("account", "Account", Icons.Filled.Person),
        // Web: MonitorSmartphone — the remembered sign-ins on this account.
        SettingsNavSection("content", "Content Preferences", Icons.Filled.AutoAwesome),
        SettingsNavSection("devices", "Devices", Icons.Filled.Devices),
        if (canOwner) SettingsNavSection("site-logins", "Site Logins", Icons.Filled.VpnKey) else null,
        SettingsNavSection("scrobbler", "Scrobbler", Icons.Filled.Sensors),
        // Android phones only: the web has no notifications.
        if (notificationsHere) SettingsNavSection("notifications", "Notifications", Icons.Filled.Notifications) else null,
    )

    SettingsScaffold(title = "Account", onBack = onBack, snackbar = snackbar) { padding ->
        // account/page.tsx: `mx-auto max-w-4xl` page column; at lg the section
        // nav sits beside the content (`lg:grid-cols-[200px_1fr] lg:items-start`),
        // below lg the same stack renders full width with the drawer trigger.
        val wide = !LocalIsTv.current && screenWidthDp() >= 1024.dp
        val sectionNav: @Composable () -> Unit = {
            SettingsSectionNav(
                sections = sections,
                activeId = activeSection,
                onChange = { activeSection = it },
                drawerTitle = "Account",
            )
        }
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
            PageHeading(
                "Account",
                "Personal settings for ${user?.username ?: username} — private to you.",
            )
            Spacer(Modifier.height(16.dp))

            val sectionContent: @Composable () -> Unit = {
                Column(modifier = Modifier.fillMaxWidth()) {
            when (activeSection) {
                // ── Account ─────────────────────────────────────────────
                "account" -> {
                    SettingsCard(
                        title = "Profile picture",
                        description = "Shown on the account menu and the users list.",
                    ) {
                        if (avatarError.isNotEmpty()) ErrorBox(avatarError)

                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Avatar(
                                image = decodeAvatar(previewBase64),
                                initials = (user?.username ?: username).take(2).uppercase(),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    RenzoButton(
                                        text = "Upload image",
                                        icon = Icons.Filled.Upload,
                                        variant = "outline",
                                        small = true,
                                        onClick = { avatarPicker() },
                                    )
                                    if (previewBase64 != null) {
                                        Spacer(Modifier.width(8.dp))
                                        RenzoButton(
                                            text = "Remove",
                                            variant = "ghost",
                                            small = true,
                                            busy = savingAvatar,
                                            onClick = {
                                                savingAvatar = true
                                                avatarError = ""
                                                scope.launch {
                                                    runCatching {
                                                        app.network.currentServiceOf<AccountApi>()
                                                            ?.updateMe(UpdateUserDto(removeAvatar = true))
                                                    }
                                                        .onSuccess {
                                                            avatarBase64 = null
                                                            avatarContentType = null
                                                            previewBase64 = null
                                                            snackbar.showSnackbar("Avatar removed")
                                                        }
                                                        .onFailure {
                                                            avatarError = it.apiMessage("Failed to remove avatar")
                                                        }
                                                    savingAvatar = false
                                                    reload()
                                                }
                                            },
                                        )
                                    }
                                }
                                // account/page.tsx:247, minus "in your browser" — untrue here.
                                Hint("Any image works — it's center-cropped and resized before upload.")
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        FieldLabel("Use Gravatar")
                        val gravatarField: @Composable () -> Unit = {
                            RenzoTextField(
                                value = gravatarEmail,
                                onValueChange = { gravatarEmail = it },
                                placeholder = "you@example.com",
                                keyboardType = KeyboardType.Email,
                            )
                        }
                        // Web: always visible; inert until an address is typed.
                        val fetchButton: @Composable () -> Unit = {
                            RenzoButton(
                                text = "Fetch",
                                variant = "secondary",
                                small = true,
                                enabled = gravatarEmail.isNotBlank(),
                                onClick = {
                                    avatarError = ""
                                    scope.launch {
                                        when (val loaded = fetchGravatarBase64(gravatarEmail)) {
                                            is AvatarLoad.Ok -> {
                                                avatarBase64 = loaded.base64
                                                avatarContentType = loaded.contentType
                                                previewBase64 = loaded.base64
                                            }
                                            is AvatarLoad.Failed -> avatarError = loaded.message
                                        }
                                    }
                                },
                            )
                        }
                        // account/page.tsx `flex flex-wrap gap-2`: field + Fetch share a row at sm.
                        if (!LocalIsTv.current && screenWidthDp() >= 640.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Box(modifier = Modifier.weight(1f)) { gravatarField() }
                                Spacer(Modifier.width(8.dp))
                                fetchButton()
                            }
                        } else {
                            gravatarField()
                            Spacer(Modifier.height(8.dp))
                            fetchButton()
                        }
                        Hint(
                            "Looks up that address's Gravatar as a preview — nothing changes until " +
                                "you save. The email itself is never sent to the server.",
                        )

                        // Web `disabled={!avatarDirty || savingAvatar}`: always visible.
                        Spacer(Modifier.height(12.dp))
                        RenzoButton(
                            text = if (savingAvatar) "Saving…" else "Save avatar",
                            busy = savingAvatar,
                            enabled = avatarBase64 != null,
                            onClick = {
                                savingAvatar = true
                                avatarError = ""
                                scope.launch {
                                    runCatching {
                                        app.network.currentServiceOf<AccountApi>()?.updateMe(
                                            UpdateUserDto(
                                                avatarBase64 = avatarBase64,
                                                avatarContentType = avatarContentType,
                                            ),
                                        )
                                    }
                                        .onSuccess {
                                            avatarBase64 = null
                                            avatarContentType = null
                                            gravatarEmail = ""
                                            snackbar.showSnackbar("Avatar updated")
                                        }
                                        .onFailure {
                                            avatarError = it.apiMessage("Failed to save avatar")
                                        }
                                    savingAvatar = false
                                    reload()
                                }
                            },
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    // ── Security ────────────────────────────────────────
                    SettingsCard(
                        title = "Security",
                        description = "Changing your password signs out all your other sessions.",
                    ) {
                        FieldLabel("Email", Icons.Filled.Mail)
                        val emailField: @Composable () -> Unit = {
                            RenzoTextField(
                                value = email,
                                onValueChange = { email = it },
                                placeholder = "Optional — used for password reset",
                                keyboardType = KeyboardType.Email,
                            )
                        }
                        val emailDirty = email.trim() != (user?.email ?: "")
                        val emailNeedsPassword = emailDirty && user?.hasPassword == true
                        val emailPasswordField: @Composable () -> Unit = {
                            RenzoTextField(
                                value = emailPassword,
                                onValueChange = { emailPassword = it },
                                placeholder = "Current password",
                                password = true,
                            )
                        }
                        // Web `disabled={!emailDirty || savingEmail || (emailNeedsPassword && !emailPassword)}`: always visible.
                        val emailSaveButton: @Composable () -> Unit = {
                            RenzoButton(
                                text = if (savingEmail) "Saving…" else "Save",
                                busy = savingEmail,
                                enabled = emailDirty && !(emailNeedsPassword && emailPassword.isEmpty()),
                                onClick = {
                                    savingEmail = true
                                    scope.launch {
                                        runCatching {
                                            app.network.currentServiceOf<AccountApi>()?.updateMe(
                                                UpdateUserDto(
                                                    email = email.trim(),
                                                    currentPassword = emailPassword.takeIf { emailNeedsPassword },
                                                ),
                                            )
                                        }
                                            .onSuccess {
                                                emailPassword = ""
                                                snackbar.showSnackbar("Email updated")
                                            }
                                            .onFailure {
                                                snackbar.showSnackbar(it.apiMessage("Failed to update email"))
                                            }
                                        savingEmail = false
                                        reload()
                                    }
                                },
                            )
                        }
                        // account/page.tsx `flex flex-wrap gap-2`: field + Save share a row at sm.
                        if (!LocalIsTv.current && screenWidthDp() >= 640.dp) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Box(modifier = Modifier.weight(1f)) { emailField() }
                                if (emailNeedsPassword) {
                                    Spacer(Modifier.width(8.dp))
                                    Box(modifier = Modifier.width(192.dp)) { emailPasswordField() } // sm:w-48
                                }
                                Spacer(Modifier.width(8.dp))
                                emailSaveButton()
                            }
                        } else {
                            emailField()
                            if (emailNeedsPassword) {
                                Spacer(Modifier.height(8.dp))
                                emailPasswordField()
                            }
                            Spacer(Modifier.height(8.dp))
                            emailSaveButton()
                        }
                        Hint(
                            "Password-reset links are sent here. Leave empty to disable email reset " +
                                "for this account.",
                        )

                        CardDivider(top = 20, bottom = 12)
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
                            Icon(
                                Icons.Filled.Lock, contentDescription = null,
                                tint = RenzoColors.Foreground,
                                modifier = Modifier.padding(end = 6.dp).size(14.dp),
                            )
                            Text(
                                "Password",
                                style = MaterialTheme.typography.titleSmall,
                                color = RenzoColors.Foreground,
                            )
                        }
                        if (passwordError.isNotEmpty()) ErrorBox(passwordError)
                        // account/page.tsx `sm:grid-cols-2`: Current | New paired,
                        // Confirm at half width (`sm:w-1/2`).
                        FieldPair(
                            breakpoint = 640.dp,
                            left = {
                                LabelledField("Current password", currentPassword, { currentPassword = it }, password = true)
                            },
                            right = {
                                LabelledField(
                                    label = "New password",
                                    value = newPassword,
                                    onValueChange = { newPassword = it },
                                    placeholder = "At least 8 characters",
                                    password = true,
                                )
                            },
                        )
                        FieldPair(
                            breakpoint = 640.dp,
                            left = {
                                LabelledField("Confirm new password", confirmPassword, { confirmPassword = it }, password = true)
                            },
                        )
                        RenzoButton(
                            text = if (savingPassword) "Changing…" else "Update password",
                            icon = Icons.Filled.Check,
                            busy = savingPassword,
                            onClick = {
                                passwordError = ""
                                when {
                                    newPassword.length < 8 ->
                                        passwordError = "New password must be at least 8 characters"
                                    newPassword != confirmPassword ->
                                        passwordError = "Passwords do not match"
                                    else -> {
                                        savingPassword = true
                                        scope.launch {
                                            runCatching {
                                                app.network.currentServiceOf<AccountApi>()?.changePassword(
                                                    ChangePasswordRequestDto(currentPassword, newPassword),
                                                )
                                            }
                                                .onSuccess { response ->
                                                    val serverError = response?.error
                                                    if (response?.success == false && !serverError.isNullOrBlank()) {
                                                        passwordError = serverError
                                                    } else {
                                                        currentPassword = ""
                                                        newPassword = ""
                                                        confirmPassword = ""
                                                        snackbar.showSnackbar("Password changed")
                                                    }
                                                }
                                                .onFailure {
                                                    passwordError = it.apiMessage("Failed to change password")
                                                }
                                            savingPassword = false
                                        }
                                    }
                                }
                            },
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    // ── Offline downloads (native-only) ─────────────────
                    SettingsCard(
                        title = "Offline downloads",
                        description = "Where chapters downloaded for offline reading are written on " +
                            "this device.",
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                folderLabel ?: "App default (private storage)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = RenzoColors.MutedForeground,
                                modifier = Modifier.weight(1f),
                            )
                            RenzoButton(
                                text = "Choose…",
                                variant = "outline",
                                small = true,
                                onClick = { folderPicker() },
                            )
                        }
                        CardDivider()
                        RenzoButton(
                            text = "Sign out",
                            icon = Icons.AutoMirrored.Filled.Logout,
                            variant = "destructive",
                            onClick = onLogout,
                        )
                    }
                }

                // ── Content Preferences — this user's own languages and 18+ ──
                "content" -> SettingsCard(
                    title = "Content Preferences",
                    description = "Your languages and content filters. They apply to you only; " +
                        "anything you leave alone follows the server's defaults.",
                ) {
                    AccountContentPreferences(snackbar)
                }

                // ── Devices — the remembered sign-ins on this account ──
                "devices" -> SettingsCard(
                    title = "Devices",
                    description = "Browsers and televisions that stay signed in to your account. " +
                        "Sign out anything you don't recognise — or any TV you no longer use.",
                ) {
                    DevicesSection(snackbar, onLogout)
                }

                // ── Site logins ─────────────────────────────────────────
                "site-logins" -> if (canOwner) SettingsCard(
                    title = "Site Logins",
                    description = "Log in to coin/paid sites (e.g. EzManga) so Renzo Shiori can load " +
                        "chapters you own — these credentials are yours alone and aren't visible to " +
                        "other users.",
                ) {
                    SiteLoginsSection(snackbar)
                }

                // ── Notifications (Android phones only) ─────────────────
                "notifications" -> SettingsCard(
                    title = "Notifications",
                    description = "On this device only. Get a notification when a series in your " +
                        "library has a new chapter.",
                ) {
                    NotificationsSection()
                }

                // ── Scrobbler ───────────────────────────────────────────
                "scrobbler" -> SettingsCard(
                    title = "Scrobbler",
                    description = "Link external trackers (AniList, MyAnimeList, Kitsu, MangaDex) to " +
                        "sync your reading progress. Your connections are private to your account — " +
                        "no other user can see them.",
                ) {
                    ScrobblerSettings(snackbar)
                }
            }
                }
            }

            if (wide) {
                // lg:grid-cols-[200px_1fr] lg:items-start, gap-5
                Row(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.width(200.dp)) { sectionNav() }
                    Spacer(Modifier.width(20.dp))
                    Column(modifier = Modifier.weight(1f)) { sectionContent() }
                }
            } else {
                sectionNav()
                Spacer(Modifier.height(16.dp))
                sectionContent()
            }

            Spacer(Modifier.height(28.dp))
            }
        }
    }
}
