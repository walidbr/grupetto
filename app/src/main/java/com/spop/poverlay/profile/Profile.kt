package com.spop.poverlay.profile

import org.json.JSONObject
import java.util.UUID

data class UserProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val useMph: Boolean = true,
    val stravaAthleteName: String? = null,
    val stravaSessionCookies: String? = null,
    val stravaClientId: String? = null,
    val stravaClientSecret: String? = null,
    val stravaAccessToken: String? = null,
    val stravaRefreshToken: String? = null,
    val stravaExpiresAtEpochSec: Long = 0L
) {
    val isStravaConnected: Boolean
        get() = !stravaAccessToken.isNullOrEmpty() || !stravaSessionCookies.isNullOrEmpty()

    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("id", id)
            put("name", name)
            put("useMph", useMph)
            put("stravaAthleteName", stravaAthleteName ?: "")
            put("stravaSessionCookies", stravaSessionCookies ?: "")
            put("stravaClientId", stravaClientId ?: "")
            put("stravaClientSecret", stravaClientSecret ?: "")
            put("stravaAccessToken", stravaAccessToken ?: "")
            put("stravaRefreshToken", stravaRefreshToken ?: "")
            put("stravaExpiresAtEpochSec", stravaExpiresAtEpochSec)
        }
    }

    companion object {
        fun fromJson(json: JSONObject): UserProfile {
            fun optNonEmpty(key: String): String? {
                val s = json.optString(key, "")
                return if (s.isEmpty()) null else s
            }
            return UserProfile(
                id = json.optString("id", UUID.randomUUID().toString()),
                name = json.optString("name", "Default Rider"),
                useMph = json.optBoolean("useMph", true),
                stravaAthleteName = optNonEmpty("stravaAthleteName"),
                stravaSessionCookies = optNonEmpty("stravaSessionCookies"),
                stravaClientId = optNonEmpty("stravaClientId"),
                stravaClientSecret = optNonEmpty("stravaClientSecret"),
                stravaAccessToken = optNonEmpty("stravaAccessToken"),
                stravaRefreshToken = optNonEmpty("stravaRefreshToken"),
                stravaExpiresAtEpochSec = json.optLong("stravaExpiresAtEpochSec", 0L)
            )
        }
    }
}
