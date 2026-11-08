package com.spop.poverlay.profile

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class ProfileRepository(private val context: Context) {
    companion object {
        private const val PrefsName = "user_profiles"
        private const val KeyProfiles = "profiles_list"
        private const val KeyActiveProfileId = "active_profile_id"
    }

    private val sharedPrefs: SharedPreferences =
        context.getSharedPreferences(PrefsName, Context.MODE_PRIVATE)

    private val _profiles = MutableStateFlow<List<UserProfile>>(emptyList())
    val profiles: StateFlow<List<UserProfile>> = _profiles.asStateFlow()

    private val _activeProfile = MutableStateFlow<UserProfile>(UserProfile(name = "Default Rider"))
    val activeProfile: StateFlow<UserProfile> = _activeProfile.asStateFlow()

    init {
        loadProfiles()
    }

    @Synchronized
    private fun loadProfiles() {
        val jsonStr = sharedPrefs.getString(KeyProfiles, null)
        val loadedList = mutableListOf<UserProfile>()
        if (jsonStr != null) {
            try {
                val jsonArr = JSONArray(jsonStr)
                for (i in 0 until jsonArr.length()) {
                    loadedList.add(UserProfile.fromJson(jsonArr.getJSONObject(i)))
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        if (loadedList.isEmpty()) {
            val defaultProfile = UserProfile(name = "Rider 1")
            loadedList.add(defaultProfile)
        }

        _profiles.value = loadedList

        val savedActiveId = sharedPrefs.getString(KeyActiveProfileId, null)
        val current = loadedList.firstOrNull { it.id == savedActiveId } ?: loadedList.first()
        _activeProfile.value = current
    }

    @Synchronized
    private fun saveProfiles(profiles: List<UserProfile>, activeId: String) {
        val jsonArr = JSONArray()
        profiles.forEach { jsonArr.put(it.toJson()) }

        sharedPrefs.edit()
            .putString(KeyProfiles, jsonArr.toString())
            .putString(KeyActiveProfileId, activeId)
            .apply()

        _profiles.value = profiles
        _activeProfile.value = profiles.firstOrNull { it.id == activeId } ?: profiles.first()
    }

    fun setActiveProfile(profileId: String) {
        val target = _profiles.value.firstOrNull { it.id == profileId } ?: return
        saveProfiles(_profiles.value, target.id)
    }

    fun addProfile(name: String, useMph: Boolean = true): UserProfile {
        val newProfile = UserProfile(name = name, useMph = useMph)
        val updated = _profiles.value + newProfile
        saveProfiles(updated, newProfile.id)
        return newProfile
    }

    fun updateProfile(profile: UserProfile) {
        val updated = _profiles.value.map {
            if (it.id == profile.id) profile else it
        }
        val currentActiveId = _activeProfile.value.id
        saveProfiles(updated, currentActiveId)
    }

    fun deleteProfile(profileId: String) {
        if (_profiles.value.size <= 1) return // Keep at least one
        val updated = _profiles.value.filter { it.id != profileId }
        val newActiveId = if (_activeProfile.value.id == profileId) updated.first().id else _activeProfile.value.id
        saveProfiles(updated, newActiveId)
    }

    fun toggleActiveProfileUnits() {
        val current = _activeProfile.value
        val updated = current.copy(useMph = !current.useMph)
        updateProfile(updated)
    }
}
