package com.fishingapp.android.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okhttp3.Response as OkHttpResponse
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Url

private const val USGS_BASE_URL = "https://api.waterdata.usgs.gov/ogcapi/v1/"
private const val USGS_USER_AGENT = "FishingApp/0.1.0 (Android)"

interface UsgsService {
    @GET("collections/monitoring-locations/items")
    suspend fun locations(
        @Query("state_code") stateCode: String,
        @Query("agency_code") agencyCode: String = "USGS",
        @Query("site_type_code") siteTypeCode: String = "ST",
        @Query("limit") limit: Int = 5000,
        @Query("f") format: String = "json",
    ): Response<ResponseBody>

    @GET("collections/latest-continuous/items")
    suspend fun latest(
        @Query("state_code") stateCode: String,
        @Query("agency_code") agencyCode: String = "USGS",
        @Query("site_type_code") siteTypeCode: String = "ST",
        @Query("parameter_code") parameterCode: String,
        @Query("statistic_id") statisticId: String = "00011",
        @Query("limit") limit: Int = 5000,
        @Query("f") format: String = "json",
    ): Response<ResponseBody>

    @GET("collections/time-series-metadata/items")
    suspend fun seriesMetadata(
        @Query("monitoring_location_id") stationId: String,
        @Query("parameter_code") parameterCode: String,
        @Query("limit") limit: Int = 5000,
        @Query("f") format: String = "json",
    ): Response<ResponseBody>

    @GET("collections/continuous/items")
    suspend fun continuous(
        @Query("time_series_id") seriesId: String,
        @Query("datetime") interval: String?,
        @Query("limit") limit: Int = 5000,
        @Query("f") format: String = "json",
    ): Response<ResponseBody>

    @GET("collections/daily/items")
    suspend fun daily(
        @Query("time_series_id") seriesId: String,
        @Query("datetime") interval: String?,
        @Query("limit") limit: Int = 5000,
        @Query("f") format: String = "json",
    ): Response<ResponseBody>

    @GET
    suspend fun followPage(@Url url: String): Response<ResponseBody>
}

data class UsgsPage(
    val features: List<JsonObject>,
    val nextPageUrl: String?,
)

object UsgsServiceFactory {
    fun create(): UsgsService {
        val client = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", USGS_USER_AGENT)
                        .build(),
                )
            }
            .addInterceptor(UsgsTransientRetryInterceptor())
            .build()

        return Retrofit.Builder()
            .baseUrl(USGS_BASE_URL)
            .client(client)
            .build()
            .create(UsgsService::class.java)
    }
}

private class UsgsTransientRetryInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): OkHttpResponse {
        var attempt = 0
        while (true) {
            val response = chain.proceed(chain.request())
            val retryableStatus = response.code == 429 || response.code in 500..599
            if (!retryableStatus || attempt >= MAX_RETRIES || chain.call().isCanceled()) return response

            val retryAfter = response.header("Retry-After")?.toLongOrNull()?.coerceIn(0, MAX_RETRY_AFTER_SECONDS)
            response.close()
            val delayMillis = retryAfter?.times(1_000L) ?: INITIAL_BACKOFF_MILLIS * (1L shl attempt)
            attempt += 1
            try {
                Thread.sleep(delayMillis)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("USGS retry was interrupted", interrupted)
            }
        }
    }

    private companion object {
        const val MAX_RETRIES = 2
        const val MAX_RETRY_AFTER_SECONDS = 10L
        const val INITIAL_BACKOFF_MILLIS = 500L
    }
}

fun parseUsgsPage(body: String): UsgsPage {
    val root = JsonParser.parseString(body).asJsonObject
    val features = root.arrayOrEmpty("features").mapNotNull { it.takeIfJsonObject() }
    val nextPageUrl = root.arrayOrEmpty("links")
        .asSequence()
        .filter { it.isJsonObject }
        .map { it.asJsonObject }
        .firstOrNull { it.string("rel") == "next" }
        ?.string("href")

    return UsgsPage(features, nextPageUrl)
}

fun responseBody(response: Response<ResponseBody>): String {
    if (!response.isSuccessful) {
        response.errorBody()?.close()
        throw IOException("USGS request failed with HTTP ${response.code()}")
    }
    return response.body()?.use { body -> body.string() }
        ?: throw IOException("USGS returned an empty response")
}

private fun JsonObject.arrayOrEmpty(name: String): JsonArray =
    get(name)?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()

private fun JsonElement.takeIfJsonObject(): JsonObject? = takeIf { it.isJsonObject }?.asJsonObject

fun JsonObject.string(name: String): String? = get(name)
    ?.takeUnless { it.isJsonNull }
    ?.let { runCatching { it.asString }.getOrNull() }

fun JsonObject.nestedObject(name: String): JsonObject? =
    get(name)?.takeIf { it.isJsonObject }?.asJsonObject

fun JsonObject.valueAsString(name: String): String? = get(name)
    ?.takeUnless { it.isJsonNull }
    ?.let { element ->
        when {
            element.isJsonPrimitive && element.asJsonPrimitive.isString -> element.asString
            element.isJsonPrimitive && element.asJsonPrimitive.isNumber -> element.asString
            else -> null
        }
    }
