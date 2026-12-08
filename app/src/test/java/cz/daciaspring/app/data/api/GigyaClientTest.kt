package cz.daciaspring.app.data.api

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class GigyaClientTest {

    private lateinit var server: MockWebServer
    private lateinit var logStore: DiagnosticLogStore
    private lateinit var client: GigyaClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        logStore = DiagnosticLogStore()
        client = GigyaClient(logStore)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `full 2FA flow captures device cookies and finalizes with tempDevice false`() = runTest {
        val baseUrl = server.url("").toString().trimEnd('/')

        // 1. Login requires 2FA (403101)
        server.enqueue(
            MockResponse().setBody(
                """{"errorCode": 403101, "errorDetails": "Pending TFA", "regToken": "reg-abc-123"}"""
            )
        )
        // 2. webSdkBootstrap sets gmid and ucid cookies
        server.enqueue(
            MockResponse()
                .addHeader("Set-Cookie", "gmid=gmid-val-1; Path=/; HttpOnly")
                .addHeader("Set-Cookie", "ucid=ucid-val-2; Path=/; Secure")
                .setBody("{}")
        )
        // 3. initTFA
        server.enqueue(MockResponse().setBody("""{"errorCode": 0, "gigyaAssertion": "ga-111"}"""))
        // 4. getEmails
        server.enqueue(
            MockResponse().setBody(
                """{"errorCode": 0, "emails": [{"id": "em-1", "obfuscated": "m***@example.cz"}]}"""
            )
        )
        // 5. sendVerificationCode
        server.enqueue(MockResponse().setBody("""{"errorCode": 0, "phvToken": "phv-222"}"""))
        // 6. wrong code first (400006)
        server.enqueue(MockResponse().setBody("""{"errorCode": 400006, "errorDetails": "Invalid code"}"""))
        // 7. right code
        server.enqueue(MockResponse().setBody("""{"errorCode": 0, "providerAssertion": "pa-333"}"""))
        // 8. finalizeTFA
        server.enqueue(MockResponse().setBody("""{"errorCode": 0}"""))
        // 9. replay login with cookies -> returns login_token
        server.enqueue(
            MockResponse().setBody(
                """{"errorCode": 0, "sessionInfo": {"cookieValue": "login-tok-xyz"}}"""
            )
        )

        val tfaEx = try {
            client.login(baseUrl, "api-k", "user@example.cz", "secret")
            null
        } catch (e: PendingTwoFactorException) {
            e
        }
        assertEquals("reg-abc-123", tfaEx?.regToken)

        val deviceIds = client.getDeviceIds(baseUrl, "api-k")
        assertEquals("gmid-val-1", deviceIds.gmid)
        assertEquals("ucid-val-2", deviceIds.ucid)

        val assertion = client.initTfa(baseUrl, "api-k", "reg-abc-123", deviceIds)
        assertEquals("ga-111", assertion)

        val emails = client.getTfaEmails(baseUrl, "api-k", assertion, deviceIds)
        assertEquals(1, emails.size)
        assertEquals("m***@example.cz", emails.first().obfuscated)

        val phv = client.sendTfaEmailCode(baseUrl, "api-k", assertion, "em-1", "cs", deviceIds)
        assertEquals("phv-222", phv)

        var invalidCaught = false
        try {
            client.completeTfaEmailVerification(baseUrl, "api-k", assertion, phv, "000000", deviceIds)
        } catch (_: InvalidVerificationCodeException) {
            invalidCaught = true
        }
        assertTrue(invalidCaught)

        val providerAssertion = client.completeTfaEmailVerification(baseUrl, "api-k", assertion, phv, "123456", deviceIds)
        assertEquals("pa-333", providerAssertion)

        client.finalizeTfa(
            rootUrl = baseUrl,
            apiKey = "api-k",
            gigyaAssertion = assertion,
            providerAssertion = providerAssertion,
            regToken = "reg-abc-123",
            rememberDevice = true,
            deviceIds = deviceIds
        )

        val loginToken = client.login(baseUrl, "api-k", "user@example.cz", "secret", deviceIds)
        assertEquals("login-tok-xyz", loginToken)

        // Verify recorded HTTP requests
        repeat(7) { server.takeRequest() } // skip to finalizeTFA
        val finalizeReq = server.takeRequest()
        assertEquals("false", finalizeReq.requestUrl?.queryParameter("tempDevice"))
        assertTrue(finalizeReq.getHeader("Cookie")?.contains("gmid=gmid-val-1") == true)
        assertTrue(finalizeReq.getHeader("Cookie")?.contains("ucid=ucid-val-2") == true)

        val replayLoginReq = server.takeRequest()
        assertTrue(replayLoginReq.getHeader("Cookie")?.contains("gmid=gmid-val-1") == true)
    }

    @Test
    fun `getJwt decodes exp claim and throws AuthExpiredException on 403005`() = runTest {
        val baseUrl = server.url("").toString().trimEnd('/')
        val header = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"RS256"}""".toByteArray())
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":1893456000}""".toByteArray())
        val fakeJwt = "$header.$payload.sig"

        server.enqueue(MockResponse().setBody("""{"errorCode": 0, "id_token": "$fakeJwt"}"""))
        val res = client.getJwt(baseUrl, "api-k", "tok")
        assertEquals(fakeJwt, res.idToken)
        assertEquals(1893456000L, res.expiresAtEpochSec)

        server.enqueue(MockResponse().setBody("""{"errorCode": 403005, "errorDetails": "Token expired"}"""))
        var expired = false
        try {
            client.getJwt(baseUrl, "api-k", "tok")
        } catch (_: AuthExpiredException) {
            expired = true
        }
        assertTrue(expired)
    }

    @Test
    fun `Gigya lockout error 403048 throws RateLimitException and trips guard`() = runTest {
        val guard = RateLimitGuard()
        val guardedClient = GigyaClient(logStore, rateLimitGuard = guard)
        val baseUrl = server.url("").toString().trimEnd('/')

        server.enqueue(
            MockResponse().setBody(
                """{"errorCode": 403048, "errorDetails": "Rate limit exceeded - too many requests"}"""
            )
        )
        var rateLimited = false
        try {
            guardedClient.login(baseUrl, "api-k", "user@example.cz", "secret")
        } catch (_: RateLimitException) {
            rateLimited = true
        }
        assertTrue(rateLimited)
        assertTrue(guard.isBlocked())
    }
}
