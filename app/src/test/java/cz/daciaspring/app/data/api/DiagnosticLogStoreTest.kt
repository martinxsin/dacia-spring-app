package cz.daciaspring.app.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLogStoreTest {

    @Test
    fun `redacts passwords, tokens, JWTs, API keys, and cookies from logs`() {
        val store = DiagnosticLogStore()
        store.log(
            category = LogCategory.API,
            method = "POST",
            endpoint = "/accounts.tfa.initTFA?APIKey=SECRET_KEY&regToken=REG_999&gmid=GMID_1&ucid=UCID_2",
            statusCode = 200,
            durationMs = 120,
            requestBody = """{"password":"MySecretPassword!","login_token":"tok_abc"}""",
            responseBody = """{"id_token":"eyJhbGciOiJSUzI1NiJ9.eyJwZXJzb25JZCI6IjEyMyJ9.signature123456","socTarget":80}"""
        )

        val exported = store.exportAll()
        assertFalse(exported.contains("SECRET_KEY"))
        assertFalse(exported.contains("REG_999"))
        assertFalse(exported.contains("GMID_1"))
        assertFalse(exported.contains("UCID_2"))
        assertFalse(exported.contains("MySecretPassword!"))
        assertFalse(exported.contains("tok_abc"))
        assertFalse(exported.contains("signature123456"))
        assertTrue(exported.contains("***REDACTED***"))
        assertTrue(exported.contains("\"socTarget\":80"))
    }

    @Test
    fun `hourly request stats counts Kamereon, Auth, and Error entries excluding internal QUEUE events`() {
        val store = DiagnosticLogStore()
        store.log(LogCategory.API, "GET", "/battery-status", 200)
        store.log(LogCategory.COMMAND, "POST", "/soc-levels", 200)
        store.log(LogCategory.AUTH, "POST", "/accounts.getJWT", 200)
        store.log(LogCategory.ERROR, "GET", "/location", 500)
        store.log(LogCategory.COMMAND, "QUEUE", "UU1SPRING", message = "Waiting")

        val stats = store.getLastHourStats()
        assertEquals(4, stats.total)
        assertEquals(2, stats.kamereonCount)
        assertEquals(1, stats.authCount)
        assertEquals(1, stats.errorCount)
    }
}
