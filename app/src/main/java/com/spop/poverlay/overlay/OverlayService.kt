package com.spop.poverlay.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.spop.poverlay.ConfigurationRepository
import com.spop.poverlay.MainActivity
import com.spop.poverlay.R
import com.spop.poverlay.ble.BleTrainerBroadcaster
import com.spop.poverlay.remote.GrupettoServer
import com.spop.poverlay.remote.RemoteSensorInterface
import com.spop.poverlay.sensor.DeadSensorDetector
import com.spop.poverlay.sensor.interfaces.DummySensorInterface
import com.spop.poverlay.sensor.interfaces.PelotonBikeSensorInterfaceV1New
import com.spop.poverlay.sensor.interfaces.PelotonBikePlusSensorInterface
import com.spop.poverlay.sensor.interfaces.SensorInterface
import com.spop.poverlay.util.IsBikePlus
import com.spop.poverlay.util.IsRunningOnPeloton
import com.spop.poverlay.util.LifecycleEnabledService
import com.spop.poverlay.util.disableAnimations
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import timber.log.Timber
import java.util.*
import kotlin.math.roundToInt


class OverlayService : LifecycleEnabledService() {
    companion object {
        private const val DefaultOverlayFlags = (LayoutParams.FLAG_NOT_TOUCH_MODAL
                or LayoutParams.FLAG_NOT_FOCUSABLE
                or LayoutParams.FLAG_LAYOUT_NO_LIMITS)


        private const val OverlayServiceId = 2032
        private const val ActionStopService = "com.spop.poverlay.ACTION_STOP_SERVICE"

        private val _isServiceRunning = MutableStateFlow(false)
        val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

        val OverlayHeightDp = 110.dp

        //Increases the size of the touch target during the hidden state
        const val HiddenTouchTargetMarginPx = 40

        //The percentage up or down a vertical drag must go before the overlay is relocated
        //Defined relative to the height of the screen
        const val VerticalMoveDragThreshold = .5f

        // Replace with DeadSensorInterface to simulate a dead sensor
        val EmulatorSensorInterface by lazy { DummySensorInterface() }
    }


    private var grupettoServer: GrupettoServer? = null
    private var bleTrainerBroadcaster: BleTrainerBroadcaster? = null
    private var attachedOverlayView: View? = null
    private var attachedTouchTargetView: View? = null

    override fun onCreate() {
        super.onCreate()
        _isServiceRunning.value = true

        val configRepo = ConfigurationRepository(applicationContext, this)
        val isRemoteClient = configRepo.isRemoteClientMode.value
        val serverOnly = configRepo.serverOnlyNoOverlay.value
        val remoteHost = configRepo.remoteHostIp.value

        val notificationText = when {
            isRemoteClient -> "Remote Client ($remoteHost)"
            serverOnly -> "Master Broadcaster (Server Only)"
            else -> "Master Broadcaster + Overlay"
        }

        val notificationManager = NotificationManagerCompat.from(this)
        startForeground(OverlayServiceId, prepareNotification(notificationManager, notificationText))

        startSensorsAndOverlay(isRemoteClient, serverOnly, remoteHost, configRepo)
    }

    override fun onDestroy() {
        _isServiceRunning.value = false
        grupettoServer?.stop()
        grupettoServer = null
        bleTrainerBroadcaster?.stop()
        bleTrainerBroadcaster = null
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        attachedOverlayView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        attachedTouchTargetView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        attachedOverlayView = null
        attachedTouchTargetView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }


    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ActionStopService) {
            Timber.i("overlay service received stop action")
            stopSelf()
            return START_NOT_STICKY
        }
        Timber.i("overlay service received intent")
        return START_STICKY
    }

    private fun startSensorsAndOverlay(
        isRemoteClient: Boolean,
        serverOnly: Boolean,
        remoteHost: String,
        configRepo: ConfigurationRepository
    ) {
        val sensorInterface: SensorInterface = if (isRemoteClient) {
            RemoteSensorInterface(remoteHost).also {
                lifecycle.addObserver(object : DefaultLifecycleObserver {
                    override fun onDestroy(owner: LifecycleOwner) {
                        it.stop()
                    }
                })
            }
        } else if (IsRunningOnPeloton) {
            if (IsBikePlus) {
                PelotonBikePlusSensorInterface(this).also {
                    lifecycle.addObserver(object : DefaultLifecycleObserver {
                        override fun onDestroy(owner: LifecycleOwner) {
                            it.stop()
                        }
                    })
                }
            } else {
                PelotonBikeSensorInterfaceV1New(this).also {
                    lifecycle.addObserver(object : DefaultLifecycleObserver {
                        override fun onDestroy(owner: LifecycleOwner) {
                            it.stop()
                        }
                    })
                }
            }
        } else {
            EmulatorSensorInterface
        }

        // In Master mode, broadcast sensor data over Wi-Fi + standard BLE (FTMS + CPS) only when ticked
        if (!isRemoteClient) {
            lifecycleScope.launchWhenStarted {
                configRepo.broadcastDataEnabled.collect { enabled ->
                    if (enabled) {
                        if (grupettoServer == null) {
                            grupettoServer = GrupettoServer(applicationContext, sensorInterface).also {
                                it.start()
                            }
                        }
                        if (bleTrainerBroadcaster == null) {
                            bleTrainerBroadcaster = BleTrainerBroadcaster(applicationContext, sensorInterface).also {
                                it.start()
                            }
                        }
                    } else {
                        grupettoServer?.stop()
                        grupettoServer = null
                        bleTrainerBroadcaster?.stop()
                        bleTrainerBroadcaster = null
                    }
                }
            }
        }

        // In Server-Only mode on Peloton, skip inflating the Compose overlay to save CPU/RAM
        if (!isRemoteClient && serverOnly) {
            Timber.i("Running in Server-Only mode (no overlay UI)")
            return
        }

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val screenSize = Size(
            resources.displayMetrics.widthPixels.toFloat(),
            resources.displayMetrics.heightPixels.toFloat()
        )

        val sensorViewModel = OverlaySensorViewModel(
            application,
            sensorInterface,
            DeadSensorDetector(sensorInterface, this.coroutineContext)
        )

        val timerViewModel = OverlayTimerViewModel(
            application,
            configRepo,
            sensorInterface
        )
        val dialogViewModel = OverlayDialogViewModel(screenSize, sensorViewModel.isMinimized)

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            LayoutParams.TYPE_SYSTEM_ALERT
        }


        val defaultFlags = (LayoutParams.FLAG_NOT_TOUCH_MODAL
                or LayoutParams.FLAG_NOT_FOCUSABLE
                or LayoutParams.FLAG_LAYOUT_NO_LIMITS)

        val overlayParams = LayoutParams(
            200,
            LayoutParams.WRAP_CONTENT,
            layoutFlag,
            defaultFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            disableAnimations()
        }

        val touchTargetParams = LayoutParams().apply {
            copyFrom(overlayParams)
            disableAnimations()
        }

        val touchTargetView = FrameLayout(this).apply {
            lifecycleViaService()
            setOnClickListener {
                sensorViewModel.onOverlayPressed()
            }
            layoutParams = ViewGroup.LayoutParams(100, 100)
        }

        val overlayView = ComposeView(this).apply {
            lifecycleViaService()
            setViewCompositionStrategy(
                ViewCompositionStrategy
                    .DisposeOnLifecycleDestroyed(this@OverlayService)
            )
            setContent {
                Overlay(
                    sensorViewModel,
                    timerViewModel,
                    OverlayHeightDp,
                    dialogViewModel.dialogLocation.collectAsState(),
                    dialogViewModel::processHorizontalDrag,
                    dialogViewModel::processVerticalDrag,
                    dialogViewModel::processHideProgress,
                    dialogViewModel::onOverlayLayout,
                    dialogViewModel::onTimerOverlayLayout
                )
            }
            alpha = 0.9f
            isFocusable = false
            clipToPadding = false
            clipChildren = false
            clipToOutline = false
        }
        wm.addView(overlayView, overlayParams)
        attachedOverlayView = overlayView

        wm.addView(touchTargetView, touchTargetParams)
        attachedTouchTargetView = touchTargetView
        touchTargetView.clipChildren = false
        touchTargetView.clipToPadding = false
        //Subscribe to Dialog view model and update views
        lifecycleScope.launchWhenResumed {
            combine(
                dialogViewModel.dialogOrigin,
                dialogViewModel.dialogGravity,
                dialogViewModel.partialOverlayFlags,
                dialogViewModel.touchTargetHeight,
                dialogViewModel.dialogSizeParams,
                dialogViewModel.minimizedDialogSizeParams
            ) { values ->
                val origin = values[0] as Offset
                val gravity = values[1] as Int
                val overlayFlags = values[2] as Int
                val touchTargetHeight = values[3] as Float
                val (width, height)  = values[4] as Pair<Int,Int>
                val (mWidth, mHeight)  = values[5] as Pair<Int,Int>
                overlayParams.x = origin.x.roundToInt()
                overlayParams.y = origin.y.roundToInt()
                overlayParams.flags = DefaultOverlayFlags or overlayFlags
                overlayParams.gravity = gravity
                overlayParams.width = width
                overlayParams.height = if(sensorViewModel.isMinimized.value){
                    mHeight
                }else{
                    height
                }
                touchTargetParams.x = origin.x.roundToInt()
                touchTargetParams.y = origin.y.roundToInt()
                touchTargetParams.gravity = gravity
                touchTargetParams.width = mWidth
                touchTargetParams.height = touchTargetHeight.roundToInt()
                touchTargetView.visibility = if(touchTargetHeight > 0f){
                    View.VISIBLE
                }else{
                    View.GONE
                }
                disableClipOnParents(overlayView)
                wm.updateViewLayout(overlayView, overlayParams)
                wm.updateViewLayout(touchTargetView, touchTargetParams)
            }.collect {}
        }
    }

    fun disableClipOnParents(v: View) {
        if (v.parent == null) {
            return
        }
        if (v is ViewGroup) {
            v.clipChildren = false
        }
        if (v.parent is View) {
            disableClipOnParents(v.parent as View)
        }
    }

    private fun prepareNotification(
        notificationManager: NotificationManagerCompat,
        statusText: String
    ): Notification {
        val channelId = UUID.randomUUID().toString()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            notificationManager.getNotificationChannel(channelId) == null
        ) {
            val name: CharSequence = getString(R.string.overlay_notification)
            val importance = NotificationManager.IMPORTANCE_DEFAULT
            val channel = NotificationChannel(channelId, name, importance)
            channel.enableVibration(false)
            notificationManager.createNotificationChannel(channel)
        }
        val notificationIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }

        val intentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            notificationIntent,
            intentFlags
        )

        val stopIntent = Intent(this, OverlayService::class.java).apply {
            action = ActionStopService
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            intentFlags
        )

        val notificationBuilder: NotificationCompat.Builder =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationCompat.Builder(this, channelId)
            } else {
                @Suppress("DEPRECATION")
                NotificationCompat.Builder(this)
            }

        notificationBuilder
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Grupetto Active")
            .setContentText(statusText)
            .addAction(0, "Stop", stopPendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(pendingIntent)
        notificationBuilder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        return notificationBuilder.build()
    }
}

