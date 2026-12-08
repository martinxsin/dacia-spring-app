package cz.daciaspring.app.data.api

import cz.daciaspring.app.data.api.dto.ChargeState
import cz.daciaspring.app.data.api.dto.EvProgramDto
import cz.daciaspring.app.data.api.dto.EvProgramType
import cz.daciaspring.app.data.api.dto.EvSettingsDto
import cz.daciaspring.app.data.api.dto.PlugState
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
    fun `GET does not hammer server by retrying HTTP 503`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"errors":[{"errorCode":"err.tech.500","errorMessage":"upstream"}]}"""))

        var serverErrorCaught = false
        try {
            client.getBatteryStatus(auth, "acc-1", "UU1SPRING123")
        } catch (_: ServerApiException) {
            serverErrorCaught = true
        }
        assertTrue(serverErrorCaught)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `HTTP 429 overloaded throws RateLimitException and trips RateLimitGuard`() = runTest {
        val guard = RateLimitGuard()
        val guardedClient = KamereonClient(logStore, rateLimitGuard = guard)
        server.enqueue(
            MockResponse().setResponseCode(429).setBody(
                """{"errors":[{"errorCode":"err.func.wired.overloaded","errorMessage":"Too many requests"}]}"""
            )
        )
        var rateLimited = false
        try {
            guardedClient.getBatteryStatus(auth, "acc-1", "UU1SPRING123")
        } catch (_: RateLimitException) {
            rateLimited = true
        }
        assertTrue(rateLimited)
        assertTrue(guard.isBlocked())
        assertEquals(1, server.requestCount)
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

    @Test
    fun `saveEvSettings supports multiple charging schedules and preserves untouched vehicle fields`() = runTest {
        val originalJson = """
            {
              "lastSettingsUpdateTimestamp": "2025-12-30T17:03:18Z",
              "delegatedActivated": false,
              "chargeModeRq": "SCHEDULED",
              "chargeTimeStart": "01:55",
              "chargeDuration": 300,
              "preconditioningTemperature": 20.0,
              "preconditioningHeatedStrgWheel": true,
              "preconditioningHeatedRightSeat": false,
              "preconditioningHeatedLeftSeat": false,
              "programs": []
            }
        """.trimIndent()

        val updated = EvSettingsDto(
            chargeModeRq = "SCHEDULED",
            chargeTimeStart = "22:00",
            chargeDuration = 480,
            preconditioningTemperature = 21.0,
            programs = listOf(
                EvProgramDto(
                    programActivationStatus = true,
                    programType = EvProgramType.CHARGE.wireValue,
                    programDepartureTime = "06:30",
                    programActivationMonday = true,
                    programActivationTuesday = true,
                    programActivationWednesday = true,
                    programActivationThursday = true,
                    programActivationFriday = true,
                    programActivationSaturday = false,
                    programActivationSunday = false
                ),
                EvProgramDto(
                    programActivationStatus = true,
                    programType = EvProgramType.CHARGE_AND_PRECONDITIONING.wireValue,
                    programDepartureTime = "09:00",
                    programActivationMonday = false,
                    programActivationTuesday = false,
                    programActivationWednesday = false,
                    programActivationThursday = false,
                    programActivationFriday = false,
                    programActivationSaturday = true,
                    programActivationSunday = true
                )
            )
        )

        server.enqueue(MockResponse().setBody("""{"commandId":"cmd-ev-1","status":"CREATED"}"""))
        val (sentJson, _) = client.saveEvSettings(auth, "acc-1", "UU1SPRING123", originalJson, updated)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertTrue(req.path!!.contains("/kcm/v1/vehicles/UU1SPRING123/ev/settings"))

        val posted = Json.parseToJsonElement(sentJson).jsonObject
        assertEquals("22:00", posted["chargeTimeStart"]!!.jsonPrimitive.content)
        assertEquals(480, posted["chargeDuration"]!!.jsonPrimitive.content.toInt())
        // Untouched field preserved from original car JSON
        assertTrue(posted["preconditioningHeatedStrgWheel"]!!.jsonPrimitive.boolean)

        val parsedBack = client.parseEvSettings(sentJson)
        assertEquals(2, parsedBack.programs.size)
        assertEquals("06:30", parsedBack.programs[0].programDepartureTime)
        assertEquals("Po–Pá", parsedBack.programs[0].activeDaysSummaryCz())
        assertEquals("09:00", parsedBack.programs[1].programDepartureTime)
        assertEquals("Víkend", parsedBack.programs[1].activeDaysSummaryCz())
    }

    @Test
    fun `nested 409100 Ev Settings already in progress throws CommandInProgressException`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(409).setBody(
                """{"errors":[{"errorCode":"err.func.vcps.ev.post-settings.error","errorMessage":"{\"errors\":[{\"errorCode\":\"409100\",\"errorMessage\":\"Ev Settings already in progress\"}]}"}]}"""
            )
        )
        var busyCaught = false
        try {
            client.saveEvSettings(auth, "acc-1", "UU1SPRING123", null, EvSettingsDto())
        } catch (e: CommandInProgressException) {
            busyCaught = true
            assertTrue(e.userMessage.contains("předchozí požadavek"))
        }
        assertTrue(busyCaught)
    }

    @Test
    fun `Dacia Spring chargingStatus 0_4 displays idle instead of flap opened`() {
        val state = ChargeState.fromCode(0.4)
        assertEquals(ChargeState.ENERGY_FLAP_OPENED, state)
        assertEquals("Nenabíjí se", state!!.displayLabelCz("XBG2VE", PlugState.UNPLUGGED))
        assertEquals("Připojeno – nenabíjí se", state.displayLabelCz("XBG2VE", PlugState.PLUGGED))
        assertEquals("Otevřená krytka nabíjení", state.displayLabelCz("X102VE", PlugState.PLUGGED))
    }

    @Test
    fun `Dacia Spring models disable HVAC target temperature selector while Renault EVs keep it`() {
        assertFalse(EndpointRegistry.capabilitiesFor("XBG2VE").supportsHvacTargetTemperature)
        assertFalse(EndpointRegistry.capabilitiesFor("XBG1VE").supportsHvacTargetTemperature)
        assertFalse(EndpointRegistry.capabilitiesFor("XBG2DE").supportsHvacTargetTemperature)
        assertTrue(EndpointRegistry.capabilitiesFor("R5E1VE").supportsHvacTargetTemperature)
    }
}
