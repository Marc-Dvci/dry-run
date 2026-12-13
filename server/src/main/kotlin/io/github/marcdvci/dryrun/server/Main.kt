package io.github.marcdvci.dryrun.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.marcdvci.dryrun.day.Json
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.Executors

/**
 * Runs the planner over HTTP.
 *
 * - `POST /day` with `{"words": "...", "places": [{"id": "...", "name": "..."}]}` answers `{"trips": [...]}`.
 * - `GET /health` answers `ok`.
 *
 * Settings come from the environment: `MODEL_API_KEY` (required), `MODEL` (default `qwen4-max`), `MODEL_URL` (an
 * OpenAI-compatible chat completions URL, default Alibaba Cloud Model Studio), `PORT` (default 8080), and
 * `PLANNER_OFF=1` to stop every call to the model.
 */
fun main() {
    val key = System.getenv("MODEL_API_KEY")?.takeIf { it.isNotBlank() } ?: error("MODEL_API_KEY is not set")
    val model = System.getenv("MODEL") ?: "qwen4-max"
    val url = System.getenv("MODEL_URL") ?: "https://dashscope-intl.aliyuncs.com/compatible-mode/v1/chat/completions"
    val planner = Planner(ask = Model(url, model, key)::ask, off = { System.getenv("PLANNER_OFF") == "1" })
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val server = HttpServer.create(InetSocketAddress(port), 0)
    server.createContext("/health") { it.send(Reply(200, "ok"), "text/plain") }
    server.createContext("/day") { exchange ->
        if (exchange.requestMethod != "POST") return@createContext exchange.send(Reply(405, Json.write(mapOf("error" to "Use POST."))))
        val body = exchange.requestBody.use { it.readNBytes(Planner.MOST_BYTES + 1) }.decodeToString()
        val address = exchange.requestHeaders.getFirst("X-Forwarded-For")?.substringBefore(',')?.trim() ?: exchange.remoteAddress.address.hostAddress
        exchange.send(runCatching { planner.day(body, address) }.getOrElse { Reply(500, Json.write(mapOf("error" to "The planner failed."))) })
    }
    server.executor = Executors.newFixedThreadPool(4)
    server.start()
    println("Planner listening on $port with $model")
}

private fun HttpExchange.send(reply: Reply, type: String = "application/json") {
    val bytes = reply.body.encodeToByteArray()
    responseHeaders.add("Content-Type", "$type; charset=utf-8")
    sendResponseHeaders(reply.status, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
}

/** One question to an OpenAI-compatible chat model, answered as JSON. */
class Model(private val url: String, private val model: String, private val key: String) {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

    fun ask(instructions: String, question: String): String? {
        val body =
            Json.write(
                mapOf(
                    "model" to model,
                    "messages" to listOf(mapOf("role" to "system", "content" to instructions), mapOf("role" to "user", "content" to question)),
                    "temperature" to 0.2,
                    "max_tokens" to 400,
                    "response_format" to mapOf("type" to "json_object"),
                    "enable_thinking" to false,
                )
            )
        val request =
            HttpRequest.newBuilder(URI(url))
                .timeout(Duration.ofSeconds(25))
                .header("Authorization", "Bearer $key")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build()
        val response = runCatching { http.send(request, HttpResponse.BodyHandlers.ofString()) }.getOrNull() ?: return null
        if (response.statusCode() != 200) {
            System.err.println("Model answered ${response.statusCode()}")
            return null
        }
        return content(response.body())
    }

    companion object {
        /** The text of the first choice of a chat completion. */
        fun content(completion: String): String? {
            val root = runCatching { Json.parse(completion) }.getOrNull() as? Map<*, *> ?: return null
            val first = (root["choices"] as? List<*>)?.firstOrNull() as? Map<*, *> ?: return null
            return (first["message"] as? Map<*, *>)?.get("content") as? String
        }
    }
}
