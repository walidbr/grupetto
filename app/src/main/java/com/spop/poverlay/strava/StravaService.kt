package com.spop.poverlay.strava

import com.spop.poverlay.profile.ProfileRepository
import com.spop.poverlay.profile.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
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
        const val UserAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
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
}
