package com.fishingapp.backend.notifications

import com.fishingapp.backend.storage.NotificationDelivery
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.time.Instant
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class PushSendResult {
    SENT,
    INVALID_TOKEN,
    RETRY,
    FAILED,
    NOT_CONFIGURED,
}

interface PushGateway {
    val isConfigured: Boolean
    suspend fun send(delivery: NotificationDelivery): PushSendResult
}

class DisabledPushGateway : PushGateway {
    override val isConfigured = false
    override suspend fun send(delivery: NotificationDelivery) = PushSendResult.NOT_CONFIGURED
}

class FcmPushGateway(
    private val projectId: String,
    private val tokenProvider: GoogleServiceAccountTokenProvider,
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build(),
) : PushGateway {
    override val isConfigured = true

    override suspend fun send(delivery: NotificationDelivery): PushSendResult = withContext(Dispatchers.IO) {
        try {
            val request = HttpRequest.newBuilder(
                URI.create("https://fcm.googleapis.com/v1/projects/$projectId/messages:send"),
            )
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer ${tokenProvider.accessToken()}")
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(buildMessage(delivery)))
                .build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            when {
                response.statusCode() in 200..299 -> PushSendResult.SENT
                response.statusCode() == 404 || response.body().contains("UNREGISTERED") -> PushSendResult.INVALID_TOKEN
                response.statusCode() == 429 || response.statusCode() >= 500 -> PushSendResult.RETRY
                else -> PushSendResult.FAILED
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            PushSendResult.RETRY
        } catch (_: Exception) {
            PushSendResult.RETRY
        }
    }

    private fun buildMessage(delivery: NotificationDelivery): String {
        val event = delivery.event
        val measurement = event.measurement
        val value = event.valueCanonical.stripTrailingZeros().toPlainString()
        val threshold = event.thresholdCanonical.stripTrailingZeros().toPlainString()
        val direction = event.direction.name.lowercase()
        val observedTime = event.observedAt.toString()
        val measurementName = when (measurement) {
            com.fishingapp.domain.Measurement.DISCHARGE -> "flow"
            com.fishingapp.domain.Measurement.GAGE_HEIGHT -> "water level"
            com.fishingapp.domain.Measurement.WATER_TEMPERATURE -> "water temperature"
        }
        val body = "${delivery.stationName} · $measurementName: $value ${measurement.canonicalUnit}, $direction $threshold ${measurement.canonicalUnit} (observed $observedTime)."
        return buildJsonObject {
            put(
                "message",
                buildJsonObject {
                    put("token", delivery.pushToken)
                    put(
                        "notification",
                        buildJsonObject {
                            put("title", "FishingApp threshold crossed")
                            put("body", body)
                        },
                    )
                    put(
                        "data",
                        buildJsonObject {
                            put("eventId", event.id)
                            put("stationId", event.stationId)
                            put("stationName", delivery.stationName)
                            put("stateCode", delivery.stateCode)
                            put("measurement", event.measurement.name)
                            put("direction", direction)
                            put("value", value)
                            put("threshold", threshold)
                            put("unit", measurement.canonicalUnit)
                            put("observedAt", observedTime)
                        },
                    )
                },
            )
        }.toString()
    }

    companion object {
        fun fromEnvironment(environment: Map<String, String> = System.getenv()): PushGateway {
            val projectId = environment["FCM_PROJECT_ID"]?.takeIf(String::isNotBlank) ?: return DisabledPushGateway()
            require(projectId.matches(Regex("[a-z0-9-]{3,128}"))) { "FCM_PROJECT_ID is invalid" }
            val credentialsPath = environment["GOOGLE_APPLICATION_CREDENTIALS"]
                ?.takeIf(String::isNotBlank)
                ?: return DisabledPushGateway()
            val tokenProvider = GoogleServiceAccountTokenProvider.fromFile(File(credentialsPath))
            return FcmPushGateway(projectId, tokenProvider)
        }
    }
}

class GoogleServiceAccountTokenProvider private constructor(
    private val email: String,
    private val privateKey: java.security.PrivateKey,
    private val privateKeyId: String?,
    private val tokenUri: URI,
    private val client: HttpClient,
) {
    @Volatile
    private var cachedToken: String? = null
    @Volatile
    private var cachedUntilMillis = 0L

    fun accessToken(): String = synchronized(this) {
        if (cachedToken != null && System.currentTimeMillis() < cachedUntilMillis) return cachedToken!!
        val assertion = createAssertion()
        val form = "grant_type=${encode(JWT_BEARER_GRANT)}&assertion=${encode(assertion)}"
        val request = HttpRequest.newBuilder(tokenUri)
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form))
            .build()
        val response = try {
            client.send(request, HttpResponse.BodyHandlers.ofString())
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Could not obtain an FCM access token")
        }
        if (response.statusCode() !in 200..299) throw IOException("Could not obtain an FCM access token")
        val json = runCatching { JsonParser.parseString(response.body()).asJsonObject }
            .getOrElse { throw IOException("OAuth token response was invalid") }
        val token = json.get("access_token")?.takeUnless { it.isJsonNull }?.asString
            ?: throw IOException("OAuth token response omitted the access token")
        val expiresIn = json.get("expires_in")?.asLong?.coerceIn(60, 3_600) ?: 3_600L
        cachedToken = token
        cachedUntilMillis = System.currentTimeMillis() + (expiresIn - 60) * 1_000L
        token
    }

    private fun createAssertion(): String {
        val nowSeconds = Instant.now().epochSecond
        val header = buildJsonObject {
            put("alg", "RS256")
            put("typ", "JWT")
            privateKeyId?.let { put("kid", it) }
        }.toString()
        val payload = buildJsonObject {
            put("iss", email)
            put("scope", FCM_SCOPE)
            put("aud", tokenUri.toString())
            put("iat", nowSeconds)
            put("exp", nowSeconds + 3_600)
        }.toString()
        val unsigned = "${base64Url(header.toByteArray(UTF_8))}.${base64Url(payload.toByteArray(UTF_8))}"
        val signature = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(unsigned.toByteArray(UTF_8))
        }.sign()
        return "$unsigned.${base64Url(signature)}"
    }

    companion object {
        private const val FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging"
        private const val JWT_BEARER_GRANT = "urn:ietf:params:oauth:grant-type:jwt-bearer"

        fun fromFile(file: File): GoogleServiceAccountTokenProvider {
            require(file.isFile && file.canRead()) { "Service account file is not readable" }
            val json = runCatching { JsonParser.parseString(Files.readString(file.toPath())).asJsonObject }
                .getOrElse { throw IllegalArgumentException("Service account file is invalid") }
            require(json.get("type")?.asString == "service_account") { "Service account credentials are required" }
            val email = json.get("client_email")?.asString?.takeIf(String::isNotBlank)
                ?: throw IllegalArgumentException("Service account file omitted client_email")
            val privateKeyPem = json.get("private_key")?.asString
                ?: throw IllegalArgumentException("Service account file omitted private_key")
            val privateKey = parsePrivateKey(privateKeyPem)
            val tokenUri = URI.create(json.get("token_uri")?.asString ?: DEFAULT_TOKEN_URI)
            require(tokenUri.scheme == "https" && tokenUri.host == "oauth2.googleapis.com") {
                "Service account token endpoint is not trusted"
            }
            return GoogleServiceAccountTokenProvider(
                email = email,
                privateKey = privateKey,
                privateKeyId = json.get("private_key_id")?.asString,
                tokenUri = tokenUri,
                client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
            )
        }

        private fun parsePrivateKey(pem: String): java.security.PrivateKey {
            val encoded = pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .filterNot(Char::isWhitespace)
            val bytes = Base64.getDecoder().decode(encoded)
            return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(bytes))
        }

        private fun encode(value: String): String = java.net.URLEncoder.encode(value, UTF_8)

        private fun base64Url(value: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(value)

        private const val DEFAULT_TOKEN_URI = "https://oauth2.googleapis.com/token"
    }
}
