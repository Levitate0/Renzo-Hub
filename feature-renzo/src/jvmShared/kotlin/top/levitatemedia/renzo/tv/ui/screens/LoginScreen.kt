package top.levitatemedia.renzo.tv.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import top.levitatemedia.renzo.tv.ui.kit.LocalIsTv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import top.levitatemedia.renzo.tv.AppServices
import top.levitatemedia.renzo.tv.resources.Res
import top.levitatemedia.renzo.tv.resources.renzo_wordmark
import top.levitatemedia.renzo.tv.api.ApiError
import top.levitatemedia.renzo.tv.api.PublicUser
import top.levitatemedia.renzo.tv.ui.components.focusRing
import top.levitatemedia.renzo.tv.ui.components.tvClickable
import top.levitatemedia.renzo.tv.ui.theme.RenzoColors
import top.levitatemedia.renzo.hub.core.isCleartextServer

/**
 * Sign-in gate, matched to the Shiori half's login page (AuthUi.kt /
 * LoginScreen.kt) so the two halves read as one app: a vertically-centred
 * 8dp-radius card, the banner in the header with "Enter your credentials to
 * log in" beneath it, LABELLED fields ("Username" / "Password" with
 * Enter-your-… placeholders), a "Remember me" checkbox, a full-width primary
 * "Log in" that says "Logging in..." while busy, and centred link rows. The
 * banner stays Renzo's own wordmark, and the Renzo-specific pieces survive:
 * first-run setup notice, generic forgot-password reply, server address line.
 */
@Composable
fun LoginScreen(app: AppServices, onBackToPicker: (() -> Unit)? = null, onChangeServer: (() -> Unit)? = null, onLoggedIn: (PublicUser) -> Unit) {
    // On a television, pairing is the default way in: a code read off the
    // screen and approved elsewhere beats spelling a password out with a
    // D-pad (HANDOFFrenzohub_tvcode.md — the server side is always on now).
    // The password form stays one press away, and pairing declares itself
    // unsupported gracefully against an older server.
    val isTv = app.isTv
    // The paste-a-link doors under the form (the Shiori half's "I have the
    // reset link" / "Have an invite link?"): emailed reset and invite links
    // open a browser, so these are how a Hub user redeems one.
    var route by remember { mutableStateOf(AuthRoute.Login) }
    // Declared above the route switch so it survives a trip to the reset /
    // invite card — a TV user comes back to the password form they left.
    var pairing by remember(isTv) { mutableStateOf(isTv) }
    when (route) {
        AuthRoute.Login -> Unit
        AuthRoute.Reset -> {
            ResetPasswordScreen(app, onBackToLogin = { route = AuthRoute.Login }, onLoggedIn = onLoggedIn)
            return
        }
        AuthRoute.Invite -> {
            AcceptInviteScreen(app, onBackToLogin = { route = AuthRoute.Login }, onLoggedIn = onLoggedIn)
            return
        }
    }
    if (pairing) {
        RenzoTvPairingScreen(
            app = app,
            onPaired = onLoggedIn,
            onUsePassword = { pairing = false },
        )
        return
    }
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var rememberMe by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var setupRequired by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    // With a remote there's no tap to place the cursor, so land on the first field.
    val usernameRequester = remember { FocusRequester() }
    LaunchedEffect(isTv) {
        if (isTv) runCatching { usernameRequester.requestFocus() }
    }

    fun submit() {
        if (busy) return
        if (username.isBlank() || password.isEmpty()) {
            error = "Enter your username and password."
            return
        }
        attempt++
    }

    // Forgot password: username-gated; a 2xx is answered generically (no
    // account/email enumeration), while a refusal or an unreachable server
    // sent nothing and says so — web login-gate forgot().
    fun forgot() {
        if (busy) return
        if (username.trim().isEmpty()) {
            error = "Enter your username first"
            return
        }
        busy = true
        error = null
        notice = null
        scope.launch {
            try {
                app.repo.forgot(username.trim())
                notice = "If that account exists and has an email set, a reset link was sent."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ApiError) {
                error = if (e.status == 0) {
                    "Couldn't reach the server — try again"
                } else {
                    // ApiClient falls back to "HTTP <code>" when the body had no `error`.
                    e.message?.takeIf { it.isNotBlank() && it != "HTTP ${e.status}" }
                        ?: "Couldn't request a reset link — try again later"
                }
            } catch (_: Exception) {
                error = "Couldn't reach the server — try again"
            } finally {
                busy = false
            }
        }
    }

    // Boot routed here on user==null too — surface first-run setup if that's why.
    LaunchedEffect(Unit) {
        try {
            setupRequired = app.repo.me().setupRequired == true
        } catch (_: Exception) {
            // 401 / unreachable — nothing to surface, the form handles it.
        }
    }

    LaunchedEffect(attempt) {
        if (attempt == 0) return@LaunchedEffect
        busy = true
        error = null
        notice = null
        try {
            val user = app.repo.login(username.trim(), password, rememberMe)
            busy = false
            onLoggedIn(user)
        } catch (e: ApiError) {
            busy = false
            error = when (e.status) {
                0 -> "Can't reach the server. Check your connection."
                401 -> "Invalid credentials"
                429 -> e.message ?: "Too many attempts. Try again later."
                else -> e.message ?: "Sign-in failed (HTTP ${e.status})."
            }
        } catch (_: Exception) {
            busy = false
            error = "Sign-in failed. Try again."
        }
    }

    // Laid out exactly like the Shiori half's LoginCard (AuthCardHeader +
    // AuthCardContent); only the banner and Renzo's own links differ.
    GatePage(isTv = app.isTv) {
        GateHeader {
            GateBanner()
            GateDescription("Enter your credentials to log in")
        }
        GateContent {
            // Plain http: the password below goes out unencrypted — say so.
            if (app.prefs.serverUrl?.let(::isCleartextServer) == true) {
                GateErrorBox("Not secure: this server is reached over http://, so your password is sent unencrypted.")
                Spacer(Modifier.height(16.dp))
            }
            if (setupRequired) {
                GateNoticeBox("This server has no accounts yet — open it in a web browser to finish setup first.")
                Spacer(Modifier.height(16.dp))
            }
            if (error != null) {
                GateErrorBox(error ?: "")
                Spacer(Modifier.height(16.dp))
            } else if (notice != null) {
                GateNoticeBox(notice ?: "")
                Spacer(Modifier.height(16.dp))
            }

            GateLabel("Username")
            Spacer(Modifier.height(8.dp))
            GateTextField(
                value = username,
                onValueChange = { username = it; error = null },
                placeholder = "Enter your username",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions.Default,
                modifier = Modifier.focusRequester(usernameRequester),
            )
            Spacer(Modifier.height(16.dp))

            GateLabel("Password")
            Spacer(Modifier.height(8.dp))
            GateTextField(
                value = password,
                onValueChange = { password = it; error = null },
                placeholder = "Enter your password",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submit() }),
                visualTransformation = PasswordVisualTransformation(),
            )
            Spacer(Modifier.height(16.dp))

            GateCheckboxRow(rememberMe, "Remember me") { rememberMe = !rememberMe }
            Spacer(Modifier.height(16.dp))

            GateButton(label = if (busy) "Logging in..." else "Log in", enabled = !busy) { submit() }
            Spacer(Modifier.height(16.dp))

            GateLinkRow("Forgot password?", enabled = !busy) { forgot() }
            GateLinkRow("I have the reset link", enabled = !busy) { route = AuthRoute.Reset }
            GateLinkRow("Have an invite link? Create your account", enabled = !busy) { route = AuthRoute.Invite }
            if (onChangeServer != null) {
                GateLinkRow("Use a different server", onClick = onChangeServer)
            }
            if (onBackToPicker != null) {
                GateLinkRow("Back to app picker", onClick = onBackToPicker)
            }
        }
    }
}

private enum class AuthRoute { Login, Reset, Invite }

// --- Gate kit: the Shiori half's AuthUi.kt, transliterated piece for piece --
// (separate module, so its own copy). Same numbers: max-w-md 448, mx-4 16,
// p-6 24, header space-y-3 12, h-9 controls, rounded-md 6, rounded-xl 12.

private val ControlShape = RoundedCornerShape(6.dp)
private val CardShape = RoundedCornerShape(12.dp)

/** AuthPageScaffold + AuthCard: centred card column; TV scales to fit instead of scrolling. */
@Composable
internal fun GatePage(isTv: Boolean, content: @Composable ColumnScope.() -> Unit) {
    // The gates sit outside AppRoot's provider, so supply it here.
    CompositionLocalProvider(LocalIsTv provides isTv) {
        TvGateFit(isTv) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(RenzoColors.Background)
                    // Edge-to-edge window: adjustResize is off, so lift above the IME.
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    // The panel crops roughly 5% of every edge.
                    .padding(vertical = if (isTv) 27.dp else 24.dp, horizontal = if (isTv) 48.dp else 0.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(Modifier.widthIn(max = 448.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(CardShape)
                            .background(RenzoColors.Card)
                            .border(1.dp, RenzoColors.Border, CardShape),
                        content = content,
                    )
                }
            }
        }
    }
}

/** The single-column gate card the reset / invite / pairing screens use. */
@Composable
internal fun GateCard(isTv: Boolean, content: @Composable ColumnScope.() -> Unit) {
    GatePage(isTv) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** AuthCardHeader(spacing = 12.dp) — `p-6 space-y-3`. */
@Composable
internal fun GateHeader(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

/** AuthCardContent — `p-6 pt-0`. */
@Composable
internal fun GateContent(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp), content = content)
}

/** TV: lay the gate out at a lower density so it fits the panel; else 1:1.
 *  720dp covers the tallest gate (login with every link row). */
@Composable
private fun TvGateFit(isTv: Boolean, content: @Composable () -> Unit) {
    if (isTv) top.levitatemedia.renzo.hub.core.TvFit(designHeightDp = 720) { content() } else content()
}

/** The banner slot of Shiori's login: `w-64 max-w-full`, shaped like Shiori's
 *  banner (1221×573) so Renzo's squarer wordmark fits it at the same height. */
@Composable
internal fun GateBanner() {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(Res.drawable.renzo_wordmark),
            contentDescription = "Renzo",
            contentScale = ContentScale.Fit,
            modifier = Modifier.widthIn(max = 256.dp).fillMaxWidth().aspectRatio(1221f / 573f),
        )
    }
}

/** AuthCardDescription — `text-sm text-muted-foreground text-center`. */
@Composable
internal fun GateDescription(text: String) {
    Text(
        text,
        color = RenzoColors.MutedForeground,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** AuthLabel — `text-sm font-medium leading-none`. */
@Composable
internal fun GateLabel(text: String) {
    Text(
        text,
        color = RenzoColors.Foreground,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        style = MaterialTheme.typography.labelLarge,
    )
}

/** AuthErrorBox — `p-3 text-sm text-red-500 bg-red-950 rounded-md`. */
@Composable
internal fun GateErrorBox(message: String) {
    Box(Modifier.fillMaxWidth().clip(ControlShape).background(Color(0xFF450A0A)).padding(12.dp)) {
        Text(message, color = RenzoColors.Red500, fontSize = 14.sp, lineHeight = 20.sp, style = MaterialTheme.typography.bodyMedium)
    }
}

/** AuthNoticeBox — `p-3 text-sm rounded-md bg-muted text-muted-foreground`. */
@Composable
internal fun GateNoticeBox(message: String) {
    Box(Modifier.fillMaxWidth().clip(ControlShape).background(RenzoColors.Muted).padding(12.dp)) {
        Text(message, color = RenzoColors.MutedForeground, fontSize = 14.sp, lineHeight = 20.sp, style = MaterialTheme.typography.bodyMedium)
    }
}

/** AuthInput — `h-9 rounded-md border px-3 py-1 text-sm`; TV adds the 3dp ring. */
@Composable
internal fun GateTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    // web `disabled:opacity-60` — the invite gate's preset (locked) username.
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = RenzoColors.Foreground, fontSize = 14.sp),
        cursorBrush = SolidColor(RenzoColors.Foreground),
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        modifier = modifier
            .fillMaxWidth()
            .let { if (enabled) it else it.alpha(0.6f) }
            .heightIn(min = 36.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(ControlShape)
            .border(1.dp, if (focused) RenzoColors.Primary else RenzoColors.Border, ControlShape)
            .focusRing(LocalIsTv.current && focused, 6.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(placeholder, color = RenzoColors.MutedForeground, fontSize = 14.sp, style = MaterialTheme.typography.bodyMedium)
                }
                inner()
            }
        },
    )
}

/** AuthPrimaryButton — Button variant="default", full width. */
@Composable
internal fun GateButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = RenzoColors.Primary,
            contentColor = RenzoColors.PrimaryForeground,
            disabledContainerColor = RenzoColors.Primary.copy(alpha = 0.5f),
            disabledContentColor = RenzoColors.PrimaryForeground.copy(alpha = 0.5f),
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusRing(LocalIsTv.current && focused, 8.dp),
    ) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.labelLarge)
    }
}

/** AuthOutlineButton — Button variant="outline". */
@Composable
internal fun GateOutlineButton(label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, RenzoColors.Border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = RenzoColors.Background,
            contentColor = RenzoColors.Foreground,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusRing(LocalIsTv.current && focused, 8.dp),
    ) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.labelLarge)
    }
}

/** AuthCheckboxRow — shadcn Checkbox (`h-4 w-4 rounded-sm border-primary`) + its label. */
@Composable
private fun GateCheckboxRow(checked: Boolean, label: String, onToggle: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val isTv = LocalIsTv.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .clip(ControlShape)
            .focusRing(isTv && focused, 6.dp)
            .gateClickable(isTv, { focused = it }, onToggle)
            .padding(vertical = 4.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(16.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (checked) RenzoColors.Primary else Color.Transparent)
                .border(1.dp, RenzoColors.Primary, RoundedCornerShape(4.dp)),
        ) {
            if (checked) {
                Icon(Icons.Filled.Check, contentDescription = null, tint = RenzoColors.PrimaryForeground, modifier = Modifier.size(12.dp))
            }
        }
        Text(label, color = RenzoColors.Foreground, fontSize = 14.sp, style = MaterialTheme.typography.bodyMedium)
    }
}

/** AuthLinkRow — the muted centred links at the foot of every gate. */
@Composable
internal fun GateLinkRow(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val isTv = LocalIsTv.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text,
            color = if (isTv && focused) RenzoColors.Foreground else RenzoColors.MutedForeground,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .clip(ControlShape)
                .focusRing(isTv && focused, 6.dp)
                .let { m -> if (enabled) m.gateClickable(isTv, { focused = it }, onClick) else m.alpha(0.5f) }
                .padding(vertical = 6.dp, horizontal = 8.dp),
        )
    }
}

/** TV: the focusable D-pad wrapper; touch/desktop: a plain click with no ripple (as Shiori). */
@Composable
private fun Modifier.gateClickable(isTv: Boolean, onFocused: (Boolean) -> Unit, onClick: () -> Unit): Modifier =
    if (isTv) tvClickable(onFocused = onFocused, onClick = onClick)
    else clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
