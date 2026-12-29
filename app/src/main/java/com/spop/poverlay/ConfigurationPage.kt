package com.spop.poverlay

import android.os.Build
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spop.poverlay.profile.UserProfile
import com.spop.poverlay.releases.Release
import com.spop.poverlay.remote.DiscoveredMaster
import com.spop.poverlay.remote.GrupettoBroadcastProtocol
import com.spop.poverlay.remote.RemoteConnectionState
import com.spop.poverlay.sensor.heartrate.HeartRateDevice
import com.spop.poverlay.ui.theme.ErrorColor
import com.spop.poverlay.ui.theme.LatoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigurationPage(
    viewModel: ConfigurationViewModel
) {
    val showPermissionInfo by remember { viewModel.showPermissionInfo }
    val latestRelease by remember { viewModel.latestRelease }

    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (showPermissionInfo) {
            PermissionPage(viewModel::onGrantPermissionClicked)
        } else {
            val timerShownWhenMinimized by viewModel.showTimerWhenMinimized
                .collectAsStateWithLifecycle(initialValue = true)
            val profiles by viewModel.profiles.collectAsStateWithLifecycle()
            val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()

            val hrConnected by viewModel.hrConnectedDevice.collectAsStateWithLifecycle()
            val hrConnecting by viewModel.hrConnectingDevice.collectAsStateWithLifecycle()
            val hrDiscovered by viewModel.hrDiscoveredDevices.collectAsStateWithLifecycle()
            val hrSaved by viewModel.hrSavedDevices.collectAsStateWithLifecycle()
            val hrBpm by viewModel.hrBpm.collectAsStateWithLifecycle()
            val hrStatus by viewModel.hrStatus.collectAsStateWithLifecycle()

            val isRemoteClientMode by viewModel.isRemoteClientMode.collectAsStateWithLifecycle()
            val serverOnlyNoOverlay by viewModel.serverOnlyNoOverlay.collectAsStateWithLifecycle()
            val remoteHostIp by viewModel.remoteHostIp.collectAsStateWithLifecycle()
            val broadcastDataEnabled by viewModel.broadcastDataEnabled.collectAsStateWithLifecycle()
            val isServiceRunning by viewModel.isServiceRunning.collectAsStateWithLifecycle()
            val serverIpAddress by viewModel.serverIpAddress.collectAsStateWithLifecycle()
            val serverConnectedClients by viewModel.serverConnectedClients.collectAsStateWithLifecycle()
            val bleBroadcastStatus by viewModel.bleBroadcastStatus.collectAsStateWithLifecycle()
            val bleConnectedClients by viewModel.bleConnectedClients.collectAsStateWithLifecycle()
            val discoveredMasters by viewModel.discoveredMasters.collectAsStateWithLifecycle()
            val isScanningMasters by viewModel.isScanningMasters.collectAsStateWithLifecycle()
            val remoteConnectionState by viewModel.remoteConnectionState.collectAsStateWithLifecycle()

            StartServicePage(
                timerShownWhenMinimized = timerShownWhenMinimized,
                profiles = profiles,
                activeProfile = activeProfile,
                hrConnected = hrConnected,
                hrConnecting = hrConnecting,
                hrDiscovered = hrDiscovered,
                hrSaved = hrSaved,
                hrBpm = hrBpm,
                hrStatus = hrStatus,
                isRemoteClientMode = isRemoteClientMode,
                serverOnlyNoOverlay = serverOnlyNoOverlay,
                remoteHostIp = remoteHostIp,
                broadcastDataEnabled = broadcastDataEnabled,
                isServiceRunning = isServiceRunning,
                serverIpAddress = serverIpAddress ?: viewModel.deviceLocalIp,
                serverConnectedClients = serverConnectedClients,
                bleBroadcastStatus = bleBroadcastStatus,
                bleConnectedClients = bleConnectedClients,
                discoveredMasters = discoveredMasters,
                isScanningMasters = isScanningMasters,
                remoteConnectionState = remoteConnectionState,
                onRemoteClientModeChanged = viewModel::onRemoteClientModeChanged,
                onServerOnlyChanged = viewModel::onServerOnlyChanged,
                onRemoteHostIpChanged = viewModel::onRemoteHostIpChanged,
                onBroadcastDataChanged = viewModel::onBroadcastDataChanged,
                onStartMasterScan = viewModel::onStartMasterScan,
                onStopMasterScan = viewModel::onStopMasterScan,
                onStartHrScan = viewModel::startHeartRateDiscovery,
                onStopHrScan = viewModel::stopHeartRateDiscovery,
                onConnectHr = viewModel::connectHeartRateDevice,
                onDisconnectHr = viewModel::disconnectHeartRateDevice,
                onForgetHr = viewModel::forgetHeartRateDevice,
                onSelectProfile = viewModel::onSelectProfile,
                onAddProfile = viewModel::onAddProfile,
                onDeleteProfile = viewModel::onDeleteProfile,
                onConnectStrava = viewModel::onConnectStravaClicked,
                onDisconnectStrava = viewModel::onDisconnectStravaClicked,
                onTimerShownWhenMinimizedToggled = viewModel::onShowTimerWhenMinimizedClicked,
                onClickedStartOverlay = viewModel::onStartServiceClicked,
                onClickedStopService = viewModel::onStopServiceClicked,
                onClickedRestartApp = viewModel::onRestartClicked,
                onClickedRelease = viewModel::onClickedRelease,
                latestRelease = latestRelease
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartServicePage(
    timerShownWhenMinimized: Boolean,
    profiles: List<UserProfile>,
    activeProfile: UserProfile,
    hrConnected: HeartRateDevice?,
    hrConnecting: HeartRateDevice?,
    hrDiscovered: List<HeartRateDevice>,
    hrSaved: List<HeartRateDevice>,
    hrBpm: Int?,
    hrStatus: String,
    isRemoteClientMode: Boolean,
    serverOnlyNoOverlay: Boolean,
    remoteHostIp: String,
    broadcastDataEnabled: Boolean,
    isServiceRunning: Boolean,
    serverIpAddress: String?,
    serverConnectedClients: Int,
    bleBroadcastStatus: String,
    bleConnectedClients: Int,
    discoveredMasters: List<DiscoveredMaster>,
    isScanningMasters: Boolean,
    remoteConnectionState: RemoteConnectionState,
    onRemoteClientModeChanged: (Boolean) -> Unit,
    onServerOnlyChanged: (Boolean) -> Unit,
    onRemoteHostIpChanged: (String) -> Unit,
    onBroadcastDataChanged: (Boolean) -> Unit,
    onStartMasterScan: () -> Unit,
    onStopMasterScan: () -> Unit,
    onStartHrScan: () -> Unit,
    onStopHrScan: () -> Unit,
    onConnectHr: (HeartRateDevice) -> Unit,
    onDisconnectHr: () -> Unit,
    onForgetHr: (String) -> Unit,
    onSelectProfile: (String) -> Unit,
    onAddProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onConnectStrava: () -> Unit,
    onDisconnectStrava: () -> Unit,
    onTimerShownWhenMinimizedToggled: (Boolean) -> Unit,
    onClickedStartOverlay: () -> Unit,
    onClickedStopService: () -> Unit,
    onClickedRestartApp: () -> Unit,
    onClickedRelease: (Release) -> Unit,
    latestRelease: Release?
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Grupetto",
            fontSize = 42.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = LatoFontFamily
        )
        Text(
            text = "Overlay & Strava sync for your Peloton bike",
            fontSize = 20.sp,
            fontStyle = FontStyle.Italic,
            fontFamily = LatoFontFamily,
            color = Color.Gray
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Profiles section
        ProfileSectionCard(
            profiles = profiles,
            activeProfile = activeProfile,
            onSelectProfile = onSelectProfile,
            onAddProfile = onAddProfile,
            onDeleteProfile = onDeleteProfile
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Heart Rate Monitor Section
        HeartRateSectionCard(
            connected = hrConnected,
            connecting = hrConnecting,
            discovered = hrDiscovered,
            saved = hrSaved,
            bpm = hrBpm,
            status = hrStatus,
            onStartScan = onStartHrScan,
            onStopScan = onStopHrScan,
            onConnect = onConnectHr,
            onDisconnect = onDisconnectHr,
            onForget = onForgetHr
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Strava Web Integration section
        StravaWebSectionCard(
            activeProfile = activeProfile,
            onConnectStrava = onConnectStrava,
            onDisconnectStrava = onDisconnectStrava
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Master Broadcast / Remote Client section
        ModeAndRemoteSectionCard(
            isRemoteClientMode = isRemoteClientMode,
            serverOnlyNoOverlay = serverOnlyNoOverlay,
            remoteHostIp = remoteHostIp,
            broadcastDataEnabled = broadcastDataEnabled,
            isServiceRunning = isServiceRunning,
            serverIpAddress = serverIpAddress,
            serverConnectedClients = serverConnectedClients,
            bleBroadcastStatus = bleBroadcastStatus,
            bleConnectedClients = bleConnectedClients,
            discoveredMasters = discoveredMasters,
            isScanningMasters = isScanningMasters,
            remoteConnectionState = remoteConnectionState,
            onRemoteClientModeChanged = onRemoteClientModeChanged,
            onServerOnlyChanged = onServerOnlyChanged,
            onRemoteHostIpChanged = onRemoteHostIpChanged,
            onBroadcastDataChanged = onBroadcastDataChanged,
            onStartMasterScan = onStartMasterScan,
            onStopMasterScan = onStopMasterScan
        )

        Spacer(modifier = Modifier.height(20.dp))

        val startLabel = when {
            isRemoteClientMode -> "Start Remote Overlay (${activeProfile.name})"
            serverOnlyNoOverlay -> "Start Server Only (No Overlay)"
            else -> "Start Master + Overlay (${activeProfile.name})"
        }

        Button(
            onClick = onClickedStartOverlay,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth(0.6f)
                .height(54.dp)
        ) {
            Text(
                text = startLabel,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (isServiceRunning) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onClickedStopService,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorColor),
                modifier = Modifier
                    .fillMaxWidth(0.6f)
                    .height(46.dp)
            ) {
                Text(
                    text = "Stop Active Service",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(0.6f),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Show timer when overlay is minimized",
                fontSize = 16.sp
            )
            Checkbox(
                checked = timerShownWhenMinimized,
                onCheckedChange = onTimerShownWhenMinimizedToggled
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        if (latestRelease == null) {
            Text(text = "Couldn't check for updates", color = Color.Gray)
        } else {
            val formattedDate = DateUtils.getRelativeTimeSpanString(latestRelease.createdAt.time)
            val releaseText = if (latestRelease.isCurrentlyInstalled) {
                buildAnnotatedString {
                    append("Grupetto is up to date: ${latestRelease.tagName} • $formattedDate • ${latestRelease.friendlyName}")
                }
            } else {
                buildAnnotatedString {
                    append("⭐ ")
                    withStyle(style = SpanStyle(textDecoration = TextDecoration.Underline)) {
                        append("New version released $formattedDate: ${latestRelease.friendlyName}.")
                    }
                }
            }
            ClickableText(
                text = releaseText,
                style = LocalTextStyle.current.copy(
                    fontSize = 16.sp,
                    color = LocalContentColor.current
                )
            ) {
                onClickedRelease(latestRelease)
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Button(
            onClick = onClickedRestartApp,
            colors = ButtonDefaults.buttonColors(containerColor = ErrorColor),
        ) {
            Text(
                text = "Restart Grupetto",
                fontSize = 15.sp,
                fontStyle = FontStyle.Italic,
                color = Color.White
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            "Device: ${Build.DEVICE}\tSDK: ${Build.VERSION.RELEASE}\tOS Version: ${Build.FINGERPRINT}\t",
            color = LocalContentColor.current.copy(alpha = .5f),
            fontSize = 12.sp
        )
    }
}

@Composable
private fun HeartRateSectionCard(
    connected: HeartRateDevice?,
    connecting: HeartRateDevice?,
    discovered: List<HeartRateDevice>,
    saved: List<HeartRateDevice>,
    bpm: Int?,
    status: String,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (HeartRateDevice) -> Unit,
    onDisconnect: () -> Unit,
    onForget: (String) -> Unit
) {
    var isExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(0.8f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Heart Rate Monitor (Garmin / BLE)",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (connected != null) {
                            "Connected: ${connected.name ?: connected.address} (${bpm ?: "—"} bpm)"
                        } else if (connecting != null) {
                            "Connecting to ${connecting.name ?: connecting.address}..."
                        } else {
                            status
                        },
                        color = if (connected != null) Color(0xFFFB7185) else Color.Gray,
                        fontSize = 14.sp
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (connected != null) {
                        Button(
                            onClick = onDisconnect,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Disconnect")
                        }
                    } else {
                        Button(
                            onClick = {
                                isExpanded = !isExpanded
                                if (isExpanded) onStartScan() else onStopScan()
                            }
                        ) {
                            Text(if (isExpanded) "Close Scanner" else "Scan / Pair")
                        }
                    }
                }
            }

            if (isExpanded) {
                Spacer(modifier = Modifier.height(12.dp))
                Divider()
                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Discovered Devices (Make sure Garmin watch 'Broadcast Heart Rate' is ON):",
                    fontSize = 13.sp,
                    color = Color.LightGray
                )
                Spacer(modifier = Modifier.height(6.dp))

                if (discovered.isEmpty()) {
                    Text("Scanning for nearby BLE heart rate monitors...", fontStyle = FontStyle.Italic, fontSize = 13.sp, color = Color.Gray)
                } else {
                    discovered.take(5).forEach { device ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(device.name ?: "Unknown Heart Rate Monitor", fontWeight = FontWeight.SemiBold)
                                Text(device.address, fontSize = 12.sp, color = Color.Gray)
                            }
                            Button(
                                onClick = { onConnect(device) },
                                enabled = connected == null && connecting == null
                            ) {
                                Text("Connect")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileSectionCard(
    profiles: List<UserProfile>,
    activeProfile: UserProfile,
    onSelectProfile: (String) -> Unit,
    onAddProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var newProfileName by remember { mutableStateOf("") }

    Card(
        modifier = Modifier.fillMaxWidth(0.8f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Rider Profile",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Button(onClick = { showAddDialog = true }) {
                    Text("+ New Rider")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                profiles.forEach { profile ->
                    val isSelected = profile.id == activeProfile.id
                    Box(
                        modifier = Modifier
                            .background(
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.DarkGray,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Gray,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { onSelectProfile(profile.id) }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = profile.name,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Rider Profile") },
            text = {
                OutlinedTextField(
                    value = newProfileName,
                    onValueChange = { newProfileName = it },
                    label = { Text("Rider Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newProfileName.isNotBlank()) {
                            onAddProfile(newProfileName)
                            newProfileName = ""
                            showAddDialog = false
                        }
                    }
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun StravaWebSectionCard(
    activeProfile: UserProfile,
    onConnectStrava: () -> Unit,
    onDisconnectStrava: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(0.8f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Strava Integration (${activeProfile.name})",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            if (activeProfile.isStravaConnected) {
                Text(
                    text = "Connected: Web Session Active ✓",
                    color = Color(0xFF4CAF50),
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onDisconnectStrava,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Log Out of Strava")
                    }
                    OutlinedButton(onClick = onConnectStrava) {
                        Text("Re-login / Switch Account")
                    }
                }
            } else {
                Text(
                    text = "Log into your Strava account directly in the built-in Firefox browser. Completed rides will upload automatically.",
                    color = Color.LightGray
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onConnectStrava,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFC5200))
                ) {
                    Text("Log in to Strava", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeAndRemoteSectionCard(
    isRemoteClientMode: Boolean,
    serverOnlyNoOverlay: Boolean,
    remoteHostIp: String,
    broadcastDataEnabled: Boolean,
    isServiceRunning: Boolean,
    serverIpAddress: String?,
    serverConnectedClients: Int,
    bleBroadcastStatus: String,
    bleConnectedClients: Int,
    discoveredMasters: List<DiscoveredMaster>,
    isScanningMasters: Boolean,
    remoteConnectionState: RemoteConnectionState,
    onRemoteClientModeChanged: (Boolean) -> Unit,
    onServerOnlyChanged: (Boolean) -> Unit,
    onRemoteHostIpChanged: (String) -> Unit,
    onBroadcastDataChanged: (Boolean) -> Unit,
    onStartMasterScan: () -> Unit,
    onStopMasterScan: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(0.85f),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1F232A))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Device Mode (Master / Remote Client)",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val masterSelected = !isRemoteClientMode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(
                            color = if (masterSelected) MaterialTheme.colorScheme.primaryContainer else Color.DarkGray,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .border(
                            width = if (masterSelected) 2.dp else 1.dp,
                            color = if (masterSelected) MaterialTheme.colorScheme.primary else Color.Gray,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onRemoteClientModeChanged(false) }
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Master (Peloton Bike)",
                        color = Color.White,
                        fontWeight = if (masterSelected) FontWeight.Bold else FontWeight.Normal
                    )
                }

                val clientSelected = isRemoteClientMode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .background(
                            color = if (clientSelected) MaterialTheme.colorScheme.primaryContainer else Color.DarkGray,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .border(
                            width = if (clientSelected) 2.dp else 1.dp,
                            color = if (clientSelected) MaterialTheme.colorScheme.primary else Color.Gray,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onRemoteClientModeChanged(true) }
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Remote Client (Phone/Tablet)",
                        color = Color.White,
                        fontWeight = if (clientSelected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!isRemoteClientMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onBroadcastDataChanged(!broadcastDataEnabled) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Broadcast bike data to another app",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "BLE Smart Trainer (FTMS + Power/Cadence) & Wi-Fi (port ${GrupettoBroadcastProtocol.TCP_PORT})",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                    Checkbox(
                        checked = broadcastDataEnabled,
                        onCheckedChange = onBroadcastDataChanged
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Server Only (No Overlay)",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Skip drawing the overlay on the Peloton tablet to save CPU & memory.",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = serverOnlyNoOverlay,
                        onCheckedChange = onServerOnlyChanged
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                val ipDisplay = serverIpAddress ?: "Unknown IP"
                if (!broadcastDataEnabled) {
                    Text(
                        text = "Broadcast disabled (tick above to share bike data)",
                        color = Color.Gray,
                        fontSize = 13.sp
                    )
                } else if (isServiceRunning) {
                    Text(
                        text = "BLE: $bleBroadcastStatus ($bleConnectedClients connected)",
                        color = Color(0xFF4CAF50),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Wi-Fi: $ipDisplay:${GrupettoBroadcastProtocol.TCP_PORT} • $serverConnectedClients client(s)",
                        color = Color(0xFF4CAF50),
                        fontSize = 13.sp
                    )
                } else {
                    Text(
                        text = "Ready to broadcast BLE (FTMS + Power) & Wi-Fi ($ipDisplay:${GrupettoBroadcastProtocol.TCP_PORT})",
                        color = Color.LightGray,
                        fontSize = 13.sp
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isScanningMasters) "Scanning Wi-Fi for Peloton..." else "Wi-Fi Discovery",
                        color = Color.LightGray,
                        fontSize = 14.sp
                    )
                    OutlinedButton(
                        onClick = { if (isScanningMasters) onStopMasterScan() else onStartMasterScan() }
                    ) {
                        Text(if (isScanningMasters) "Stop Scan" else "Scan")
                    }
                }

                if (discoveredMasters.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    discoveredMasters.forEach { master ->
                        val isSelected = master.host == remoteHostIp
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .background(
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color(0xFF2B303A),
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onRemoteHostIpChanged(master.host) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(master.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("${master.host}:${master.port}", color = Color.LightGray, fontSize = 12.sp)
                            }
                            Text(
                                text = if (isSelected) "Selected ✓" else "Select",
                                color = if (isSelected) Color(0xFF4CAF50) else Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = remoteHostIp,
                    onValueChange = onRemoteHostIpChanged,
                    label = { Text("Master IP Address (e.g. 192.168.68.59)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (isServiceRunning) {
                    Spacer(modifier = Modifier.height(6.dp))
                    val statusColor = when (remoteConnectionState) {
                        RemoteConnectionState.Connected -> Color(0xFF4CAF50)
                        RemoteConnectionState.Connecting -> Color(0xFFFFC107)
                        else -> ErrorColor
                    }
                    Text(
                        text = "Client Status: ${remoteConnectionState.name}",
                        color = statusColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionPage(onClickedGrantPermission: () -> Unit) {
    Text(
        text = "Grupetto Needs Permission To Draw Over Other Apps",
        fontSize = 40.sp,
        fontStyle = FontStyle.Italic,
        fontWeight = FontWeight.Bold
    )
    Text(
        text = "It uses this permission to draw an overlay with your bike's sensor data",
        fontSize = 20.sp,
        fontWeight = FontWeight.Normal
    )
    Spacer(modifier = Modifier.height(10.dp))
    Button(
        onClick = onClickedGrantPermission
    ) {
        Text(text = "Grant Permission")
    }
}
