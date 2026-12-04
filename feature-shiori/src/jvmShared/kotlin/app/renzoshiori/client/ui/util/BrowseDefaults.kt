package app.renzoshiori.client.ui.util

import app.renzoshiori.client.data.model.preferencesUpdateBody
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull

/**
 * Saved default Browse filters (lib/utils/browse-defaults.ts): `browseDefaults`
 * in the per-user preferences blob, so web and Hub share them.
 */
data class BrowseDefaults(val sourceId: String?, val genres: List<String>, val excludeGenres: List<String>) {
    val isEmpty get() = sourceId == null && genres.isEmpty() && excludeGenres.isEmpty()

    companion object {
        private const val KEY = "browseDefaults"
        private val json = Json { ignoreUnknownKeys = true }

        /** readBrowseDefaults(): null when none (or an empty set) is saved. */
        fun parse(prefs: String?): BrowseDefaults? {
            val o = runCatching { json.parseToJsonElement(prefs ?: return null) as? JsonObject }.getOrNull()
                ?.get(KEY) as? JsonObject ?: return null
            fun strings(k: String) = (o[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            val d = BrowseDefaults(
                (o["sourceId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() },
                strings("genres"),
                strings("excludeGenres"),
            )
            return d.takeUnless { it.isEmpty }
        }

        /** saveBrowseDefaults(): only this key (the server merges it); an empty set removes it. */
        fun updateBody(d: BrowseDefaults): JsonObject = preferencesUpdateBody(
            buildJsonObject {
                put(
                    KEY,
                    if (d.isEmpty) JsonNull else buildJsonObject {
                        put("sourceId", d.sourceId?.let(::JsonPrimitive) ?: JsonNull)
                        put("genres", JsonArray(d.genres.map(::JsonPrimitive)))
                        put("excludeGenres", JsonArray(d.excludeGenres.map(::JsonPrimitive)))
                    },
                )
            }.toString(),
        )
    }
}
