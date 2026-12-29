package com.spop.poverlay.strava

import com.spop.poverlay.profile.ProfileRepository
import com.spop.poverlay.profile.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import ru.gildor.coroutines.okhttp.await
import timber.log.Timber
import java.io.IOException
import java.util.regex.Pattern

class StravaService(
    private val profileRepository: ProfileRepository,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {
    companion object {
        const val UploadSelectUrl = "https://www.strava.com/upload/select"
        const val UploadFilesUrl = "https://www.strava.com/upload/files"
        const val ApiUploadsUrl = "https://www.strava.com/api/v3/uploads"
        const val OAuthTokenUrl = "https://www.strava.com/oauth/token"
        const val UserAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }

    private suspend fun refreshOAuthTokenIfNeeded(profile: UserProfile): UserProfile? = withContext(Dispatchers.IO) {
        val nowSec = System.currentTimeMillis() / 1000L
        if (!profile.stravaAccessToken.isNullOrEmpty() && nowSec < profile.stravaExpiresAtEpochSec - 60) {
            return@withContext profile
        }
        val clientId = profile.stravaClientId ?: return@withContext null
        val clientSecret = profile.stravaClientSecret ?: return@withContext null
        val refreshToken = profile.stravaRefreshToken ?: return@withContext null

        val formBody = FormBody.Builder()
            .add("client_id", clientId)
            .add("client_secret", clientSecret)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .build()

        val request = Request.Builder()
            .url(OAuthTokenUrl)
            .post(formBody)
            .build()

        val response = client.newCall(request).await()
        val bodyStr = response.body?.string() ?: ""
        if (!response.isSuccessful) {
            Timber.e("Strava token refresh failed (${response.code}): $bodyStr")
            return@withContext null
        }

        val json = JSONObject(bodyStr)
        val newAccess = json.optString("access_token", "")
        val newRefresh = json.optString("refresh_token", refreshToken)
        val newExpires = json.optLong("expires_at", 0L)
        if (newAccess.isEmpty()) return@withContext null

        val updated = profile.copy(
            stravaAccessToken = newAccess,
            stravaRefreshToken = newRefresh,
            stravaExpiresAtEpochSec = newExpires
        )
        profileRepository.updateProfile(updated)
        return@withContext updated
    }

    private suspend fun fetchCsrfToken(cookies: String): String? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(UploadSelectUrl)
                .header("User-Agent", UserAgent)
                .header("Cookie", cookies)
                .get()
                .build()

            val response = client.newCall(request).await()
            val html = response.body?.string() ?: ""

            // Extract CSRF token from <meta name="csrf-token" content="...">
            val pattern = Pattern.compile("<meta\\s+name=[\"']csrf-token[\"']\\s+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
            val matcher = pattern.matcher(html)
            if (matcher.find()) {
                return@withContext matcher.group(1)
            }
            null
        } catch (e: Exception) {
            Timber.e(e, "Failed to fetch Strava CSRF token")
            null
        }
    }

    suspend fun uploadActivity(
        profile: UserProfile,
        tcxData: String,
        activityName: String = "Peloton Ride",
        description: String = "Recorded on Peloton with Grupetto overlay"
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!profile.stravaAccessToken.isNullOrEmpty()) {
            return@withContext uploadViaOAuth(profile, tcxData, activityName, description)
        }

        val cookies = profile.stravaSessionCookies
        if (cookies.isNullOrEmpty()) {
            return@withContext Result.failure(IllegalStateException("Not logged in to Strava. Please log in first."))
        }

        try {
            val csrfToken = fetchCsrfToken(cookies)

            val multipartBuilder = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "files[]",
                    "workout.tcx",
                    tcxData.toRequestBody("application/vnd.garmin.tcx+xml".toMediaTypeOrNull())
                )
                .addFormDataPart("name", activityName)
                .addFormDataPart("description", description)
                .addFormDataPart("activity_type", "ride")

            if (csrfToken != null) {
                multipartBuilder.addFormDataPart("authenticity_token", csrfToken)
            }

            val requestBuilder = Request.Builder()
                .url(UploadFilesUrl)
                .header("User-Agent", UserAgent)
                .header("Cookie", cookies)
                .header("Referer", UploadSelectUrl)
                .header("Origin", "https://www.strava.com")
                .header("X-Requested-With", "XMLHttpRequest")

            if (csrfToken != null) {
                requestBuilder.header("X-CSRF-Token", csrfToken)
            }

            val response = client.newCall(requestBuilder.post(multipartBuilder.build()).build()).await()
            val responseBody = response.body?.string() ?: ""

            if (!response.isSuccessful && response.code !in 200..302) {
                Timber.e("Strava upload failed with HTTP ${response.code}: $responseBody")
                return@withContext Result.failure(IOException("Upload failed (HTTP ${response.code})"))
            }

            Timber.i("Strava upload response: $responseBody")
            Result.success("Uploaded successfully")
        } catch (e: Exception) {
            Timber.e(e, "Error uploading activity to Strava via web session")
            Result.failure(e)
        }
    }

    private suspend fun uploadViaOAuth(
        profile: UserProfile,
        tcxData: String,
        activityName: String,
        description: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val activeProfile = refreshOAuthTokenIfNeeded(profile)
                ?: return@withContext Result.failure(IllegalStateException("Strava token expired. Please re-authorize."))
            val token = activeProfile.stravaAccessToken
                ?: return@withContext Result.failure(IllegalStateException("Missing Strava access token."))

            val multipartBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    "workout.tcx",
                    tcxData.toRequestBody("application/vnd.garmin.tcx+xml".toMediaTypeOrNull())
                )
                .addFormDataPart("data_type", "tcx")
                .addFormDataPart("activity_type", "ride")
                .addFormDataPart("name", activityName)
                .addFormDataPart("description", description)
                .build()

            val request = Request.Builder()
                .url(ApiUploadsUrl)
                .header("Authorization", "Bearer $token")
                .post(multipartBody)
                .build()

            val response = client.newCall(request).await()
            val bodyStr = response.body?.string() ?: ""
            if (response.isSuccessful) {
                Timber.i("Strava OAuth upload successful: $bodyStr")
                Result.success(bodyStr)
            } else {
                Timber.e("Strava OAuth upload failed (${response.code}): $bodyStr")
                Result.failure(IOException("Strava API error (${response.code}): $bodyStr"))
            }
        } catch (e: Exception) {
            Timber.e(e, "Strava OAuth upload failed")
            Result.failure(e)
        }
    }
}
