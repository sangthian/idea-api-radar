package io.github.lixidong.apiradar.plugin.util

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.github.lixidong.apiradar.plugin.model.HttpEvent
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把捕获到的请求导出为 Postman Collection v2.1。
 *
 * <p>只导出核心内容：method / URL / headers / 请求体。
 * 响应体默认不导出（体积小、Postman 导入更快）。
 *
 * <p>按 host 分文件夹；相对 URL（如 Apache HttpClient 4 采集到的 `/path`）
 * 会用请求头里的 Host 拼成绝对地址，拼不出来则归到 `unknown-host`。
 */
object PostmanCollectionExporter {

    private const val SCHEMA = "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"

    private val gson = GsonBuilder()
        .setPrettyPrinting()
        .disableHtmlEscaping()
        .create()

    private val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    /** 这些头由 Postman 自己生成，导入时保留反而会冲突。 */
    private val SKIP_HEADERS = setOf(
        "host", "content-length", "connection", "transfer-encoding"
    )

    fun toCollection(events: List<HttpEvent>, name: String = defaultName(events.size)): String {
        val root = JsonObject()
        root.add("info", JsonObject().apply {
            addProperty("name", name)
            addProperty("description", "Exported by API Radar - ${events.size} request(s)")
            addProperty("schema", SCHEMA)
        })

        // 按 host 分组，保持捕获顺序
        val folders = LinkedHashMap<String, JsonArray>()
        for (event in events) {
            val parsed = parseUrl(event)
            folders.getOrPut(parsed.folder) { JsonArray() }.add(toItem(event, parsed))
        }

        val items = JsonArray()
        for ((host, array) in folders) {
            items.add(JsonObject().apply {
                addProperty("name", host)
                add("item", array)
            })
        }
        root.add("item", items)
        return gson.toJson(root)
    }

    private fun defaultName(count: Int): String =
        "API Radar ${timestamp.format(Date())} (${count})"

    private fun toItem(event: HttpEvent, parsed: ParsedUrl): JsonObject {
        val method = event.method?.uppercase() ?: "GET"

        val request = JsonObject().apply {
            addProperty("method", method)
            add("header", toHeaders(event))
            add("url", toUrl(parsed, event.url ?: ""))
            toBody(event)?.let { add("body", it) }
        }

        return JsonObject().apply {
            addProperty("name", "$method ${parsed.path.ifEmpty { "/" }}")
            add("request", request)
            addProperty(
                "description",
                buildString {
                    append("source=").append(event.source ?: "unknown")
                    append(", status=").append(event.responseCode)
                    append(", duration=").append(event.duration).append("ms")
                }
            )
        }
    }

    private fun toHeaders(event: HttpEvent): JsonArray {
        val array = JsonArray()
        for ((key, value) in event.requestHeaders) {
            if (key.lowercase(Locale.ROOT) in SKIP_HEADERS) continue
            array.add(JsonObject().apply {
                addProperty("key", key)
                addProperty("value", value)
                addProperty("type", "text")
            })
        }
        return array
    }

    private fun toUrl(parsed: ParsedUrl, originalRaw: String): JsonObject {
        val url = JsonObject()
        url.addProperty("raw", parsed.absoluteUrl.takeIf { it.isNotBlank() } ?: originalRaw)
        parsed.protocol?.let { url.addProperty("protocol", it) }
        if (parsed.host.isNotBlank()) {
            val hostArray = JsonArray()
            parsed.host.split('.').filter { it.isNotEmpty() }.forEach { hostArray.add(it) }
            if (hostArray.size() > 0) url.add("host", hostArray)
        }
        if (parsed.port > 0) url.addProperty("port", parsed.port)
        val pathArray = JsonArray()
        parsed.path.split('/').filter { it.isNotEmpty() }.forEach { pathArray.add(it) }
        url.add("path", pathArray)
        val queryArray = JsonArray()
        parsed.queryPairs().forEach { (k, v) ->
            queryArray.add(JsonObject().apply {
                addProperty("key", k)
                addProperty("value", v)
            })
        }
        url.add("query", queryArray)
        return url
    }

    private fun toBody(event: HttpEvent): JsonObject? {
        val body = event.requestBody
        if (body.isNullOrEmpty()) return null
        return JsonObject().apply {
            addProperty("mode", "raw")
            addProperty("raw", body)
            add("options", JsonObject().apply {
                add("raw", JsonObject().apply {
                    addProperty("language", languageOf(event.requestHeaders))
                })
            })
        }
    }

    private fun languageOf(headers: Map<String, String>): String {
        val contentType = headers.entries.firstOrNull {
            it.key.equals("Content-Type", ignoreCase = true)
        }?.value?.lowercase(Locale.ROOT) ?: return "text"
        return when {
            "json" in contentType -> "json"
            "xml" in contentType -> "xml"
            "html" in contentType -> "html"
            "javascript" in contentType -> "javascript"
            else -> "text"
        }
    }

    private fun parseUrl(event: HttpEvent): ParsedUrl {
        val raw = event.url.orEmpty()
        val hostHeader = event.requestHeaders.entries.firstOrNull {
            it.key.equals("Host", ignoreCase = true)
        }?.value

        val candidate = when {
            raw.startsWith("http://") || raw.startsWith("https://") -> raw
            raw.startsWith("//") -> "http:$raw"
            hostHeader != null -> "http://$hostHeader$raw"
            else -> raw
        }

        return try {
            val uri = URI(candidate)
            val host = uri.host.orEmpty()
            ParsedUrl(
                absoluteUrl = candidate,
                protocol = uri.scheme,
                host = host,
                port = uri.port,
                path = uri.path.orEmpty(),
                rawQuery = uri.rawQuery.orEmpty(),
                folder = if (host.isBlank()) {
                    "unknown-host"
                } else if (uri.port > 0) {
                    "$host:${uri.port}"
                } else {
                    host
                }
            )
        } catch (_: Exception) {
            ParsedUrl("", null, "", -1, "", "", "unknown-host")
        }
    }

    private data class ParsedUrl(
        val absoluteUrl: String,
        val protocol: String?,
        val host: String,
        val port: Int,
        val path: String,
        val rawQuery: String,
        val folder: String,
    ) {
        fun queryPairs(): List<Pair<String, String>> {
            if (rawQuery.isBlank()) return emptyList()
            return rawQuery.split('&').filter { it.isNotEmpty() }.map { pair ->
                val idx = pair.indexOf('=')
                if (idx < 0) pair to "" else pair.substring(0, idx) to pair.substring(idx + 1)
            }
        }
    }
}
