package app.renzoshiori.client.ui.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.buildJsonObject

/**
 * Account-wide "auto-buy paid chapters" switch (lib/utils/autobuy-prefs.ts):
 * `autoBuyPaidChapters` in the per-user preferences blob, read server-side by
 * UserPriorityPrefsExtensions.GetAutoBuyPaidChapters. A series can override it.
 * Writes round-trip the whole blob so no other key is lost.
 */
object AutoBuyPrefs {
    private const val KEY = "autoBuyPaidChapters"
    private val json = Json { ignoreUnknownKeys = true }

    private fun obj(prefs: String?): JsonObject? =
        if (prefs.isNullOrBlank()) null else runCatching { json.parseToJsonElement(prefs) as? JsonObject }.getOrNull()

    fun parse(prefs: String?): Boolean = (obj(prefs)?.get(KEY) as? JsonPrimitive)?.booleanOrNull ?: false

    fun merge(prefs: String?, enabled: Boolean): String = buildJsonObject {
        obj(prefs)?.forEach { (k, v) -> if (k != KEY) put(k, v) }
        put(KEY, JsonPrimitive(enabled))
    }.toString()

    /** Auto-buy's limits (autobuy-prefs.ts AUTO_BUY_LIMIT_DEFAULTS; the server's UserPriorityPrefsExtensions). */
    const val MAX_COINS = "autoBuyMaxCoins"
    const val MAX_PER_DAY = "autoBuyMaxPerDay"
    private val LIMIT_DEFAULTS = mapOf(MAX_COINS to 100, MAX_PER_DAY to 20)

    fun limit(prefs: String?, key: String): Int =
        (obj(prefs)?.get(key) as? JsonPrimitive)?.intOrNull?.takeIf { it > 0 } ?: LIMIT_DEFAULTS.getValue(key)

    fun mergeLimit(prefs: String?, key: String, value: Int): String = buildJsonObject {
        obj(prefs)?.forEach { (k, v) -> if (k != key) put(k, v) }
        put(key, JsonPrimitive(value))
    }.toString()
}
