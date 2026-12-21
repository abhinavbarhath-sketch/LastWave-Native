package com.lastwave.app.ui.player.obsidian

import com.lastwave.app.playback.PlayableTrack
import com.lastwave.app.util.ArtistHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class CreditChip(
    val name: String,
    val role: String,
    val searchable: Boolean = true,
)

data class CreditsResult(
    val chips: List<CreditChip>,
    val sourceLabel: String,
)

/**
 * Resolves `Who Made This?` credits from track metadata (artists, featured/producer
 * tags, album) and optionally enriches with MusicBrainz recording credits when online.
 */
object CreditsBrowserEngine {

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    private val prodRegex = Regex("""(?i)\b(?:prod\.?|produced by)\s+([^)\]]+)""")
    private val featRegex = Regex("""(?i)\b(?:feat\.?|ft\.?|with)\s+([^)\]]+)""")

    suspend fun loadCredits(track: PlayableTrack?): CreditsResult {
        if (track == null) return CreditsResult(emptyList(), "No track")

        val chips = linkedMapOf<String, CreditChip>()
        fun addChip(name: String, role: String, searchable: Boolean = true) {
            val clean = name.trim().trimEnd(',', '&')
            if (clean.isBlank()) return
            val key = "${clean.lowercase()}|${role.lowercase()}"
            if (!chips.containsKey(key)) {
                chips[key] = CreditChip(clean, role, searchable)
            }
        }

        val artists = ArtistHelper.splitArtists(track.artist)
        artists.forEachIndexed { idx, art ->
            addChip(art, if (idx == 0) "Main Artist" else "Featured Artist")
        }

        featRegex.findAll(track.title).forEach { match ->
            ArtistHelper.splitArtists(match.groupValues[1]).forEach { feat ->
                addChip(feat, "Featured Artist")
            }
        }

        prodRegex.findAll(track.title).forEach { match ->
            ArtistHelper.splitArtists(match.groupValues[1]).forEach { prod ->
                addChip(prod, "Producer")
            }
        }

        track.album?.takeIf { it.isNotBlank() }?.let { album ->
            addChip(album, "Album", searchable = false)
        }

        val enriched = fetchMusicBrainzCredits(track.title, artists.firstOrNull().orEmpty())
        enriched.forEach { addChip(it.name, it.role, it.searchable) }

        val source = if (enriched.isNotEmpty()) "Track Metadata + MusicBrainz" else "Track Metadata"
        return CreditsResult(chips.values.toList(), source)
    }

    private suspend fun fetchMusicBrainzCredits(title: String, artist: String): List<CreditChip> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanTitle = title.replace(Regex("""\([^)]*\)"""), "").trim()
                val query = URLEncoder.encode("recording:\"$cleanTitle\" AND artist:\"$artist\"", "UTF-8")
                val req = Request.Builder()
                    .url("https://musicbrainz.org/ws/2/recording/?query=$query&limit=1&fmt=json")
                    .header("User-Agent", "LastWave/5.5 (https://github.com/lastwave)")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList()
                    val body = resp.body?.string().orEmpty()
                    val root = JSONObject(body)
                    val recordings = root.optJSONArray("recordings") ?: return@runCatching emptyList()
                    if (recordings.length() == 0) return@runCatching emptyList()
                    val rec = recordings.getJSONObject(0)
                    val out = mutableListOf<CreditChip>()

                    val releases = rec.optJSONArray("releases")
                    if (releases != null && releases.length() > 0) {
                        val rel = releases.getJSONObject(0)
                        val relTitle = rel.optString("title").takeIf { it.isNotBlank() }
                        val date = rel.optString("date").takeIf { it.length >= 4 }?.take(4)
                        if (relTitle != null && date != null) {
                            out.add(CreditChip("$relTitle ($date)", "Release", searchable = false))
                        }
                    }

                    val tags = rec.optJSONArray("tags")
                    if (tags != null) {
                        for (i in 0 until minOf(2, tags.length())) {
                            val tagName = tags.getJSONObject(i).optString("name")
                            if (tagName.isNotBlank()) {
                                out.add(
                                    CreditChip(
                                        tagName.replaceFirstChar { it.uppercase() },
                                        "Style",
                                        searchable = false,
                                    ),
                                )
                            }
                        }
                    }
                    out
                }
            }.getOrDefault(emptyList())
        }
}
