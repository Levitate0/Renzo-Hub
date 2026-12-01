package app.renzoshiori.client.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.renzoshiori.client.data.auth.TokenStore
import app.renzoshiori.client.data.model.ForgotPasswordRequestDto
import app.renzoshiori.client.data.model.ResetPasswordRequestDto
import app.renzoshiori.client.data.model.SetPasswordRequestDto
import app.renzoshiori.client.data.model.UserDto
import app.renzoshiori.client.data.network.ApiService
import app.renzoshiori.client.data.network.AuthExtraApi
import app.renzoshiori.client.data.network.NetworkModule
import app.renzoshiori.client.data.network.serverErrorMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.levitatemedia.renzo.hub.core.HubSession
import top.levitatemedia.renzo.hub.core.HubTarget
import top.levitatemedia.renzo.hub.core.isCertificateFailure

sealed interface AuthStep {
    /**
     * A saved session is being restored. Its own step so the Connect screen
     * does not flash up first: it used to be the initial state while the
     * session was checked, and the screen a failed check was left on.
     */
    data object Restoring : AuthStep
    data object Connect : AuthStep
    data class Login(val users: List<UserDto>?, val serverUrl: String) : AuthStep
    data class SignedIn(val user: UserDto) : AuthStep
}

data class AuthUiState(
    val step: AuthStep = AuthStep.Connect,
    val loading: Boolean = false,
    val error: String? = null,
    /**
     * Connect only: https failed but a server answered on this http:// address.
     * Never taken automatically — the user has to accept it, warned.
     */
    val insecureOffer: String? = null,
)

/**
 * State for the three public password flows (/auth/forgot-password,
 * /auth/reset-password, /auth/set-password). Kept separate from [AuthUiState]
 * so an in-flight reset can never fight with the login card's own
 * loading/error, exactly like the web app where each page owns its own
 * `pending`/`error`/`submitted` state.
 */
data class PasswordFlowState(
    val pending: Boolean = false,
    val error: String? = null,
    /** forgot-password: the generic "if that email is on file…" confirmation. */
    val emailSubmitted: Boolean = false,
    /** reset-password succeeded — the web navigates to /login?reset=1. */
    val resetDone: Boolean = false,
)

/** Known product-name aliases a server may report — mirrors the old WebView
 * shell's isRenzoServer() check, including legacy brand names. */
private val KNOWN_PRODUCTS = setOf("renzo shiori", "renzo", "rensaio")

private const val UNTRUSTED_CERT =
    "That server's HTTPS certificate isn't trusted (expired, self-signed, or something is " +
        "intercepting the connection), so Renzo Hub won't sign in to it. Fix the certificate, " +
        "or, for a server on your own network, enter its address starting with http://."

class AuthViewModel : ViewModel() {
    // Shared singletons from RenzoApp — the SAME TokenStore/NetworkModule the
    // rest of the app (Library/Series/Reader ViewModels, Coil) uses, so the
    // refresh cookie jar and token state can never diverge between screens.
    private val tokenStore = app.renzoshiori.client.ShioriRuntime.app.tokenStore
    private val network = app.renzoshiori.client.ShioriRuntime.app.network

    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    private val _passwordFlow = MutableStateFlow(PasswordFlowState())
    val passwordFlow: StateFlow<PasswordFlowState> = _passwordFlow.asStateFlow()

    private var api: ApiService? = null

    /** Retrofit client for the public password endpoints, bound to the connected server. */
    private fun authExtra(): AuthExtraApi? = network.currentServiceOf<AuthExtraApi>()

    /**
     * The web login page pre-fills `localStorage.renzo_remembered_username`;
     * the native equivalent is the encrypted TokenStore's last signed-in name,
     * which [login] keeps in sync with the Remember me checkbox.
     */
    val rememberedUsername: String? get() = tokenStore.lastUsername

    init {
        // Whose downloads this device shows (review finding 16). The offline
        // stand-in user (no id) keeps the last real one.
        viewModelScope.launch {
            _state.collect { s ->
                val u = (s.step as? AuthStep.SignedIn)?.user ?: return@collect
                if (u.id.isNotEmpty()) app.renzoshiori.client.ShioriRuntime.app.offline.setOwner(u.username)
            }
        }

        // A refused refresh means the session really is over. Land on the login
        // screen rather than leaving the user on an empty library with no
        // explanation. Collected here, not in a composable, so it survives the
        // screen being recomposed or torn down.
        //
        // Filtered by target: the Hub holds a second, independent session
        // against the anime server, and an expiry there must not sign this half
        // out. There is no POST /logout — the server has already refused the
        // credential the interceptor cleared.
        viewModelScope.launch {
            HubSession.unauthorized.collect { target ->
                if (target != HubTarget.Shiori) return@collect
                if (_state.value.step !is AuthStep.SignedIn) return@collect
                tokenStore.clearSession()
                _passwordFlow.value = PasswordFlowState()
                val serverUrl = tokenStore.serverUrl
                val status = serverUrl?.let {
                    runCatching { network.apiFor(it).authStatus() }.getOrNull()
                }
                _state.value = AuthUiState(
                    step = if (serverUrl == null) AuthStep.Connect
                    else AuthStep.Login(users = status?.users, serverUrl = serverUrl),
                    error = "Your session expired — please sign in again.",
                )
            }
        }

        // Already connected + logged in from a previous launch? Skip straight
        // to Library. Only a definite 401/403 (expired/revoked token) drops
        // the session — any other failure (offline, server briefly down) must
        // NOT kick the user back to Connect: proceed signed-in with what we
        // know locally so the offline library still opens on a plane.
        val savedServer = tokenStore.serverUrl
        val savedToken = tokenStore.accessToken
        // A stored refresh cookie is enough on its own: the access token is
        // short-lived by design, so "Remember me" means coming back days later
        // with an expired token — the interceptor trades the cookie for a new
        // one on the first 401. Requiring a live token here would refuse to
        // restore exactly the sessions remember-me exists to keep.
        if (savedServer != null && (savedToken != null || tokenStore.refreshCookie != null)) {
            api = network.apiFor(savedServer)
            _state.value = AuthUiState(step = AuthStep.Restoring)
            viewModelScope.launch {
                runCatching { api!!.me() }
                    .onSuccess { _state.value = AuthUiState(step = AuthStep.SignedIn(it)) }
                    .onFailure { e ->
                        val code = (e as? retrofit2.HttpException)?.code()
                        if (code == 401 || code == 403) {
                            // Final: the interceptor has already offered the
                            // remember-me cookie and the server refused it (or
                            // there was none). Anything it could not ASK about
                            // arrives as an IOException instead, below.
                            tokenStore.clearSession()
                            val status = runCatching { network.apiFor(savedServer).authStatus() }.getOrNull()
                            _state.value = AuthUiState(
                                step = AuthStep.Login(users = status?.users, serverUrl = savedServer),
                                error = "Your session expired — please sign in again.",
                            )
                        } else {
                            _state.value = AuthUiState(
                                step = AuthStep.SignedIn(offlinePlaceholderUser(tokenStore.lastUsername)),
                            )
                        }
                    }
            }
        } else if (savedServer != null) {
            // A known server but no credential at all. Either a sign-out from a
            // previous launch, or the encrypted store was found unreadable and
            // wiped moments ago ([TokenStore.wasReset]) — the case the server
            // logs as "the request carried no refresh cookie" (session handoff
            // §7). Land on Login for the saved server, never back on Connect,
            // and when the wipe is the reason, SAY so: an unexplained sign-out
            // nobody asked for reads as a broken app.
            api = network.apiFor(savedServer)
            viewModelScope.launch {
                val status = runCatching { network.apiFor(savedServer).authStatus() }.getOrNull()
                _state.value = AuthUiState(
                    step = AuthStep.Login(users = status?.users, serverUrl = savedServer),
                    error = if (tokenStore.wasReset) {
                        "This device's secure storage was reset, which signed you out — " +
                            "please sign in again."
                    } else {
                        null
                    },
                )
            }
        }
    }

    private fun offlinePlaceholderUser(username: String?): UserDto = UserDto(
        id = "",
        username = username ?: "you",
        level = app.renzoshiori.client.data.model.UserLevel.USER,
        opdsPath = "",
        createdAt = "",
        isActive = true,
        hasPassword = true,
    )

    /**
     * Back to the Connect step by choice (wrong server, different server).
     * Credentials are NOT cleared: reconnecting to the same address keeps the
     * session, and connecting elsewhere replaces it through the normal flow.
     */
    fun changeServer() {
        _state.value = AuthUiState(step = AuthStep.Connect)
    }

    /**
     * Find the server at [rawAddress].
     *
     * No silent downgrade: this used to retry plain http:// whenever https
     * failed and save whichever answered, so anyone able to break TLS on the
     * path got the password and session in the clear. Now an address typed
     * with a scheme is used exactly as typed, a certificate failure is
     * reported rather than worked around, and a bare address that only answers
     * over http is OFFERED ([AuthUiState.insecureOffer]) for the user to
     * accept with a warning — LAN servers by IP rarely have a certificate.
     */
    fun connect(rawAddress: String) {
        val trimmed = rawAddress.trim().trimEnd('/')
        if (trimmed.isEmpty()) return
        _state.value = _state.value.copy(loading = true, error = null, insecureOffer = null)
        viewModelScope.launch {
            val explicit = trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            val first = if (explicit) trimmed else "https://$trimmed"
            val probe = probeServer(first)
            if (probe.getOrNull() == true) {
                acceptServer(first)
                return@launch
            }
            if (isCertificateFailure(probe.exceptionOrNull())) {
                _state.value = _state.value.copy(loading = false, error = UNTRUSTED_CERT)
                return@launch
            }
            if (!explicit) {
                val plain = "http://$trimmed"
                if (probeServer(plain).getOrNull() == true) {
                    _state.value = _state.value.copy(loading = false, insecureOffer = plain)
                    return@launch
                }
            }
            _state.value = _state.value.copy(loading = false, error = "Couldn't find a Renzo Shiori server at that address.")
        }
    }

    /** The user accepted [AuthUiState.insecureOffer] after the warning. */
    fun acceptInsecure() {
        val url = _state.value.insecureOffer ?: return
        _state.value = _state.value.copy(loading = true, error = null, insecureOffer = null)
        viewModelScope.launch { acceptServer(url) }
    }

    fun declineInsecure() {
        _state.value = _state.value.copy(insecureOffer = null)
    }

    /** Success = a known Renzo Shiori product answered; failure keeps the cause. */
    private suspend fun probeServer(candidate: String): Result<Boolean> =
        runCatching { network.apiFor(candidate).systemInfo().product.lowercase() in KNOWN_PRODUCTS }

    private suspend fun acceptServer(candidate: String) {
        tokenStore.serverUrl = candidate
        api = network.apiFor(candidate)
        proceedPastConnect(candidate)
    }

    private suspend fun proceedPastConnect(serverUrl: String) {
        val status = runCatching { api!!.authStatus() }.getOrNull()
        if (status == null) {
            _state.value = _state.value.copy(loading = false, error = "Connected, but couldn't read server status.")
            return
        }
        _state.value = AuthUiState(step = AuthStep.Login(users = status.users, serverUrl = serverUrl))
    }

    fun login(username: String, password: String, rememberMe: Boolean) {
        val currentApi = api ?: return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching {
                currentApi.login(
                    app.renzoshiori.client.data.model.LoginRequestDto(username, password, rememberMe),
                )
            }.onSuccess { resp ->
                tokenStore.accessToken = resp.token
                // Mirrors the web page's REMEMBERED_USER_KEY handling: the name
                // is remembered only while the box is ticked.
                tokenStore.lastUsername = if (rememberMe) username else null
                _passwordFlow.value = PasswordFlowState()
                _state.value = AuthUiState(step = AuthStep.SignedIn(resp.user))
            }.onFailure { e ->
                // Surface the server's own words — "Invalid credentials",
                // "User has no password set…", or the rate limiter's
                // "Too many failed attempts. Try again in about N minutes."
                _state.value = _state.value.copy(
                    loading = false,
                    error = e.serverErrorMessage("Login failed — check your username and password."),
                )
            }
        }
    }

    /**
     * TV pairing: the code was approved on another device and the server has
     * handed back exactly what a rememberMe login returns.
     *
     * Deliberately the SAME landing as [login] — the session model does not
     * change because a television was involved, so everything downstream is
     * unaware. The refresh cookie arrives via Set-Cookie on the pairing
     * client's response, which has no cookie jar, so the screen hands it over
     * here; it is what keeps the TV signed in for the full remember-me window
     * rather than 24 hours.
     */
    fun acceptPairedSession(token: String, user: UserDto, username: String?, refreshCookie: String? = null) {
        tokenStore.accessToken = token
        if (refreshCookie != null) tokenStore.refreshCookie = refreshCookie
        tokenStore.lastUsername = username ?: user.username
        _passwordFlow.value = PasswordFlowState()
        _state.value = AuthUiState(step = AuthStep.SignedIn(user))
    }

    /**
     * No-password profile pick, only valid when the server has auth disabled.
     * POST /api/auth/select-user answers with a bare UserDto and issues no JWT
     * (see [AuthExtraApi]) — the profile is carried by the `X-Renzo-User`
     * header from then on, so nothing is written to the token slot here.
     */
    fun selectUser(username: String) {
        val extra = authExtra() ?: return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching {
                extra.selectUserProfile(app.renzoshiori.client.data.model.SelectUserRequestDto(username))
            }.onSuccess { user ->
                tokenStore.lastUsername = username
                _state.value = AuthUiState(step = AuthStep.SignedIn(user))
            }.onFailure { e ->
                _state.value = _state.value.copy(
                    loading = false,
                    error = e.serverErrorMessage("Couldn't sign in as $username."),
                )
            }
        }
    }

    // ── Public password flows (web: /auth/forgot-password, /auth/reset-password,
    //    /auth/set-password) ───────────────────────────────────────────────

    /** Clears any leftover pending/error/submitted state when a flow is left. */
    fun clearPasswordFlow() {
        _passwordFlow.value = PasswordFlowState()
    }

    /** POST /api/auth/forgot-password — always the same generic confirmation. */
    fun forgotPassword(email: String) {
        val extra = authExtra() ?: run {
            _passwordFlow.value = PasswordFlowState(error = "Not connected to a server.")
            return
        }
        _passwordFlow.value = _passwordFlow.value.copy(pending = true, error = null)
        viewModelScope.launch {
            runCatching { extra.forgotPassword(ForgotPasswordRequestDto(email.trim())) }
                .onSuccess { _passwordFlow.value = PasswordFlowState(emailSubmitted = true) }
                .onFailure { e ->
                    _passwordFlow.value = PasswordFlowState(
                        error = e.serverErrorMessage("Something went wrong. Try again."),
                    )
                }
        }
    }

    /** POST /api/auth/reset-password — token identifies the account, no username. */
    fun resetPassword(token: String, newPassword: String) {
        val extra = authExtra() ?: run {
            _passwordFlow.value = PasswordFlowState(error = "Not connected to a server.")
            return
        }
        _passwordFlow.value = _passwordFlow.value.copy(pending = true, error = null)
        viewModelScope.launch {
            runCatching { extra.resetPassword(ResetPasswordRequestDto(token.trim(), newPassword)) }
                .onSuccess { _passwordFlow.value = PasswordFlowState(resetDone = true) }
                .onFailure { e ->
                    _passwordFlow.value = PasswordFlowState(
                        error = e.serverErrorMessage("Invalid or expired reset link. Request a new one."),
                    )
                }
        }
    }

    /**
     * POST /api/auth/set-password — the invite flow. Returns a real session, so
     * this signs the user straight in, exactly like the web page's
     * setAuthFromToken(...) + router.push('/library').
     */
    fun setPassword(username: String, token: String, password: String) {
        val extra = authExtra() ?: run {
            _passwordFlow.value = PasswordFlowState(error = "Not connected to a server.")
            return
        }
        _passwordFlow.value = _passwordFlow.value.copy(pending = true, error = null)
        viewModelScope.launch {
            runCatching {
                extra.setPassword(SetPasswordRequestDto(username.trim(), token.trim(), password))
            }.onSuccess { resp ->
                tokenStore.accessToken = resp.token
                tokenStore.lastUsername = resp.user.username
                _passwordFlow.value = PasswordFlowState()
                _state.value = AuthUiState(step = AuthStep.SignedIn(resp.user))
            }.onFailure { e ->
                _passwordFlow.value = PasswordFlowState(
                    error = e.serverErrorMessage("Failed to set password"),
                )
            }
        }
    }

    /**
     * Sign out. POST /api/auth/logout first so the server revokes the refresh
     * token (a client-only clear used to leave it valid in the DB), then drop
     * the local token. The server address is kept, so this lands back on the
     * Login/profile step — the web's logout() goes to /login or /user-select,
     * never back to "which server?".
     */
    fun logout() {
        val serverUrl = tokenStore.serverUrl
        val currentApi = api
        viewModelScope.launch {
            runCatching { currentApi?.logout() }
            tokenStore.clearSession()
            app.renzoshiori.client.ShioriRuntime.app.offline.setOwner(null)
            _passwordFlow.value = PasswordFlowState()
            if (serverUrl == null) {
                _state.value = AuthUiState(step = AuthStep.Connect)
            } else {
                val status = runCatching { network.apiFor(serverUrl).authStatus() }.getOrNull()
                _state.value = AuthUiState(
                    step = AuthStep.Login(users = status?.users, serverUrl = serverUrl),
                )
            }
        }
    }

    /**
     * "Change server" from inside the signed-in app: revoke + clear the
     * session like [logout], but land on Connect ("which server?") instead of
     * this server's Login step.
     */
    fun switchServer() {
        val currentApi = api
        viewModelScope.launch {
            runCatching { currentApi?.logout() }
            tokenStore.clearSession()
            app.renzoshiori.client.ShioriRuntime.app.offline.setOwner(null)
            _passwordFlow.value = PasswordFlowState()
            _state.value = AuthUiState(step = AuthStep.Connect)
        }
    }

    companion object {
        fun factory() = viewModelFactory {
            initializer { AuthViewModel() }
        }
    }
}
