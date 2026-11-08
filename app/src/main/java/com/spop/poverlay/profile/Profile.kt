package com.spop.poverlay.profile

import org.json.JSONObject
import java.util.UUID

data class UserProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val useMph: Boolean = true,
    val stravaAthleteName: String? = null,
    val stravaSessionCookies: String? = null // Stored cookie header (e.g. _strava4_session=...; ...)
) {
    val isStravaConnected: Boolean
        get() = !stravaSessionCookies.isNullOrEmpty()

    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("id", id)
            put("name", name)
            put("useMph", useMph)
            put("stravaAthleteName", stravaAthleteName ?: "")
            put("stravaSessionCookies", stravaSessionCookies ?: "")
        }
    }

    companion object {
        fun fromJson(json: JSONObject): UserProfile {
            val athlete = json.optString("stravaAthleteName", "")
            val cookies = json.optString("stravaSessionCookies", "")
            return UserProfile(
                id = json.optString("id", UUID.randomUUID().toString()),
                name = json.optString("name", "Default Rider"),
                useMph = json.optBoolean("useMph", true),
                stravaAthleteName = if (athlete.isEmpty()) null else athlete,
                stravaSessionCookies = if (cookies.isEmpty()) null else cookies
            )
        }
    }
}
