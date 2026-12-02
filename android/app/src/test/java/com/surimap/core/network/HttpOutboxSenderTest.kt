package com.surimap.core.network

import com.surimap.core.database.OutboxEntity
import com.surimap.core.sync.SendResult
import com.surimap.testing.incidentIdFixture
import com.surimap.testing.operationIdFixture
import com.surimap.testing.opIdFixture
import com.surimap.testing.policePhoneIdFixture
import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.reflect.KClass

class HttpOutboxSenderTest {

    @Test
    fun sendMapsTwoHundredResponsesToAcked() = runBlocking {
        val sender = senderForStatus(201)

        assertEquals(SendResult.ACKED, sender.send(outboxRow()))
    }

    @Test
    fun sendMapsRetryableHttpStatusesToRetryableFailure() = runBlocking {
        val retryableStatuses = listOf(408, 429, 500, 503)

        retryableStatuses.forEach { statusCode ->
            val sender = senderForStatus(statusCode)
            assertEquals(SendResult.RETRYABLE_FAILURE, sender.send(outboxRow()))
        }
    }

    @Test
    fun sendMapsContractFourHundredsToFinalFailure() = runBlocking {
        val finalStatuses = listOf(400, 403, 409, 422)

        finalStatuses.forEach { statusCode ->
            val sender = senderForStatus(statusCode)
            assertEquals(SendResult.FINAL_FAILURE, sender.send(outboxRow()))
        }
    }

    @Test
    fun sendMapsPolicePhoneRequiredToRetryableFailureAndPreservesErrorCode() = runBlocking {
        val sender =
            HttpOutboxSender(
                apiClient =
                SuriMapApiClient(
                    baseUrl = "https://suri-map.example.com",
                    callFactory = StaticCallFactory(
                        response = response(400, """{"error":"police_phone_required"}""")
                    )
                )
            )

        assertEquals(SendResult.RETRYABLE_FAILURE, sender.send(outboxRow()))
        assertEquals("police_phone_required", sender.retryableFailureErrorCode())
    }

    @Test
    fun sendMapsUnauthorizedWithoutContractErrorToRetryableFailure() = runBlocking {
        val sender = senderForStatus(401)

        assertEquals(SendResult.RETRYABLE_FAILURE, sender.send(outboxRow()))
        assertEquals("http_401", sender.retryableFailureErrorCode())
    }

    @Test
    fun sendPreservesRetryAfterDelayForRetryableResponses() = runBlocking {
        val sender =
            HttpOutboxSender(
                apiClient =
                SuriMapApiClient(
                    baseUrl = "https://suri-map.example.com",
                    callFactory = StaticCallFactory(
                        response = response(429).newBuilder()
                            .header("Retry-After", "90")
                            .build()
                    )
                )
            )

        assertEquals(SendResult.RETRYABLE_FAILURE, sender.send(outboxRow()))
        assertEquals("http_429", sender.retryableFailureErrorCode())
        assertEquals(90_000L, sender.retryAfterDelayMs())
    }

    @Test
    fun sendMapsPolicePhoneAccessGuardFailuresToFinalFailure() = runBlocking {
        val failures =
            listOf(
                403 to "police_phone_not_registered",
                403 to "police_phone_not_assigned",
                403 to "channel_not_allowed",
                401 to "role_denied"
            )

        failures.forEach { (statusCode, errorCode) ->
            val sender =
                HttpOutboxSender(
                    apiClient =
                    SuriMapApiClient(
                        baseUrl = "https://suri-map.example.com",
                        callFactory = StaticCallFactory(
                            response = response(statusCode, """{"error":"$errorCode"}""")
                        )
                    )
                )

            assertEquals(SendResult.FINAL_FAILURE, sender.send(outboxRow()))
            assertEquals(errorCode, sender.finalFailureErrorCode())
        }
    }

    @Test
    fun sendPreservesServerErrorCodeForFinalFailureDiagnostics() = runBlocking {
        val sender =
            HttpOutboxSender(
                apiClient =
                SuriMapApiClient(
                    baseUrl = "https://suri-map.example.com",
                    callFactory = StaticCallFactory(
                        response = response(403, """{"error":"incident_access_denied"}""")
                    )
                )
            )

        assertEquals(SendResult.FINAL_FAILURE, sender.send(outboxRow()))
        assertEquals("incident_access_denied", sender.finalFailureErrorCode())
    }

    @Test
    fun sendMapsNetworkExceptionsToRetryableFailure() = runBlocking {
        val sender = HttpOutboxSender(
            apiClient = SuriMapApiClient(
                baseUrl = "https://suri-map.example.com",
                callFactory = StaticCallFactory(exception = java.io.IOException("offline"))
            )
        )

        assertEquals(SendResult.RETRYABLE_FAILURE, sender.send(outboxRow()))
    }

    @Test
    fun sendUsesOutboxRowHeadersAndPayload() = runBlocking {
        val callFactory = StaticCallFactory(response = response(200))
        val sender = HttpOutboxSender(
            apiClient = SuriMapApiClient(
                baseUrl = "https://suri-map.example.com",
                callFactory = callFactory
            ),
            accessTokenProvider = AccessTokenProvider { "token-1" }
        )

        sender.send(outboxRow())

        val request = callFactory.lastRequest!!
        assertEquals("POST", request.method)
        assertEquals("APP", request.header("X-Client-Channel"))
        assertEquals("Bearer token-1", request.header("Authorization"))
        assertNull(request.header("X-PolicePhone-Id"))
        assertEquals("idem-outbox-001", request.header("Idempotency-Key"))
        assertEquals("https://suri-map.example.com/api/search-paths/batch", request.url.toString())
    }

    @Test
    fun sendOmitsPolicePhoneHeaderForAccountRecordWritesAndKeepsRowContent() = runBlocking {
        val accountRecordWrites =
            listOf(
                "POST" to "/api/markers",
                "PATCH" to "/api/markers/marker-1",
                "DELETE" to "/api/markers/marker-1",
                "POST" to "/api/markers/marker-1/photos/upload-url",
                "POST" to "/api/markers/photos/upload-url",
                "POST" to "/api/markers/marker-1/photos/photo-1/attach",
                "POST" to "/api/search-paths",
                "PATCH" to "/api/search-paths/path-1",
                "POST" to "/api/search-paths/batch",
                "POST" to "/api/duty-shifts",
                "PATCH" to "/api/duty-shifts/shift-1",
                "POST" to "/api/handover-memos"
            )

        accountRecordWrites.forEach { (method, path) ->
            val request = sentRequest(method, path)

            assertNull("$method $path", request.header("X-PolicePhone-Id"))
            assertEquals("idem-outbox-001", request.header("Idempotency-Key"))
            val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            assertEquals("""{"points":[]}""", body)
        }
    }

    @Test
    fun sendKeepsPolicePhoneHeaderForInstallationReportsAndBoundaryAlerts() = runBlocking {
        listOf(
            "/api/incidents/incident-1/offline-package/installations",
            "/api/search-area-boundary-alerts"
        ).forEach { path ->
            assertEquals(
                policePhoneIdFixture("precinct-car-01"),
                sentRequest("POST", path).header("X-PolicePhone-Id")
            )
        }
    }

    @Test
    fun sendReportsHttpTimingForOutboxRequest() = runBlocking {
        var now = 1_000L
        var reportedRow: OutboxEntity? = null
        var reportedResponse: SuriMapApiResponse? = null
        val sender = HttpOutboxSender(
            apiClient = SuriMapApiClient(
                baseUrl = "https://suri-map.example.com",
                callFactory = StaticCallFactory(
                    response = response(201),
                    onExecute = { now = 1_450L }
                ),
                nowMillis = { now }
            ),
            timingReporter = { row, response ->
                reportedRow = row
                reportedResponse = response
            }
        )

        assertEquals(SendResult.ACKED, sender.send(outboxRow()))

        assertEquals("outbox-001", reportedRow?.outboxId)
        assertEquals(1_000L, reportedResponse?.requestStartedAtMillis)
        assertEquals(1_450L, reportedResponse?.responseReceivedAtMillis)
        assertEquals(201, reportedResponse?.statusCode)
    }
}

private fun senderForStatus(statusCode: Int): HttpOutboxSender {
    return HttpOutboxSender(
        apiClient = SuriMapApiClient(
            baseUrl = "https://suri-map.example.com",
            callFactory = StaticCallFactory(response = response(statusCode))
        )
    )
}

private suspend fun sentRequest(method: String, path: String): Request {
    val callFactory = StaticCallFactory(response = response(200))
    val sender = HttpOutboxSender(
        apiClient = SuriMapApiClient(
            baseUrl = "https://suri-map.example.com",
            callFactory = callFactory
        )
    )
    sender.send(outboxRow().copy(requestMethod = method, requestPath = path))
    return callFactory.lastRequest!!
}

private fun outboxRow(): OutboxEntity {
    return OutboxEntity(
        outboxId = "outbox-001",
        operationId = operationIdFixture("outbox-001"),
        incidentId = incidentIdFixture("precinct-first-001"),
        opId = opIdFixture("1"),
        policePhoneId = policePhoneIdFixture("precinct-car-01"),
        dependencyGroup = "PATH",
        parentOperationId = null,
        sequence = 1L,
        requestMethod = "POST",
        requestPath = "/api/search-paths/batch",
        payloadJson = """{"points":[]}""",
        requestBodyHash = "sha256:body",
        idempotencyKey = "idem-outbox-001",
        idempotencyStatus = "PENDING",
        localMirrorStatus = "PENDING_SEND",
        attemptCount = 0,
        firstAttemptAt = null,
        nextAttemptAt = null,
        clientRequestedAt = Instant.parse("2026-04-28T00:00:40Z").toEpochMilli(),
        clockOffsetMs = 0L,
        clockSyncedAt = Instant.parse("2026-04-28T00:00:35Z").toEpochMilli(),
        serverAckTs = null,
        incidentClosedAt = null,
        lastError = null
    )
}

private class StaticCallFactory(
    private val response: Response? = null,
    private val exception: java.io.IOException? = null,
    private val onExecute: () -> Unit = {}
) : Call.Factory {
    var lastRequest: Request? = null

    override fun newCall(request: Request): Call {
        lastRequest = request
        return StaticCall(request, response, exception, onExecute)
    }
}

private class StaticCall(
    private val request: Request,
    private val response: Response?,
    private val exception: java.io.IOException?,
    private val onExecute: () -> Unit
) : Call {
    override fun request(): Request = request

    override fun execute(): Response {
        onExecute()
        exception?.let { throw it }
        return response!!.newBuilder().request(request).build()
    }

    override fun enqueue(responseCallback: Callback) = error("async calls are not used")
    override fun cancel() = Unit
    override fun isExecuted(): Boolean = false
    override fun isCanceled(): Boolean = false
    override fun timeout(): Timeout = Timeout.NONE
    override fun <T : Any> tag(type: KClass<T>): T? = null
    override fun <T> tag(type: Class<out T>): T? = null
    override fun <T : Any> tag(type: KClass<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
    override fun <T : Any> tag(type: Class<T>, computeIfAbsent: () -> T): T = computeIfAbsent()
    override fun clone(): Call = StaticCall(request, response, exception, onExecute)
}

private fun response(statusCode: Int, body: String = """{"status":"ok"}"""): Response {
    return Response.Builder()
        .request(Request.Builder().url("https://suri-map.example.com/placeholder").build())
        .protocol(Protocol.HTTP_1_1)
        .code(statusCode)
        .message("test")
        .body(body.toResponseBody())
        .build()
}
