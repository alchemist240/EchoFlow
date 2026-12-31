package com.kshitijai.echoflow.data.api

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class EchoLogApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: EchoLogApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start(InetAddress.getLoopbackAddress(), 0)
        client = EchoLogApiClient(allowCleartextLocalhostForTests = true)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun twoStepAudioUploadSendsRawBinaryPutAndCompletesCapture() = runTest {
        val baseUrl = "http://127.0.0.1:${server.port}"
        val signedPath = "/storage/v1/object/upload/sign/bucket/u1/captures/2026-12-31/abc.m4a"
        val signedUrl = "$baseUrl$signedPath"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "storagePath": "u1/captures/2026-12-31/abc.m4a",
                      "token": "upload-tok",
                      "signedUrl": "$signedUrl",
                      "contentType": "audio/mp4"
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"captureId":"cap_99","title":"Dentist Visit","summary":"Floss twice daily"}""")
        )

        val tempAudio = File.createTempFile("echoflow_test_", ".m4a")
        val rawAudioBytes = byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70)
        tempAudio.writeBytes(rawAudioBytes)

        try {
            // Step 1: Request signed URL
            val step1 = client.requestAudioUploadUrl(
                baseUrl = baseUrl,
                bearerToken = "ef_live_testtoken123",
                requestPayload = AudioUploadUrlRequest(
                    entryDate = "2026-12-31",
                    mimeType = "audio/mp4",
                    fileSize = tempAudio.length()
                )
            )
            assertTrue(step1 is ApiResult.Success)
            val signed = (step1 as ApiResult.Success).data
            val req1 = server.takeRequest()
            assertEquals("POST", req1.method)
            assertEquals("/api/captures/audio-url", req1.path)
            assertEquals("Bearer ef_live_testtoken123", req1.getHeader("Authorization"))

            // Step 2: Raw binary PUT (NEVER multipart)
            val step2 = client.uploadAudioBytes(signed.signedUrl, tempAudio, signed.contentType)
            assertTrue(step2 is ApiResult.Success)
            val req2 = server.takeRequest()
            assertEquals("PUT", req2.method)
            assertEquals(signedPath, req2.path)
            assertTrue(req2.getHeader("Content-Type")!!.startsWith("audio/mp4"))
            assertFalse(req2.getHeader("Content-Type")!!.contains("multipart"))
            assertArrayEquals(rawAudioBytes, req2.body.readByteArray())

            // Step 3: Trigger transcription & summary
            val step3 = client.completeAudioCapture(
                baseUrl = baseUrl,
                bearerToken = "ef_live_testtoken123",
                requestPayload = AudioCaptureCompleteRequest(
                    entryDate = "2026-12-31",
                    storagePath = signed.storagePath,
                    durationSeconds = 45,
                    capturedAt = "2026-12-31T14:30:00+05:30",
                    deleteAudioImmediately = false
                )
            )
            assertTrue(step3 is ApiResult.Success)
            assertEquals("Dentist Visit", (step3 as ApiResult.Success).data.title)
            val req3 = server.takeRequest()
            assertEquals("POST", req3.method)
            assertEquals("/api/captures/audio", req3.path)
            assertEquals("Bearer ef_live_testtoken123", req3.getHeader("Authorization"))
        } finally {
            tempAudio.delete()
        }
    }

    @Test
    fun screenCaptureUploadAndErrorClassificationWorkCorrectly() = runTest {
        val baseUrl = "http://127.0.0.1:${server.port}"
        server.enqueue(MockResponse().setResponseCode(401).setBody("revoked"))
        server.enqueue(MockResponse().setResponseCode(503).setBody("upstream busy"))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"captureId":"scr_1","title":"Flight Details","summary":"IndiGo 6E-204"}""")
        )

        val payload = ScreenCaptureRequest(
            entryDate = "2026-12-31",
            capturedAt = "2026-12-31T14:32:00+05:30",
            localCaptureUuid = "cap_a1b2c3d4e5f6",
            sourceAppLabel = "Chrome",
            imageBase64 = "UklGRg==",
            thumbnailBase64 = "UklGRg==",
            extractedTextHint = "IndiGo 6E-204"
        )

        val authErr = client.uploadScreenCapture(baseUrl, "ef_live_bad", payload)
        assertTrue(authErr is ApiResult.AuthError)
        assertEquals(401, (authErr as ApiResult.AuthError).code)

        val retryErr = client.uploadScreenCapture(baseUrl, "ef_live_good", payload)
        assertTrue(retryErr is ApiResult.RetryableError)
        assertEquals(503, (retryErr as ApiResult.RetryableError).code)

        val ok = client.uploadScreenCapture(baseUrl, "ef_live_good", payload)
        assertTrue(ok is ApiResult.Success)
        assertEquals("Flight Details", (ok as ApiResult.Success).data.title)
    }

    @Test
    fun connectionTestInterprets400AsVerifiedAnd401AsRevoked() = runTest {
        val baseUrl = "http://127.0.0.1:${server.port}"
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"invalid fileSize"}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))

        val connected = client.testConnection(baseUrl, "ef_live_valid")
        assertTrue(connected is ConnectionTestResult.Connected)

        val failed = client.testConnection(baseUrl, "ef_live_revoked")
        assertTrue(failed is ConnectionTestResult.AuthFailed)
        assertEquals(401, (failed as ConnectionTestResult.AuthFailed).code)
    }

    @Test
    fun parsesEchoLogPairingQrPayloadAndFormatsLocalDateNotUtc() {
        val qr = """
            {
              "baseUrl": "https://echo-log-livid.vercel.app",
              "token": "ef_live_0123456789abcdef",
              "scopes": ["captures:audio", "captures:screen"],
              "deviceName": "OnePlus Nord 6"
            }
        """.trimIndent()
        val parsed = client.parsePairingQr(qr)
        assertNotNull(parsed)
        assertEquals("https://echo-log-livid.vercel.app", parsed!!.baseUrl)
        assertEquals("OnePlus Nord 6", parsed.deviceName)
        assertEquals(2, parsed.scopes.size)

        // 2026-12-31T20:00:00Z is already 2027-01-01 01:30 in Asia/Kolkata (+05:30)!
        val instant = Instant.parse("2026-12-31T20:00:00Z")
        val istClock = Clock.fixed(instant, ZoneId.of("Asia/Kolkata"))
        val provider = LocalDateProvider(istClock)
        assertEquals("2027-01-01", provider.todayLocalDate())
        assertEquals("2026-12-31", provider.localDateAtZone(ZoneId.of("UTC")))
    }

    @Test
    fun productionClientStrictlyRejectsCleartextHttpAndRedactsSecrets() = runTest {
        val prodClient = EchoLogApiClient() // allowCleartextLocalhostForTests = false

        val httpQr = """
            {
              "baseUrl": "http://attacker.example.com",
              "token": "ef_live_0123456789abcdef",
              "scopes": ["captures:audio"]
            }
        """.trimIndent()
        assertEquals(null, prodClient.parsePairingQr(httpQr))

        val connResult = prodClient.testConnection("http://echo-log-livid.vercel.app", "ef_live_0123456789abcdef")
        assertTrue(connResult is ConnectionTestResult.AuthFailed)

        val audioReqResult = prodClient.requestAudioUploadUrl(
            baseUrl = "http://echo-log-livid.vercel.app",
            bearerToken = "ef_live_0123456789abcdef",
            requestPayload = AudioUploadUrlRequest(entryDate = "2026-12-31", fileSize = 1024)
        )
        assertTrue(audioReqResult is ApiResult.ClientError)

        val redacted = CaptureValidators.redactSecrets(
            "Failed with Authorization: Bearer ef_live_secret1234567890 and token=xyz987"
        )
        assertFalse(redacted.contains("ef_live_secret1234567890"))
        assertFalse(redacted.contains("xyz987"))
        assertTrue(redacted.contains("[REDACTED]"))

        val sanitizedOcr = CaptureValidators.sanitizeOcrHint("Hello\u202E\u200B\u0000World")
        assertEquals("HelloWorld", sanitizedOcr)
    }
}
