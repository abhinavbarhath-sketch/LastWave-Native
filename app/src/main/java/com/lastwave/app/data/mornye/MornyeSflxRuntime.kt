package com.lastwave.app.data.mornye

import android.content.SharedPreferences
import android.util.Base64
import android.util.Log
import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Callable
import org.mozilla.javascript.Context
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class MornyeSflxDownloadResult(
    val file: File,
    val sourceName: String,
    val qualityLabel: String = "",
    val bitDepth: Int = 0,
    val sampleRate: Double = 0.0,
    val failureReason: String? = null,
)

/**
 * Pure-Java Mozilla Rhino (1.8.0 ES6) host that executes Mornye `.sflx`
 * JavaScript extensions (`manifest.json` + `index.js`) inside LastWave.
 *
 * Uses interpreted mode (`optimizationLevel = -1`) so Dalvik/ART never attempts
 * JVM bytecode generation, and registers host APIs via [BaseFunction] so R8
 * shrinking cannot break JS-to-Kotlin method dispatch.
 */
class MornyeSflxRuntime(
    okHttpClient: OkHttpClient,
) {
    private val httpClient: OkHttpClient = okHttpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun resolveAndDownload(
        plugin: InstalledMornyePlugin,
        indexJs: String,
        storagePrefs: SharedPreferences,
        tempDir: File,
        title: String,
        artist: String,
        album: String?,
        durationMs: Long?,
        quality: String = "LOSSLESS",
        allowFallback: Boolean = false,
        settingsOverrides: Map<String, String> = emptyMap(),
        isCancelled: () -> Boolean = { false },
    ): MornyeSflxDownloadResult {
        val deadlineMs = System.currentTimeMillis() + RESOLVE_BUDGET_MS
        val cx = Context.enter()
        cx.optimizationLevel = -1
        cx.languageVersion = Context.VERSION_ES6
        try {
            val scope = cx.initStandardObjects()
            installHostGlobals(
                cx = cx,
                scope = scope,
                pluginId = plugin.id,
                storagePrefs = storagePrefs,
                deadlineMs = deadlineMs,
                isCancelled = isCancelled,
            )
            cx.evaluateString(scope, indexJs, "${plugin.id}/index.js", 1, null)

            val effectiveSettings = buildMap<String, String> {
                putAll(plugin.settingsValues)
                settingsOverrides.forEach { (k, v) ->
                    if (v.isNotBlank() && get(k).isNullOrBlank()) put(k, v)
                }
            }
            callIfExists(
                cx = cx,
                scope = scope,
                name = "initialize",
                args = arrayOf(mapToJs(cx, scope, effectiveSettings)),
            )

            try {
                if (isCancelled()) return failure(plugin, "Cancelled")
                val trackObj = buildMap<String, Any?> {
                    put("name", title)
                    put("artists", artist)
                    if (!album.isNullOrBlank()) put("album_name", album)
                    if (durationMs != null && durationMs > 0) put("duration_ms", durationMs)
                }
                val optionsMap = buildMap<String, Any?> {
                    if (durationMs != null && durationMs > 0) put("duration_ms", durationMs)
                    if (!album.isNullOrBlank()) put("album", album)
                    put("allowFallback", allowFallback)
                    put("allow_fallback", allowFallback)
                    put("track", trackObj)
                }
                val availRaw = callIfExists(
                    cx = cx,
                    scope = scope,
                    name = "checkAvailability",
                    args = arrayOf("", title, artist, mapToJs(cx, scope, optionsMap)),
                )
                val avail = jsToMap(availRaw)
                    ?: return failure(plugin, "Plugin did not return availability")
                if (avail["available"] != true) {
                    val reason = avail["reason"]?.toString()?.takeIf { it.isNotBlank() } ?: "Track unavailable"
                    Log.i(TAG, "[${plugin.id}] checkAvailability=false ($reason) for '$title' by '$artist'")
                    return failure(plugin, reason)
                }

                val trackId = firstNonBlank(avail["track_id"], avail["trackId"], avail["id"])
                    ?: return failure(plugin, "Plugin returned no track ID")

                if (isCancelled()) return failure(plugin, "Cancelled")

                tempDir.mkdirs()
                val provisionalFile = File(tempDir, "mornye_${plugin.id}_${System.currentTimeMillis()}.flac")
                val dlOptions = buildMap<String, Any?> {
                    putAll(optionsMap)
                    val prepared = avail["prepared_context"] ?: avail["preparedContext"]
                    if (prepared != null) {
                        put("prepared_context", prepared)
                        put("preparedContext", prepared)
                    }
                }
                val onProgress = jsFn { _, _, _ -> Undefined.instance }
                val dlRaw = callIfExists(
                    cx = cx,
                    scope = scope,
                    name = "download",
                    args = arrayOf(
                        trackId,
                        quality,
                        provisionalFile.absolutePath,
                        onProgress,
                        mapToJs(cx, scope, dlOptions),
                    ),
                )
                val dlResult = jsToMap(dlRaw)
                    ?: run {
                        provisionalFile.delete()
                        return failure(plugin, "Plugin returned no download result")
                    }
                if (dlResult["success"] != true) {
                    val err = firstNonBlank(dlResult["error_message"], dlResult["error"], dlResult["message"])
                        ?: "Plugin download failed"
                    Log.w(TAG, "[${plugin.id}] download failed: $err")
                    provisionalFile.delete()
                    return failure(plugin, err)
                }

                val outPath = firstNonBlank(
                    dlResult["file_path"],
                    dlResult["filePath"],
                    dlResult["path"],
                ) ?: provisionalFile.absolutePath
                val finalFile = File(outPath)
                if (!finalFile.isFile || finalFile.length() <= 0L) {
                    provisionalFile.delete()
                    return failure(plugin, "Plugin produced an empty file")
                }
                if (finalFile.absolutePath != provisionalFile.absolutePath) {
                    provisionalFile.delete()
                }

                val bitDepth = (dlResult["bit_depth"] as? Number)?.toInt()
                    ?: (dlResult["bitDepth"] as? Number)?.toInt()
                    ?: 0
                val sampleRate = (dlResult["sample_rate"] as? Number)?.toDouble()
                    ?: (dlResult["sampleRate"] as? Number)?.toDouble()
                    ?: 0.0
                val qualityLabel = firstNonBlank(dlResult["quality"], dlResult["format"]).orEmpty()

                return MornyeSflxDownloadResult(
                    file = finalFile,
                    sourceName = "Mornye plugin: ${plugin.displayName}",
                    qualityLabel = qualityLabel,
                    bitDepth = bitDepth,
                    sampleRate = sampleRate,
                )
            } finally {
                runCatching { callIfExists(cx, scope, "cleanup", emptyArray()) }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "[${plugin.id}] runtime error: ${e.message}", e)
            return failure(plugin, e.message ?: e.javaClass.simpleName)
        } finally {
            Context.exit()
        }
    }

    private fun failure(plugin: InstalledMornyePlugin, reason: String): MornyeSflxDownloadResult =
        MornyeSflxDownloadResult(
            file = File(""),
            sourceName = "Mornye plugin: ${plugin.displayName}",
            failureReason = reason,
        )

    private fun callIfExists(
        cx: Context,
        scope: Scriptable,
        name: String,
        args: Array<Any?>,
    ): Any? {
        val fn = ScriptableObject.getProperty(scope, name) as? Callable ?: return null
        return fn.call(cx, scope, scope, args)
    }

    private fun installHostGlobals(
        cx: Context,
        scope: Scriptable,
        pluginId: String,
        storagePrefs: SharedPreferences,
        deadlineMs: Long,
        isCancelled: () -> Boolean,
    ) {
        val logObj = NativeObject()
        fun logFn(level: Int) = jsFn { _, _, args ->
            val msg = args.joinToString(" ") { arg ->
                when (arg) {
                    null, Undefined.instance -> "null"
                    else -> Context.toString(arg)
                }
            }
            Log.println(level, "$TAG/$pluginId", msg)
            Undefined.instance
        }
        logObj.put("debug", logObj, logFn(Log.DEBUG))
        logObj.put("info", logObj, logFn(Log.INFO))
        logObj.put("warn", logObj, logFn(Log.WARN))
        logObj.put("error", logObj, logFn(Log.ERROR))
        ScriptableObject.putProperty(scope, "log", logObj)

        val storageObj = NativeObject()
        storageObj.put("get", storageObj, jsFn { _, _, args ->
            val key = args.firstOrNull()?.let { Context.toString(it) } ?: return@jsFn null
            storagePrefs.getString(key, null)
        })
        storageObj.put("set", storageObj, jsFn { _, _, args ->
            val key = args.getOrNull(0)?.let { Context.toString(it) } ?: return@jsFn false
            val value = args.getOrNull(1)?.takeUnless { it == Undefined.instance }?.let { Context.toString(it) }
            storagePrefs.edit().putString(key, value).apply()
            true
        })
        storageObj.put("remove", storageObj, jsFn { _, _, args ->
            val key = args.firstOrNull()?.let { Context.toString(it) } ?: return@jsFn false
            storagePrefs.edit().remove(key).apply()
            true
        })
        ScriptableObject.putProperty(scope, "storage", storageObj)

        val httpObj = NativeObject()
        httpObj.put("get", httpObj, jsFn { fnCx, fnScope, args ->
            val url = args.getOrNull(0)?.let { Context.toString(it) }.orEmpty()
            val headers = jsToStringMap(args.getOrNull(1))
            executeHttp(fnCx, fnScope, "GET", url, null, headers)
        })
        httpObj.put("post", httpObj, jsFn { fnCx, fnScope, args ->
            val url = args.getOrNull(0)?.let { Context.toString(it) }.orEmpty()
            val body = serializeBodyArg(args.getOrNull(1))
            val headers = jsToStringMap(args.getOrNull(2))
            executeHttp(fnCx, fnScope, "POST", url, body, headers)
        })
        httpObj.put("put", httpObj, jsFn { fnCx, fnScope, args ->
            val url = args.getOrNull(0)?.let { Context.toString(it) }.orEmpty()
            val body = serializeBodyArg(args.getOrNull(1))
            val headers = jsToStringMap(args.getOrNull(2))
            executeHttp(fnCx, fnScope, "PUT", url, body, headers)
        })
        httpObj.put("delete", httpObj, jsFn { fnCx, fnScope, args ->
            val url = args.getOrNull(0)?.let { Context.toString(it) }.orEmpty()
            val headers = jsToStringMap(args.getOrNull(1))
            executeHttp(fnCx, fnScope, "DELETE", url, null, headers)
        })
        httpObj.put("request", httpObj, jsFn { fnCx, fnScope, args ->
            val method = args.getOrNull(0)?.let { Context.toString(it) }?.uppercase(Locale.ROOT) ?: "GET"
            val url = args.getOrNull(1)?.let { Context.toString(it) }.orEmpty()
            val body = serializeBodyArg(args.getOrNull(2))
            val headers = jsToStringMap(args.getOrNull(3))
            executeHttp(fnCx, fnScope, method, url, body, headers)
        })
        ScriptableObject.putProperty(scope, "http", httpObj)

        val utilsObj = NativeObject()
        utilsObj.put("randomUserAgent", utilsObj, jsFn { _, _, _ -> DEFAULT_USER_AGENT })
        utilsObj.put("appUserAgent", utilsObj, jsFn { _, _, _ -> "LastWave/5.4.0 (Android)" })
        utilsObj.put("appVersion", utilsObj, jsFn { _, _, _ -> "5.4.0" })
        utilsObj.put("uuid", utilsObj, jsFn { _, _, _ -> UUID.randomUUID().toString() })
        utilsObj.put("sleep", utilsObj, jsFn { _, _, args ->
            val ms = (args.firstOrNull() as? Number)?.toLong()?.coerceIn(0L, 10_000L) ?: 0L
            if (isCancelled()) return@jsFn false
            try {
                Thread.sleep(ms)
                !isCancelled()
            } catch (_: InterruptedException) {
                false
            }
        })
        utilsObj.put("isDownloadCancelled", utilsObj, jsFn { _, _, _ -> isCancelled() })
        utilsObj.put("isRequestCancelled", utilsObj, jsFn { _, _, _ -> isCancelled() })
        utilsObj.put("getResolutionRemainingMs", utilsObj, jsFn { _, _, _ ->
            (deadlineMs - System.currentTimeMillis()).coerceAtLeast(0L)
        })
        utilsObj.put("base64Decode", utilsObj, jsFn { _, _, args ->
            val input = args.firstOrNull()?.let { Context.toString(it) }.orEmpty()
            runCatching {
                String(Base64.decode(input, Base64.DEFAULT), Charsets.UTF_8)
            }.getOrDefault("")
        })
        utilsObj.put("base64Encode", utilsObj, jsFn { _, _, args ->
            val input = args.firstOrNull()?.let { Context.toString(it) }.orEmpty()
            Base64.encodeToString(input.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        })
        utilsObj.put("sha256", utilsObj, jsFn { _, _, args ->
            val input = args.firstOrNull()?.let { Context.toString(it) }.orEmpty()
            digestHex("SHA-256", input)
        })
        utilsObj.put("md5", utilsObj, jsFn { _, _, args ->
            val input = args.firstOrNull()?.let { Context.toString(it) }.orEmpty()
            digestHex("MD5", input)
        })
        utilsObj.put("hmacSha256", utilsObj, jsFn { _, _, args ->
            val key = args.getOrNull(0)?.let { Context.toString(it) }.orEmpty()
            val message = args.getOrNull(1)?.let { Context.toString(it) }.orEmpty()
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            mac.doFinal(message.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        })
        ScriptableObject.putProperty(scope, "utils", utilsObj)

        val fileObj = NativeObject()
        fileObj.put("download", fileObj, jsFn { fnCx, fnScope, args ->
            val url = args.getOrNull(0)?.let { Context.toString(it) }.orEmpty()
            val outPath = args.getOrNull(1)?.let { Context.toString(it) }.orEmpty()
            val headers = jsToStringMap(args.getOrNull(2))
            downloadUrlToPath(fnCx, fnScope, url, outPath, headers, isCancelled)
        })
        fileObj.put("downloadSegments", fileObj, jsFn { fnCx, fnScope, args ->
            val urls = (jsToKotlin(args.getOrNull(0)) as? List<*>)
                ?.mapNotNull { it?.toString()?.takeIf(String::isNotBlank) }
                .orEmpty()
            val outPath = args.getOrNull(1)?.let { Context.toString(it) }.orEmpty()
            val headers = jsToStringMap(args.getOrNull(2))
            downloadSegmentsToPath(fnCx, fnScope, urls, outPath, headers, isCancelled)
        })
        fileObj.put("exists", fileObj, jsFn { _, _, args ->
            val path = args.firstOrNull()?.let { Context.toString(it) }.orEmpty()
            path.isNotBlank() && File(path).exists()
        })
        fileObj.put("delete", fileObj, jsFn { _, _, args ->
            val path = args.firstOrNull()?.let { Context.toString(it) }.orEmpty()
            path.isNotBlank() && File(path).delete()
        })
        fileObj.put("readText", fileObj, jsFn { _, _, args ->
            val path = args.firstOrNull()?.let { Context.toString(it) }.orEmpty()
            runCatching { File(path).readText(Charsets.UTF_8) }.getOrNull()
        })
        fileObj.put("writeText", fileObj, jsFn { _, _, args ->
            val path = args.getOrNull(0)?.let { Context.toString(it) }.orEmpty()
            val text = args.getOrNull(1)?.let { Context.toString(it) }.orEmpty()
            runCatching {
                File(path).apply { parentFile?.mkdirs() }.writeText(text, Charsets.UTF_8)
                true
            }.getOrDefault(false)
        })
        fileObj.put("readBytes", fileObj, jsFn { _, _, args ->
            val path = args.firstOrNull()?.let { Context.toString(it) }.orEmpty()
            runCatching {
                Base64.encodeToString(File(path).readBytes(), Base64.NO_WRAP)
            }.getOrNull()
        })
        fileObj.put("writeBytes", fileObj, jsFn { _, _, args ->
            val path = args.getOrNull(0)?.let { Context.toString(it) }.orEmpty()
            val b64 = args.getOrNull(1)?.let { Context.toString(it) }.orEmpty()
            runCatching {
                File(path).apply { parentFile?.mkdirs() }.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                true
            }.getOrDefault(false)
        })
        ScriptableObject.putProperty(scope, "file", fileObj)

        val ffmpegObj = NativeObject()
        ffmpegObj.put("convert", ffmpegObj, jsFn { fnCx, fnScope, _ ->
            mapToJs(fnCx, fnScope, mapOf("success" to false, "error" to "ffmpeg.convert not available"))
        })
        ScriptableObject.putProperty(scope, "ffmpeg", ffmpegObj)

        val authObj = NativeObject()
        authObj.put("tidal", authObj, jsFn { _, _, _ -> null })
        ScriptableObject.putProperty(scope, "auth", authObj)
    }

    private fun serializeBodyArg(arg: Any?): String? =
        arg?.takeUnless { it == Undefined.instance }?.let {
            when (it) {
                is String -> it
                else -> JSONObject(jsToMap(it) ?: emptyMap<String, Any?>()).toString()
            }
        }

    private fun executeHttp(
        cx: Context,
        scope: Scriptable,
        method: String,
        url: String,
        body: String?,
        headers: Map<String, String>,
    ): Scriptable {
        if (url.isBlank()) {
            return mapToJs(cx, scope, mapOf("statusCode" to 0, "status" to 0, "ok" to false, "body" to "", "error" to "Empty URL"))
        }
        return try {
            val builder = Request.Builder()
                .url(url)
                .headers(headers.toHeaders())
            if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                builder.header("User-Agent", DEFAULT_USER_AGENT)
            }
            when (method) {
                "POST", "PUT", "PATCH" -> {
                    val contentType = headers.entries
                        .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                        ?.value
                        ?: "application/json; charset=utf-8"
                    builder.method(method, (body ?: "").toRequestBody(contentType.toMediaTypeOrNull()))
                }
                else -> builder.method(method, null)
            }
            httpClient.newCall(builder.build()).execute().use { resp ->
                val respHeaders = mutableMapOf<String, String>()
                for (i in 0 until resp.headers.size) {
                    respHeaders[resp.headers.name(i).lowercase(Locale.ROOT)] = resp.headers.value(i)
                }
                val respBody = resp.body?.string().orEmpty()
                mapToJs(
                    cx,
                    scope,
                    mapOf(
                        "statusCode" to resp.code,
                        "status" to resp.code,
                        "ok" to resp.isSuccessful,
                        "body" to respBody,
                        "headers" to respHeaders,
                        "url" to resp.request.url.toString(),
                    ),
                )
            }
        } catch (e: Exception) {
            mapToJs(
                cx,
                scope,
                mapOf(
                    "statusCode" to 0,
                    "status" to 0,
                    "ok" to false,
                    "body" to "",
                    "error" to (e.message ?: e.javaClass.simpleName),
                ),
            )
        }
    }

    private fun downloadUrlToPath(
        cx: Context,
        scope: Scriptable,
        url: String,
        outPath: String,
        headers: Map<String, String>,
        isCancelled: () -> Boolean,
    ): Scriptable {
        if (url.isBlank() || outPath.isBlank()) {
            return mapToJs(cx, scope, mapOf("success" to false, "error" to "Invalid url or outputPath"))
        }
        val target = File(outPath).apply { parentFile?.mkdirs() }
        return try {
            val builder = Request.Builder().url(url).headers(headers.toHeaders())
            if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                builder.header("User-Agent", DEFAULT_USER_AGENT)
            }
            httpClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return mapToJs(cx, scope, mapOf("success" to false, "error" to "HTTP ${resp.code}"))
                }
                val body = resp.body ?: return mapToJs(cx, scope, mapOf("success" to false, "error" to "Empty body"))
                var total = 0L
                body.byteStream().use { input ->
                    FileOutputStream(target).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            if (isCancelled()) {
                                target.delete()
                                return mapToJs(cx, scope, mapOf("success" to false, "error" to "Cancelled"))
                            }
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            total += n
                        }
                    }
                }
                mapToJs(
                    cx,
                    scope,
                    mapOf(
                        "success" to true,
                        "filePath" to target.absolutePath,
                        "file_path" to target.absolutePath,
                        "bytesDownloaded" to total,
                        "contentType" to (resp.header("Content-Type") ?: ""),
                    ),
                )
            }
        } catch (e: Exception) {
            target.delete()
            mapToJs(cx, scope, mapOf("success" to false, "error" to (e.message ?: e.javaClass.simpleName)))
        }
    }

    private fun downloadSegmentsToPath(
        cx: Context,
        scope: Scriptable,
        urls: List<String>,
        outPath: String,
        headers: Map<String, String>,
        isCancelled: () -> Boolean,
    ): Scriptable {
        if (urls.isEmpty() || outPath.isBlank()) {
            return mapToJs(cx, scope, mapOf("success" to false, "error" to "No segments or outputPath"))
        }
        val target = File(outPath).apply { parentFile?.mkdirs() }
        return try {
            var total = 0L
            FileOutputStream(target).use { output ->
                val buf = ByteArray(16 * 1024)
                for (segUrl in urls) {
                    if (isCancelled()) {
                        target.delete()
                        return mapToJs(cx, scope, mapOf("success" to false, "error" to "Cancelled"))
                    }
                    val builder = Request.Builder().url(segUrl).headers(headers.toHeaders())
                    if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                        builder.header("User-Agent", DEFAULT_USER_AGENT)
                    }
                    httpClient.newCall(builder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) error("Segment HTTP ${resp.code}")
                        val body = resp.body ?: error("Empty segment body")
                        body.byteStream().use { input ->
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                total += n
                            }
                        }
                    }
                }
            }
            mapToJs(
                cx,
                scope,
                mapOf(
                    "success" to true,
                    "filePath" to target.absolutePath,
                    "file_path" to target.absolutePath,
                    "bytesDownloaded" to total,
                ),
            )
        } catch (e: Exception) {
            target.delete()
            mapToJs(cx, scope, mapOf("success" to false, "error" to (e.message ?: e.javaClass.simpleName)))
        }
    }

    private fun jsFn(
        block: (cx: Context, scope: Scriptable, args: Array<out Any?>) -> Any?,
    ): BaseFunction = object : BaseFunction() {
        override fun call(
            cx: Context,
            scope: Scriptable,
            thisObj: Scriptable,
            args: Array<out Any?>,
        ): Any? = block(cx, scope, args)
    }

    private fun mapToJs(cx: Context, scope: Scriptable, value: Any?): Scriptable {
        @Suppress("UNCHECKED_CAST")
        val map = value as? Map<String, Any?> ?: emptyMap()
        val obj = cx.newObject(scope)
        map.forEach { (k, v) ->
            obj.put(k, obj, kotlinToJs(cx, scope, v))
        }
        return obj
    }

    private fun kotlinToJs(cx: Context, scope: Scriptable, value: Any?): Any? = when (value) {
        null -> null
        is String, is Boolean, is Number -> value
        is Map<*, *> -> {
            val obj = cx.newObject(scope)
            value.forEach { (k, v) ->
                if (k != null) obj.put(k.toString(), obj, kotlinToJs(cx, scope, v))
            }
            obj
        }
        is Iterable<*> -> {
            val items = value.map { kotlinToJs(cx, scope, it) }.toTypedArray()
            cx.newArray(scope, items)
        }
        else -> value.toString()
    }

    @Suppress("UNCHECKED_CAST")
    private fun jsToMap(value: Any?): Map<String, Any?>? = jsToKotlin(value) as? Map<String, Any?>

    private fun jsToStringMap(value: Any?): Map<String, String> {
        val raw = jsToMap(value) ?: return emptyMap()
        return raw.entries.mapNotNull { (k, v) ->
            v?.takeUnless { it == Undefined.instance }?.toString()?.let { k to it }
        }.toMap()
    }

    private fun jsToKotlin(value: Any?): Any? = when (value) {
        null, Undefined.instance -> null
        is NativeArray -> buildList {
            for (i in 0 until value.length.toInt()) {
                add(jsToKotlin(value.get(i, value)))
            }
        }
        is NativeObject -> buildMap<String, Any?> {
            value.ids.forEach { id ->
                val key = id.toString()
                put(key, jsToKotlin(value.get(key, value)))
            }
        }
        is Scriptable -> buildMap<String, Any?> {
            value.ids.forEach { id ->
                val key = id.toString()
                put(key, jsToKotlin(ScriptableObject.getProperty(value, key)))
            }
        }
        else -> value
    }

    private fun firstNonBlank(vararg values: Any?): String? =
        values.firstNotNullOfOrNull { v ->
            v?.takeUnless { it == Undefined.instance }?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        }

    private fun digestHex(algorithm: String, input: String): String {
        val bytes = MessageDigest.getInstance(algorithm).digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "MornyeSflxRuntime"
        private const val RESOLVE_BUDGET_MS = 45_000L
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
