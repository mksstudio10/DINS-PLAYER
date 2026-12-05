package com.dinsplayer.app.core.network

import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import android.net.Uri
import com.dinsplayer.app.data.models.Channel
import com.dinsplayer.app.data.models.Playlist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object XtreamParser {
    private const val TAG = "XtreamParser"
    private val client = FallbackDns.configure(
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .callTimeout(150, TimeUnit.SECONDS)
    ).build()

    data class XtreamCategory(val id: String, val name: String)

    suspend fun fetchChannels(
        playlist: Playlist,
        context: android.content.Context? = null,
        onProgress: suspend (String) -> Unit = {},
    ): List<Channel> = withContext(Dispatchers.IO) {
        val server = playlist.serverUrl.trim().trimEnd('/')
        val username = Uri.encode(playlist.username)
        val password = Uri.encode(playlist.password)
        val ua = playlist.userAgent?.takeIf { it.isNotBlank() && it != "EMPTY_UA" }
        val safeChannelUa = ua?.takeIf { !UserAgents.isPremium(it) } ?: ""
        
        // 1. Fetch categories
        onProgress("Mengambil daftar kategori Xtream...")
        val catMap = try {
            fetchCategories(server, username, password, ua)
                .associate { it.id to it.name }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not fetch categories: ${e.message}")
            emptyMap()
        }

        // 2. Fetch channels, streamed entry by entry so a 50k-channel panel never exists as one
        // String plus a full JSON tree in memory.
        onProgress("Mengambil daftar saluran Xtream...")
        val url = "$server/player_api.php?username=$username&password=$password&action=get_live_streams"
        val channels = mutableListOf<Channel>()
        val usedUa = streamLiveStreamsWithFallback(url, ua, onProgress = { count ->
            onProgress("Memparsing saluran... ($count saluran)")
        }, reset = { channels.clear() }) { entry ->
            val streamId = entry.id
            if (streamId > 0) {
                val ext = entry.ext.ifBlank { "ts" }
                channels.add(
                    Channel(
                        id = streamId.toLong(),
                        playlistId = playlist.id,
                        name = entry.name ?: "Channel $streamId",
                        url = "$server/live/$username/$password/$streamId.$ext",
                        logoUrl = entry.icon?.takeIf { it.isNotBlank() } ?: "",
                        groupTitle = catMap[entry.category] ?: "Umum",
                        userAgent = safeChannelUa
                    )
                )
            }
        }
        if (UserAgents.isPremium(usedUa)) {
            PlaylistProtection.markProtected(context, playlist)
        } else {
            PlaylistProtection.unmarkProtected(context, playlist)
        }
        channels
    }

    private class LiveStreamEntry {
        var id: Int = -1
        var name: String? = null
        var icon: String? = null
        var category: String = ""
        var ext: String = "ts"
    }

    private const val MAX_JSON_BYTES = 100_000_000L
    private const val MAX_CATEGORY_BYTES = 20_000_000L

    private fun JsonReader.nextStringOrNull(): String? = when (peek()) {
        JsonToken.NULL -> { nextNull(); null }
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        else -> { skipValue(); null }
    }

    private fun sanitizeHeaderUa(rawUa: String): String =
        rawUa.filter { !it.isISOControl() && it.code in 0x20..0x7E }.trim()

    private suspend fun executeCancellable(url: String, ua: String): okhttp3.Response {
        val reqBuilder = Request.Builder().url(url)
        val cleanUa = sanitizeHeaderUa(ua)
        if (cleanUa.isNotEmpty()) {
            reqBuilder.header("User-Agent", cleanUa)
        }
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(reqBuilder.build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onResponse(call: okhttp3.Call, resp: okhttp3.Response) {
                    continuation.resume(resp) { _, _, _ -> resp.close() }
                }
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    if (continuation.isCancelled) return
                    continuation.resumeWith(Result.failure(e))
                }
            })
        }
    }

    private fun throwIfAccountRejected(auth: Int, status: String) {
        if (auth == 0) {
            throw AccountRejectedException("Login Xtream ditolak. Periksa username dan password.")
        }
        if (status.equals("Disabled", ignoreCase = true) ||
            status.equals("Expired", ignoreCase = true)
        ) {
            throw AccountRejectedException("Akun Xtream $status. Hubungi penyedia layanan.")
        }
        if (status.equals("Banned", ignoreCase = true)) {
            throw AccountRejectedException("Akun Xtream diblokir oleh server.")
        }
    }

    /** Same agent walk as [fetchJsonArrayWithFallback], but each entry is handed to [accept]. */
    private suspend fun streamLiveStreamsWithFallback(
        url: String,
        preferredUa: String?,
        onProgress: suspend (Int) -> Unit,
        reset: () -> Unit,
        accept: (LiveStreamEntry) -> Unit,
    ): String {
        var last: Exception? = null
        for (ua in UserAgents.fetchChain(preferredUa)) {
            coroutineContext.ensureActive()
            // A failed attempt may already have delivered entries; start the next one clean.
            reset()
            try {
                streamLiveStreams(url, ua, onProgress, accept)
                return ua
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: AccountRejectedException) {
                throw e
            } catch (e: HttpRejectedException) {
                last = e
            } catch (e: InvalidResponseException) {
                last = e
            } catch (e: JSONException) {
                last = e
            } catch (e: java.io.IOException) {
                last = e
            }
        }
        throw last ?: Exception("Server tidak merespons")
    }

    private suspend fun streamLiveStreams(
        url: String,
        ua: String,
        onProgress: suspend (Int) -> Unit,
        accept: (LiveStreamEntry) -> Unit,
    ) {
        val response = executeCancellable(url, ua)
        response.use { resp ->
            if (!resp.isSuccessful) throw HttpRejectedException(resp.code)
            val body = resp.body ?: throw InvalidResponseException("Respons server kosong")
            JsonReader(
                java.io.InputStreamReader(LimitedInputStream(body.byteStream(), MAX_JSON_BYTES), Charsets.UTF_8)
            ).use { reader ->
                when (reader.peek()) {
                    JsonToken.BEGIN_ARRAY -> {
                        reader.beginArray()
                        var count = 0
                        while (reader.hasNext()) {
                            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                                reader.skipValue()
                                continue
                            }
                            val entry = LiveStreamEntry()
                            reader.beginObject()
                            while (reader.hasNext()) {
                                when (reader.nextName()) {
                                    "stream_id" -> entry.id = reader.nextStringOrNull()
                                        ?.toDoubleOrNull()?.toInt() ?: -1
                                    "name" -> entry.name = reader.nextStringOrNull()
                                    "stream_icon" -> entry.icon = reader.nextStringOrNull()
                                    "category_id" -> entry.category = reader.nextStringOrNull() ?: ""
                                    "container_extension" -> entry.ext = reader.nextStringOrNull() ?: "ts"
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                            accept(entry)
                            count++
                            if (count % 1000 == 0) {
                                onProgress(count)
                                kotlinx.coroutines.yield()
                            }
                        }
                        reader.endArray()
                    }
                    JsonToken.BEGIN_OBJECT -> {
                        // An object here is not "no channels": Xtream answers a bad login with
                        // {"user_info":{"auth":0}} and a dead account with status "Disabled".
                        var auth = 1
                        var status = ""
                        var topStatus = ""
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "user_info" -> if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                                    reader.beginObject()
                                    while (reader.hasNext()) {
                                        when (reader.nextName()) {
                                            "auth" -> auth = reader.nextStringOrNull()?.toDoubleOrNull()?.toInt() ?: 1
                                            "status" -> status = reader.nextStringOrNull() ?: ""
                                            else -> reader.skipValue()
                                        }
                                    }
                                    reader.endObject()
                                } else reader.skipValue()
                                "status" -> topStatus = reader.nextStringOrNull() ?: ""
                                else -> reader.skipValue()
                            }
                        }
                        throwIfAccountRejected(auth, status.ifBlank { topStatus })
                        // Genuinely empty result from a healthy panel.
                    }
                    else -> throw InvalidResponseException("Format JSON dari server tidak dikenali")
                }
            }
        }
    }

    private suspend fun fetchCategories(
        server: String,
        username: String,
        password: String,
        ua: String?
    ): List<XtreamCategory> {
        val url = "$server/player_api.php?username=$username&password=$password&action=get_live_categories"
        val (arr, _) = fetchJsonArrayWithFallback(url, ua)
        val list = mutableListOf<XtreamCategory>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(XtreamCategory(
                id = obj.optString("category_id", ""),
                name = obj.optString("category_name", "Lainnya")
            ))
        }
        return list
    }

    private class HttpRejectedException(code: Int) : Exception("HTTP $code: Server menolak request")
    private class InvalidResponseException(msg: String) : Exception(msg)
    private class AccountRejectedException(msg: String) : Exception(msg)

    /**
     * Walks the global, global 2 and premium agents. Only a rejected request, invalid/WAF
     * non-JSON payload, or a network failure moves to the next agent; a bad login or a disabled
     * account is a real answer from the panel and is thrown straight away.
     */
    private suspend fun fetchJsonArrayWithFallback(url: String, preferredUa: String?): Pair<JSONArray, String> {
        var last: Exception? = null
        for (ua in UserAgents.fetchChain(preferredUa)) {
            coroutineContext.ensureActive()
            try {
                return fetchJsonArray(url, ua) to ua
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: AccountRejectedException) {
                throw e
            } catch (e: HttpRejectedException) {
                last = e
            } catch (e: InvalidResponseException) {
                last = e
            } catch (e: JSONException) {
                last = e
            } catch (e: java.io.IOException) {
                last = e
            }
        }
        throw last ?: Exception("Server tidak merespons")
    }

    private suspend fun fetchJsonArray(url: String, ua: String): JSONArray {
        val response = executeCancellable(url, ua)
        if (!response.isSuccessful) {
            response.body?.close()
            throw HttpRejectedException(response.code)
        }
        val responseBody = response.use { resp ->
            val body = resp.body ?: throw InvalidResponseException("Respons server kosong")
            BoundedIo.readText(body, MAX_CATEGORY_BYTES)
        }
        if (responseBody.isBlank()) throw InvalidResponseException("Respons server kosong")
        val parsed = org.json.JSONTokener(responseBody).nextValue()
        if (parsed is JSONArray) return parsed
        if (parsed is JSONObject) {
            // An object here is not "no channels": Xtream answers a bad login with
            // {"user_info":{"auth":0}} and a dead account with status "Disabled".
            // Returning an empty list made that look like an empty playlist.
            val userInfo = parsed.optJSONObject("user_info")
            val auth = userInfo?.optInt("auth", 1) ?: 1
            val status = (userInfo?.optString("status", "") ?: "").ifBlank {
                parsed.optString("status", "")
            }
            throwIfAccountRejected(auth, status)
            // Genuinely empty result from a healthy panel.
            return JSONArray()
        }
        throw InvalidResponseException("Format JSON dari server tidak dikenali")
    }
}
