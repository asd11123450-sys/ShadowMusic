package com.shadow.music

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val durationSec: Int = 0,
    val coverUrl: String = "",
    val source: String = "",
    val host: String = "",
    val directUrl: String = "",
    val full: Boolean = true
)

object MusicRepository {

    private fun get(url: String, timeoutMs: Int = 10000): String? {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) ShadowMusic")
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun search(query: String): List<Track> {
        val result = mutableListOf<Track>()
        val seen = mutableSetOf<String>()
        val q = enc(query)

        // 1. JioSaavn (saavn.dev) — полные 320 kbps
        val rawJs = get("https://saavn.dev/api/search/songs?query=$q&limit=12")
        if (rawJs != null) {
            try {
                val root = JSONObject(rawJs)
                val data = root.optJSONObject("data")
                val arr = data?.optJSONArray("results")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val it = arr.getJSONObject(i)
                        val id = it.optString("id")
                        if (id.isEmpty() || seen.contains("js_$id")) continue
                        seen.add("js_$id")

                        val name = it.optString("name", "Unknown")
                        val primary = it.optJSONObject("artists")?.optJSONArray("primary")
                        val artist = if (primary != null && primary.length() > 0) {
                            primary.getJSONObject(0).optString("name", "Unknown")
                        } else "Unknown"

                        val dur = it.optInt("duration", 0)
                        val imgArr = it.optJSONArray("image")
                        val cover = if (imgArr != null && imgArr.length() > 0) {
                            imgArr.getJSONObject(imgArr.length() - 1).optString("url", "")
                        } else ""

                        val dlArr = it.optJSONArray("downloadUrl")
                        var direct = ""
                        if (dlArr != null) {
                            for (j in 0 until dlArr.length()) {
                                val dObj = dlArr.getJSONObject(j)
                                val quality = dObj.optString("quality")
                                if (quality.contains("320")) {
                                    direct = dObj.optString("url")
                                    break
                                }
                            }
                            if (direct.isEmpty() && dlArr.length() > 0) {
                                direct = dlArr.getJSONObject(0).optString("url")
                            }
                        }
                        if (direct.isNotEmpty()) {
                            result.add(
                                Track(
                                    id = "js_$id",
                                    title = name.take(55),
                                    artist = artist.take(45),
                                    durationSec = dur,
                                    coverUrl = cover,
                                    source = "jiosaavn",
                                    directUrl = direct
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        // 2. Invidious (YouTube) — полные
        if (result.size < 10) {
            val invs = listOf("https://inv.nadeko.net", "https://invidious.nerdvpn.de", "https://yewtu.be")
            for (inst in invs) {
                if (result.size >= 15) break
                val raw = get("$inst/api/v1/search?q=$q&type=video") ?: continue
                try {
                    val arr = org.json.JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val it = arr.getJSONObject(i)
                        val vid = it.optString("videoId")
                        if (vid.isEmpty() || seen.contains(vid)) continue
                        seen.add(vid)
                        result.add(
                            Track(
                                id = vid,
                                title = it.optString("title", "Unknown").take(55),
                                artist = it.optString("author", "Unknown").take(45),
                                durationSec = it.optInt("lengthSeconds", 0),
                                coverUrl = "https://i.ytimg.com/vi/$vid/mqdefault.jpg",
                                source = "inv",
                                host = inst
                            )
                        )
                    }
                } catch (_: Exception) {}
            }
        }

        // 3. Audius — полные треки
        if (result.size < 10) {
            val raw = get("https://discoveryprovider.audius.co/v1/tracks/search?query=$q&app_name=ShadowMusic&limit=10")
            if (raw != null) {
                try {
                    val arr = JSONObject(raw).optJSONArray("data")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val it = arr.getJSONObject(i)
                            val tid = it.optString("id")
                            if (tid.isEmpty() || seen.contains("au_$tid")) continue
                            seen.add("au_$tid")
                            val cover = it.optJSONObject("artwork")?.optString("150x150") ?: ""
                            val user = it.optJSONObject("user")?.optString("name", "Unknown") ?: "Unknown"
                            result.add(
                                Track(
                                    id = "au_$tid",
                                    title = it.optString("title", "Unknown").take(55),
                                    artist = user.take(45),
                                    durationSec = it.optInt("duration", 0),
                                    coverUrl = cover,
                                    source = "audius",
                                    directUrl = "https://discoveryprovider.audius.co/v1/tracks/$tid/stream?app_name=ShadowMusic"
                                )
                            )
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        return result
    }

    fun resolveStream(track: Track): String? {
        if (track.directUrl.isNotEmpty()) return track.directUrl

        if (track.source == "inv") {
            val hosts = listOf(track.host, "https://inv.nadeko.net", "https://invidious.nerdvpn.de", "https://yewtu.be")
            for (h in hosts) {
                if (h.isNotEmpty()) {
                    return "$h/latest_version?id=${track.id}&itag=140&local=true"
                }
            }
        }

        if (track.source == "jiosaavn") {
            val jsId = track.id.removePrefix("js_")
            val raw = get("https://saavn.dev/api/songs/$jsId") ?: return null
            try {
                val arr = JSONObject(raw).optJSONArray("data")
                if (arr != null && arr.length() > 0) {
                    val dl = arr.getJSONObject(0).optJSONArray("downloadUrl")
                    if (dl != null) {
                        for (i in 0 until dl.length()) {
                            val q = dl.getJSONObject(i).optString("quality")
                            if (q.contains("320")) return dl.getJSONObject(i).optString("url")
                        }
                        return dl.getJSONObject(0).optString("url")
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }
}
