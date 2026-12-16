package com.anistation.tv.auth

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class CompanionAuthServerSearchTest {

    @Test
    fun searchPageAndQueryEndpointWorkAndStopCleanly() = runBlocking {
        val receivedQueries = mutableListOf<String>()
        val server = CompanionAuthServer(
            onSearchQueryReceived = { query ->
                receivedQueries.add(query)
                Result.success(7)
            },
        )

        try {
            server.start()
            withTimeout(5_000L) {
                while (!server.state.value.isRunning || server.state.value.url.isBlank()) {
                    delay(20L)
                }
            }

            val baseUrl = server.state.value.url

            // 1. GET /search returns dedicated mobile search input HTML page
            val htmlConn = (URL("$baseUrl/search").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            assertEquals(200, htmlConn.responseCode)
            val html = htmlConn.inputStream.bufferedReader().use { it.readText() }
            assertTrue(html.contains("/search-query"))
            assertTrue(html.contains("Найти на ТВ"))

            // 2. POST /search-query with JSON executes search, updates state, keeps server alive
            val postConn = (URL("$baseUrl/search-query").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            postConn.outputStream.use { it.write("""{"query":"Фрирен"}""".toByteArray(Charsets.UTF_8)) }
            assertEquals(200, postConn.responseCode)
            val jsonResp = postConn.inputStream.bufferedReader().use { it.readText() }
            assertTrue(jsonResp.contains("\"ok\":true"))
            assertTrue(jsonResp.contains("\"count\":7"))
            assertEquals(listOf("Фрирен"), receivedQueries)
            assertEquals("Фрирен", server.state.value.lastSearchQuery)
            assertEquals(7, server.state.value.lastSearchCount)
            assertTrue(server.state.value.isRunning)

            // 3. Blank query returns 400 without invoking callback
            val emptyConn = (URL("$baseUrl/search-query").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            emptyConn.outputStream.use { it.write("query=   ".toByteArray(Charsets.UTF_8)) }
            assertEquals(400, emptyConn.responseCode)
            assertEquals(1, receivedQueries.size)
        } finally {
            server.stop()
        }

        assertFalse(server.state.value.isRunning)
        assertEquals("", server.state.value.url)
    }
}
