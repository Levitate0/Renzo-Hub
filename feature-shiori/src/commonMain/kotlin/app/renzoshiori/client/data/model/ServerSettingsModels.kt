@file:OptIn(ExperimentalSerializationApi::class)

package app.renzoshiori.client.data.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * Instance-wide settings — RenzoBackend/Models/Dto/SettingsDto.cs (which
 * extends EditableSettingsDto). PUT /api/settings binds onto a FRESH DTO, so a
 * field left out of the body silently reverts to the C# property initializer
 * (e.g. `categorizedFolders` would snap back to true). The shared Retrofit Json
 * has `encodeDefaults = false`, which drops any property equal to its Kotlin
 * default — so every field here is nullable with a null default: after a GET
 * they are all non-null, therefore all re-encoded, and the round-trip is
 * lossless. Do NOT "simplify" these to non-null primitives.
 *
 * TimeSpans arrive/leave as "hh:mm:ss" strings; nsfwVisibility is the one
 * string enum ("AlwaysHide" | "HideByDefault" | "Show").
 */
@Serializable
data class ServerSettingsDto(
    val preferredLanguages: List<String>? = null,
    val mihonRepositories: List<String>? = null,
    val numberOfSimultaneousDownloads: Int? = null,
    val numberOfSimultaneousSearches: Int? = null,
    val chapterDownloadFailRetryTime: String? = null,
    val chapterDownloadFailRetries: Int? = null,
    val perTitleUpdateSchedule: String? = null,
    val perSourceUpdateSchedule: String? = null,
    val extensionsCheckForUpdateSchedule: String? = null,
    val categorizedFolders: Boolean? = null,
    val categories: List<String>? = null,
    val flareSolverrEnabled: Boolean? = null,
    val flareSolverrUrl: String? = null,
    val flareSolverrTimeout: String? = null,
    val flareSolverrSessionTtl: String? = null,
    val flareSolverrAsResponseFallback: Boolean? = null,
    val isWizardSetupComplete: Boolean? = null,
    val wizardSetupStepCompleted: Int? = null,
    val numberOfSimultaneousDownloadsPerProvider: Int? = null,
    val pagesInParallelPerChapter: Int? = null,
    val downloadMemoryBudgetMB: Int? = null,
    val maxRequestsPerHost: Int? = null,
    val socksProxyEnabled: Boolean? = null,
    val socksProxyVersion: Int? = null,
    val socksProxyHost: String? = null,
    val socksProxyPort: Int? = null,
    val socksProxyUsername: String? = null,
    /** Write-only: the server always answers "" and keeps the stored one when PUT blank. */
    val socksProxyPassword: String? = null,
    /** True when a SOCKS password is stored (read-only; ignored on PUT). */
    val socksProxyPasswordSet: Boolean? = null,
    val nsfwVisibility: String? = null,
    val releaseCadenceMultiplierYellow: Double? = null,
    val releaseCadenceMultiplierRed: Double? = null,
    val releaseCadenceDefaultDays: Int? = null,
    val providerErrorYellowHours: Int? = null,
    val providerErrorRedHours: Int? = null,
    val authenticationEnabled: Boolean? = null,
    val externalDomain: String? = null,
    val allowedOrigins: List<String>? = null,
    val sessionExpirationHours: Int? = null,
    val rememberMeExpirationDays: Int? = null,
    val smtpHost: String? = null,
    val smtpPort: Int? = null,
    val smtpUsername: String? = null,
    /** Write-only: the server always answers "" and keeps the stored one when PUT blank. */
    val smtpPassword: String? = null,
    /** True when an SMTP password is stored (read-only; ignored on PUT). */
    val smtpPasswordSet: Boolean? = null,
    val smtpUseSsl: Boolean? = null,
    val smtpFromAddress: String? = null,
    val downloadAllChapters: Boolean? = null,
    /** Queue new chapters automatically. Null (older servers) = on. */
    val autoDownloadNewChapters: Boolean? = null,
    /** Owner switch for re-downloading from a higher-priority source. Null (older servers) = on. */
    val redownloadFromTopSource: Boolean? = null,
    val replacePermanentCopies: Boolean? = null,
    val libraryScanIntervalHours: Int? = null,
    val storageFolder: String? = null,
    val importFolder: String? = null,
)

@Serializable
data class SettingsUpdateResponseDto(
    val message: String? = null,
    val setPasswordUrl: String? = null,
)

@Serializable
data class TestEmailRequestDto(
    @EncodeDefault val to: String = "",
)

@Serializable
data class TestEmailResponseDto(
    val success: Boolean = false,
    val message: String = "",
)

/** nsfwVisibility is serialized by name, not by ordinal. */
object NsfwVisibility {
    const val ALWAYS_HIDE = "AlwaysHide"
    const val HIDE_BY_DEFAULT = "HideByDefault"
    const val SHOW = "Show"
}

/**
 * One user's Content Preferences.
 *
 * Non-null on the way out — the server fills anything the user has not set
 * from its own defaults, so this is always the values actually in force for
 * them rather than a sparse patch the client has to reconcile.
 */
@Serializable
data class ContentPreferencesDto(
    val preferredLanguages: List<String> = emptyList(),
    /** One of the [NsfwVisibility] constants — serialized by name. */
    val nsfwVisibility: String = NsfwVisibility.HIDE_BY_DEFAULT,
    val downloadAllChapters: Boolean = false,
)
