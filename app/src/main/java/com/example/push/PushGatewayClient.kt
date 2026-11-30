package com.example.push

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Coordinates FCM / VoIP push token registration with a user-configured push gateway backend.
 * Never transmits SIP passwords or secrets.
 */
class PushGatewayClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    sealed class RegistrationResult {
        data class Success(val message: String) : RegistrationResult()
        data class Failure(val error: String) : RegistrationResult()
    }

    suspend fun registerDevice(
        gatewayBaseUrl: String,
        fcmToken: String,
        sipAoRs: List<String>
    ): RegistrationResult = withContext(Dispatchers.IO) {
        val trimmedUrl = gatewayBaseUrl.trim().trimEnd('/')
        if (trimmedUrl.isBlank()) {
            return@withContext RegistrationResult.Failure("Push gateway URL is not configured.")
        }
        if (!trimmedUrl.startsWith("https://") && !trimmedUrl.startsWith("http://")) {
            return@withContext RegistrationResult.Failure("Push gateway URL must start with https:// or http://")
        }
        if (fcmToken.isBlank()) {
            return@withContext RegistrationResult.Failure("FCM token is required to register device push.")
        }

        val payload = JSONObject().apply {
            put("platform", "android")
            put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("pushToken", fcmToken)
            put("sipAccounts", sipAoRs)
        }.toString()

        val request = Request.Builder()
            .url("$trimmedUrl/api/devices/register")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    RegistrationResult.Success("Device registered with push gateway (HTTP ${response.code}).")
                } else {
                    RegistrationResult.Failure("Push gateway rejected registration (HTTP ${response.code}).")
                }
            }
        }.getOrElse { ex ->
            RegistrationResult.Failure("Network error contacting push gateway: ${ex.message ?: "Unknown error"}")
        }
    }
}
