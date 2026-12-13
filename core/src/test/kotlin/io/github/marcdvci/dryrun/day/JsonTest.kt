package io.github.marcdvci.dryrun.day

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class JsonTest {
    @Test
    fun `objects, arrays, strings, numbers and literals are read`() {
        val v = Json.parse(""" { "a": [1, -2.5, 3e2], "b": "x\"y\\z\n", "c": true, "d": null, "e": {} } """)
        assertEquals(mapOf("a" to listOf(1.0, -2.5, 300.0), "b" to "x\"y\\z\n", "c" to true, "d" to null, "e" to emptyMap<String, Any?>()), v)
    }

    @Test
    fun `unicode escapes are decoded`() {
        assertEquals("café ✓", Json.parse("\"caf\\u00e9 \\u2713\""))
    }

    @Test
    fun `what is written reads back the same`() {
        val v = mapOf("trips" to listOf(mapOf("from" to "p1", "to" to "p2", "when" to "at \"night\"\n")), "n" to 3, "ok" to false, "none" to null)
        assertEquals(mapOf("trips" to listOf(mapOf("from" to "p1", "to" to "p2", "when" to "at \"night\"\n")), "n" to 3.0, "ok" to false, "none" to null), Json.parse(Json.write(v)))
    }

    @Test
    fun `control characters are escaped when written`() {
        assertEquals("\"a\\u0001b\\tc\"", Json.write("a\u0001b\tc"))
    }

    @ParameterizedTest(name = "{0} is refused")
    @ValueSource(strings = ["", "{", "[1,", "{\"a\" 1}", "{\"a\":1,}", "tru", "\"open", "1 2", "{a:1}", "\"\\q\"", "-"])
    fun `malformed JSON is refused`(text: String) {
        assertThrows<IllegalArgumentException> { Json.parse(text) }
    }
}
