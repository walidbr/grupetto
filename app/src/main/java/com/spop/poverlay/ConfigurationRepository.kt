package com.spop.poverlay

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.spop.poverlay.util.IsRunningOnPeloton
import kotlinx.coroutines.flow.MutableStateFlow

class ConfigurationRepository(context: Context, lifecycleOwner: LifecycleOwner) : AutoCloseable {

    enum class Preferences(val key: String) {
        ShowTimerWhenMinimized("showTimerWhenMinimized"),
        IsRemoteClientMode("isRemoteClientMode"),
        ServerOnlyNoOverlay("serverOnlyNoOverlay"),
        RemoteHostIp("remoteHostIp"),
        BroadcastDataEnabled("broadcastDataEnabled")
    }

    companion object {
        const val SharedPrefsName = "configuration"
        // This workaround is required since SharedPreferences
        // only stores weak references to objects
        val SharedPreferenceListeners =
            mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()
    }

    private val mutableShowTimerWhenMinimized = MutableStateFlow(true)
    val showTimerWhenMinimized = mutableShowTimerWhenMinimized

    // Default to Master on Peloton, Remote Client on phone/tablet
    private val mutableIsRemoteClientMode = MutableStateFlow(!IsRunningOnPeloton)
    val isRemoteClientMode = mutableIsRemoteClientMode

    private val mutableServerOnlyNoOverlay = MutableStateFlow(false)
    val serverOnlyNoOverlay = mutableServerOnlyNoOverlay

    private val mutableRemoteHostIp = MutableStateFlow("")
    val remoteHostIp = mutableRemoteHostIp

    private val mutableBroadcastDataEnabled = MutableStateFlow(true)
    val broadcastDataEnabled = mutableBroadcastDataEnabled

    private val sharedPreferences: SharedPreferences

    // Must be kept as reference, unowned lambda would be garbage collected
    private fun createSharedPreferencesListener() =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            updateFromSharedPrefs()
        }

    private val listener: SharedPreferences.OnSharedPreferenceChangeListener

    init {
        sharedPreferences = context.getSharedPreferences(SharedPrefsName, Context.MODE_PRIVATE)
        updateFromSharedPrefs()

        listener = createSharedPreferencesListener()
        SharedPreferenceListeners.add(listener)
        sharedPreferences.registerOnSharedPreferenceChangeListener(listener)
        lifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                close()
            }
        })
    }

    fun setShowTimerWhenMinimized(isShown: Boolean) {
        sharedPreferences.edit {
            putBoolean(Preferences.ShowTimerWhenMinimized.key, isShown)
        }
    }

    fun setIsRemoteClientMode(isRemote: Boolean) {
        sharedPreferences.edit {
            putBoolean(Preferences.IsRemoteClientMode.key, isRemote)
        }
    }

    fun setServerOnlyNoOverlay(serverOnly: Boolean) {
        sharedPreferences.edit {
            putBoolean(Preferences.ServerOnlyNoOverlay.key, serverOnly)
        }
    }

    fun setRemoteHostIp(ip: String) {
        sharedPreferences.edit {
            putString(Preferences.RemoteHostIp.key, ip.trim())
        }
    }

    fun setBroadcastDataEnabled(enabled: Boolean) {
        sharedPreferences.edit {
            putBoolean(Preferences.BroadcastDataEnabled.key, enabled)
        }
    }

    private fun updateFromSharedPrefs() {
        mutableShowTimerWhenMinimized.value =
            sharedPreferences.getBoolean(Preferences.ShowTimerWhenMinimized.key, true)
        mutableIsRemoteClientMode.value =
            sharedPreferences.getBoolean(Preferences.IsRemoteClientMode.key, !IsRunningOnPeloton)
        mutableServerOnlyNoOverlay.value =
            sharedPreferences.getBoolean(Preferences.ServerOnlyNoOverlay.key, false)
        mutableRemoteHostIp.value =
            sharedPreferences.getString(Preferences.RemoteHostIp.key, "") ?: ""
        mutableBroadcastDataEnabled.value =
            sharedPreferences.getBoolean(Preferences.BroadcastDataEnabled.key, true)
    }

    override fun close() {
        sharedPreferences.unregisterOnSharedPreferenceChangeListener(listener)
        SharedPreferenceListeners.remove(listener)
    }
}
