package app.devcop.app.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import app.devcop.app.MainActivity
import app.devcop.app.R
import app.devcop.app.data.Prefs
import app.devcop.app.engine.AetherNative
import app.devcop.app.engine.AetherRuntime
import app.devcop.app.engine.EngineFactory
import app.devcop.app.engine.EngineListener
import app.devcop.app.engine.TunnelEngine
import app.devcop.app.tunnel.TunnelController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Foreground VPN service. Owns the TUN fd lifecycle and the native engine.
 *
 * Full-device routes remain installed for the lifetime of the service. If Aether
 * fails, the TUN is kept alive without a packet pump so traffic fails closed.
 */
class DevCopVpnService : VpnService() {

    private var engine: TunnelEngine? = null
    private var tunInterface: ParcelFileDescriptor? = null
    private var startupJob: Job? = null
    private var stopJob: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile private var stopping = false

    override fun onCreate() {
        super.onCreate()
    }

    override fun onBind(intent: Intent?): IBinder? = super.onBind(intent)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> intent?.let(::startTunnel) ?: stopSelf(startId)
            ACTION_DISCONNECT -> stopTunnel()
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startTunnel(intent: Intent) {
        stopping = false
        if (tunInterface != null) {
            startForegroundCompat(buildNotification(getString(R.string.notification_connecting)))
            return
        }
        ensureChannel()
        startForegroundCompat(buildNotification(getString(R.string.notification_connecting)))

        val identityId = intent.getLongExtra(EXTRA_IDENTITY_ID, 0L)
        val peer = intent.getStringExtra(EXTRA_PEER).orEmpty()
        val autoRescan = intent.getBooleanExtra(EXTRA_AUTO_RESCAN, true)
        val ipv4 = intent.getStringExtra(EXTRA_IPV4).orEmpty()
        val ipv6 = intent.getStringExtra(EXTRA_IPV6).orEmpty()
        if (identityId < 1L || (peer.isBlank() && !autoRescan) || ipv4.isBlank()) {
            TunnelController.onEngineDisconnected("invalid_tunnel_arguments")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        if (!runCatching { AetherNative.nativeAttach(this) }.getOrDefault(false)) {
            TunnelController.onEngineDisconnected("socket_protector_unavailable")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(1280)
            .addAddress(ipv4.substringBefore('/'), 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .addDnsServer("1.0.0.1")
        if (ipv6.isNotBlank()) {
            builder.addAddress(ipv6.substringBefore('/'), 128)
            builder.addRoute("::", 0)
            builder.addDnsServer("2606:4700:4700::1111")
        }

        val pfd = builder.establish()
        if (pfd == null) {
            AetherNative.nativeDetach()
            TunnelController.onEngineDisconnected("tun_establish_failed")
            stopSelf()
            return
        }
        tunInterface = pfd

        if (!autoRescan) {
            startNativeTunnel(identityId, peer, false, pfd.fd)
            return
        }

        // Keep a foreground VPN service alive while validating the cached peer or scanning.
        // The full-route TUN is already active and the Aether protector exempts probe sockets.
        startupJob = serviceScope.launch {
            try {
                val connection = withContext(Dispatchers.IO) {
                    val identity = AetherRuntime.openIdentity(this@DevCopVpnService)
                    val cachedPeerVerified = if (peer.isBlank()) {
                        false
                    } else {
                        try {
                            AetherRuntime.verify(identity, peer)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            false
                        }
                    }
                    val selectedPeer = if (cachedPeerVerified) {
                        peer
                    } else {
                        AetherRuntime.scan(this@DevCopVpnService, "balanced", "both").peer
                    }
                    identity.id to selectedPeer
                }
                if (stopping) return@launch
                Prefs.get(this@DevCopVpnService).lastScannedBest = connection.second
                startNativeTunnel(connection.first, connection.second, true, pfd.fd)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (!stopping) {
                    TunnelController.onEngineDisconnected(failure.message ?: "endpoint_scan_failed", canDisconnect = true)
                    updateNotification(R.string.notification_tunnel_blocked)
                }
            } finally {
                startupJob = null
            }
        }
    }

    private fun startNativeTunnel(identityId: Long, peer: String, autoRescan: Boolean, tunFd: Int) {
        if (stopping) return
        val newEngine = EngineFactory.create()
        engine = newEngine
        val listener = object : EngineListener {
            override fun onConnected(endpoint: String) {
                TunnelController.onEngineConnected(endpoint)
                updateNotification(R.string.notification_connected)
            }

            override fun onReconnecting(reason: String?) {
                if (stopping) return
                TunnelController.onEngineReconnecting(reason)
                updateNotification(R.string.notification_connecting)
            }

            override fun onDisconnected(error: String?) {
                if (stopping) return
                TunnelController.onEngineDisconnected(error ?: "engine_disconnected", canDisconnect = true)
                updateNotification(R.string.notification_tunnel_blocked)
            }

            override fun onStats(bytesUp: Long, bytesDown: Long) {
                TunnelController.onEngineStats(bytesUp, bytesDown)
            }
        }

        if (!newEngine.start(identityId, peer, autoRescan, tunFd, listener)) {
            newEngine.stop()
            engine = null
            TunnelController.onEngineDisconnected("engine_start_failed", canDisconnect = true)
            updateNotification(R.string.notification_tunnel_blocked)
        }
    }

    private fun stopTunnel(revoked: Boolean = false) {
        if (stopJob?.isActive == true) return
        stopping = true
        val pending = startupJob
        pending?.cancel()
        stopJob = serviceScope.launch {
            pending?.let { withTimeoutOrNull(6_000) { it.join() } }
            withContext(Dispatchers.IO) {
                engine?.stop()
            }
            engine = null
            closeTun()
            runCatching { AetherNative.nativeDetach() }
            stopForeground(STOP_FOREGROUND_REMOVE)
            if (revoked) TunnelController.onEngineDisconnected("vpn_revoked")
            else TunnelController.onTunnelStopped()
            stopSelf()
        }
    }

    private fun closeTun() {
        try {
            tunInterface?.close()
        } catch (_: Exception) {
            // already closed
        }
        tunInterface = null
    }

    override fun onRevoke() {
        // Another VPN app took the slot or always-on disabled: stop without retry-looping.
        stopTunnel(revoked = true)
        super.onRevoke()
    }

    override fun onDestroy() {
        stopping = true
        startupJob?.cancel()
        engine?.stop()
        engine = null
        closeTun()
        runCatching { AetherNative.nativeDetach() }
        serviceScope.cancel()
        super.onDestroy()
    }

    // ---- notification ----------------------------------------------------

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val disconnectIntent = Intent(this, DevCopVpnService::class.java)
            .setAction(ACTION_DISCONNECT)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val pending = PendingIntent.getForegroundService(
            this, 1, disconnectIntent, flags,
        )
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(this, 2, openIntent, flags)

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_devcop)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(R.string.notification_action_disconnect),
                    pending,
                ).build(),
            )
            .build()
    }

    private fun updateNotification(textRes: Int) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(getString(textRes)))
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val ACTION_CONNECT = "app.devcop.app.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "app.devcop.app.ACTION_DISCONNECT"
        const val EXTRA_IDENTITY_ID = "identity_id"
        const val EXTRA_PEER = "peer"
        const val EXTRA_AUTO_RESCAN = "auto_rescan"
        const val EXTRA_IPV4 = "ipv4"
        const val EXTRA_IPV6 = "ipv6"
        private const val CHANNEL_ID = "devcop_vpn"
        private const val NOTIFICATION_ID = 4711
    }
}
