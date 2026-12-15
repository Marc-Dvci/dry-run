package io.github.marcdvci.dryrun.day

import io.github.marcdvci.dryrun.core.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Sends a day described in words, with the names of the places and furniture found, to the planner service. Returns its
 * answer, or null when there is no network, no service or no answer: the rehearsal then reads the words itself.
 */
class PlannerClient(private val url: String) {
    suspend fun ask(words: String, places: List<Place>, furniture: List<String>): String? =
        withContext(Dispatchers.IO) {
            if (url.isBlank()) return@withContext null
            runCatching {
                val body = DayPlan.request(words, places, furniture)
                val c = URL(url).openConnection() as HttpURLConnection
                try {
                    c.requestMethod = "POST"
                    c.connectTimeout = 5_000
                    c.readTimeout = 25_000
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body.encodeToByteArray()) }
                    if (c.responseCode != 200) null else c.inputStream.use { it.readBytes().decodeToString() }
                } finally {
                    c.disconnect()
                }
            }.getOrNull()
        }
}
