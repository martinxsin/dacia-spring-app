package cz.daciaspring.app.data.api

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class KamereonClientTest {

    private lateinit var server: MockWebServer
    private lateinit var logStore: DiagnosticLogStore
    private lateinit var client: KamereonClient
    private lateinit var auth: KamereonAuthContext

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        logStore = DiagnosticLogStore()
        client = KamereonClient(logStore)
        auth = KamereonAuthContext(
            rootUrl = server.url("").toString().trimEnd('/'),
            apiKey = "test-kam-key",
            country = "CZ",
            gigyaJwt = "test-jwt"
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `XBG2VE startCharging uses KCM ev settings GET then POST with programs disabled`() = runTest {
        val currentSettings = """
            {
              "lastSettingsUpdateTimestamp": "2025-04-24T12:17:12.247Z",
              "delegatedActivated": false,
              "chargeModeRq": "SCHEDULED",
              "programs": [
                {
                  "programActivationStatus": true,
                  "programType": "CHARGE_AND_PRECONDITIONING",
                  "programDepartureTime": "06:30"
                }
              ]
            }
        """.trimIndent()
        server.enqueue(MockResponse().setBody(currentSettings))
        server.enqueue(MockResponse().setBody("""{"chargeModeRq": "ALWAYS", "programs": []}"""))

        client.startCharging(auth, "acc-1", "UU1SPRING123", "XBG2VE")

        val getReq = server.takeRequest()
        assertEquals("GET", getReq.method)
        assertTrue(getReq.path!!.contains("/kcm/v1/vehicles/UU1SPRING123/ev/settings"))
        assertEquals("CZ", getReq.requestUrl?.queryParameter("country"))
        assertEquals("test-kam-key", getReq.getHeader("apikey"))
        assertEquals("test-jwt", getReq.getHeader("x-gigya-id_token"))

        val postReq = server.takeRequest()
        assertEquals("POST", postReq.method)
        assertTrue(postReq.path!!.contains("/kcm/v1/vehicles/UU1SPRING123/ev/settings"))
        val postedJson = Json.parseToJsonElement(postReq.body.readUtf8()).jsonObject
        val firstProgram = postedJson["programs"]!!.jsonArray[0].jsonObject
        assertFalse(firstProgram["programActivationStatus"]!!.jsonPrimitive.boolean)
        assertEquals("06:30", firstProgram["programDepartureTime"]!!.jsonPrimitive.content)
    }

    @Test
    fun `soc levels uses flat JSON payload and parses flat response`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"lastEnergyUpdateTimestamp": "2025-04-18T06:51:09Z", "socMin": 20, "socTarget": 80}"""
            )
        )
        val levels = client.getSocLevels(auth, "acc-1", "UU1SPRING123")
        assertEquals(20, levels.socMin)
        assertEquals(80, levels.socTarget)

        server.enqueue(MockResponse().setBody("""{"commandId": "cmd-1", "status": "CREATED"}"""))
        client.setSocLevels(auth, "acc-1", "UU1SPRING123", socMin = 20, socTarget = 90)

        server.takeRequest() // skip GET
        val postReq = server.takeRequest()
        assertTrue(postReq.path!!.contains("/kcm/v1/vehicles/UU1SPRING123/ev/soc-levels"))
        val body = Json.parseToJsonElement(postReq.body.readUtf8()).jsonObject
        assertEquals(20, body["socMin"]!!.jsonPrimitive.content.toInt())
        assertEquals(90, body["socTarget"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `stopHvac sends stop on XBG2VE and cancel on legacy X102VE`() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":{"type":"HvacStart"}}"""))
        client.stopHvac(auth, "acc-1", "UU1SPRING123", "XBG2VE")

        val xbg2Req = server.takeRequest()
        val xbg2Body = Json.parseToJsonElement(xbg2Req.body.readUtf8()).jsonObject
        val xbg2Action = xbg2Body["data"]!!.jsonObject["attributes"]!!.jsonObject["action"]!!.jsonPrimitive.content
        assertEquals("stop", xbg2Action)

        server.enqueue(MockResponse().setBody("""{"data":{"type":"HvacStart"}}"""))
        client.stopHvac(auth, "acc-1", "VF1ZOE123", "X102VE")

        val zoeReq = server.takeRequest()
        val zoeBody = Json.parseToJsonElement(zoeReq.body.readUtf8()).jsonObject
        val zoeAction = zoeBody["data"]!!.jsonObject["attributes"]!!.jsonObject["action"]!!.jsonPrimitive.content
        assertEquals("cancel", zoeAction)
    }

    @Test
    fun `triggerHornOrLights posts HornLights action with requested target`() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":{"type":"HornLights"}}"""))
        client.triggerHornOrLights(auth, "acc-1", "UU1SPRING123", "lights")

        val req = server.takeRequest()
        assertTrue(req.path!!.contains("/actions/horn-lights"))
        val attrs = Json.parseToJsonElement(req.body.readUtf8()).jsonObject["data"]!!.jsonObject["attributes"]!!.jsonObject
        assertEquals("start", attrs["action"]!!.jsonPrimitive.content)
        assertEquals("lights", attrs["target"]!!.jsonPrimitive.content)
    }

    @Test
    fun `GET retries on transient HTTP 503 and recovers`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"errors":[{"errorCode":"err.tech.500","errorMessage":"upstream"}]}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"data":{"type":"Car","attributes":{"batteryLevel":77,"batteryAutonomy":184,"plugStatus":1,"chargingStatus":1.0,"chargingInstantaneousPower":6.6,"chargingRemainingTime":45}}}"""
            )
        )

        val battery = client.getBatteryStatus(auth, "acc-1", "UU1SPRING123")
        assertEquals(77, battery?.batteryLevel)
        assertEquals(184, battery?.batteryAutonomy)
        assertEquals(6.6, battery?.chargingInstantaneousPower ?: 0.0, 0.01)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `unauthorized Kamereon error maps to AuthExpiredException`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(401).setBody(
                """{"errors":[{"errorCode":"err.func.wired.unauthorized","errorMessage":"Unauthorized"}]}"""
            )
        )
        var expired = false
        try {
            client.getCockpit(auth, "acc-1", "UU1SPRING123")
        } catch (_: AuthExpiredException) {
            expired = true
        }
        assertTrue(expired)
    }
}
