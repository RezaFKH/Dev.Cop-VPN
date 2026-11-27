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
import app.devcop.app.data.SecureStore
import app.devcop.app.engine.EngineFactory
import app.devcop.app.engine.EngineListener
import app.devcop.app.engine.Protector
import app.devcop.app.engine.TunnelEngine
import app.devcop.app.tunnel.TunnelController

/**
 * Foreground VPN service. Owns the TUN fd lifecycle and the native engine.
 *
 * Failure semantics (see docs/feasibility.md §4.3): while the engine is down the
 * TUN stays up with all-zero routes so traffic blackholes instead of leaking —
 * a kill switch, not a silent fallback to plain networking.
 */
class DevCopVpnService : VpnService() {

    private var engine: TunnelEngine? = null
    private var tunInterface: ParcelFileDescriptor? = null
    @Volatile private var stopping = false

    override fun onCreate() {
        super.onCreate()
        activeService = this
    }

    override fun onBind(intent: Intent?): IBinder? = super.onBind(intent)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> startTunnel()
            ACTION_DISCONNECT -> stopTunnel()
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startTunnel() {
        stopping = false
        if (tunInterface != null) { // already running; refresh notification only
            startForegroundCompat(buildNotification(getString(R.string.notification_connecting)))
            return
        }
        ensureChannel()
        startForegroundCompat(buildNotification(getString(R.string.notification_connecting)))

        val secure = SecureStore.get(this)
        val config = secure.load()
        if (config == null) {
            TunnelController.onEngineDisconnected("not_registered")
            stopSelf()
            return
        }

        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(1280)
            .addAddress(config.ipv4.substringBefore('/'), 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("1.1.1.1")
            .addDnsServer("1.0.0.1")

        val ipv6 = config.ipv6.substringBefore('/')
        if (ipv6.isNotBlank()) {
            builder.addAddress(ipv6, 128)
        }
        builder.addRoute("::", 0)
        builder.addDnsServer("2606:4700:4700::1111")

        val pfd = builder.establish()
        if (pfd == null) {
            TunnelController.onEngineDisconnected("tun_establish_failed")
            stopSelf()
            return
        }
        tunInterface = pfd

        val prefs = Prefs.get(this)
        val endpointOverride = prefs.endpointOverride
            .ifBlank { prefs.lastScannedBest.orEmpty() }
            .ifBlank { null }
        val protector = Protector { fd -> protect(fd) }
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
                // Preserve the established TUN if the engine fails. With no packet
                // pump, its full-device routes fail closed until the user disconnects.
                TunnelController.onEngineDisconnected(error ?: "engine_disconnected", canDisconnect = true)
                updateNotification(R.string.notification_tunnel_blocked)
            }

            override fun onStats(bytesUp: Long, bytesDown: Long) {
                TunnelController.onEngineStats(bytesUp, bytesDown)
            }
        }

        // The service retains the ParcelFileDescriptor for the entire tunnel lifetime;
        // the engine adapter must duplicate the fd before pumping packets.
        val started = newEngine.start(
            config = config,
            tunFd = pfd.fd,
            endpointOverride = endpointOverride,
            protector = protector,
            listener = listener,
        )
        if (!started) {
            newEngine.stop()
            engine = null
            // Keep the full-route TUN alive without a packet pump: traffic remains
            // blackholed until the user explicitly disconnects.
            TunnelController.onEngineDisconnected("engine_start_failed", canDisconnect = true)
            updateNotification(R.string.notification_tunnel_blocked)
        }
    }

    private fun stopTunnel() {
        stopping = true
        engine?.stop()
        engine = null
        closeTun()
        stopForeground(STOP_FOREGROUND_REMOVE)
        TunnelController.onTunnelStopped()
        stopSelf()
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
        stopping = true
        engine?.stop()
        engine = null
        closeTun()
        stopForeground(STOP_FOREGROUND_REMOVE)
        TunnelController.onEngineDisconnected("vpn_revoked")
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopping = true
        engine?.stop()
        engine = null
        closeTun()
        if (activeService === this) activeService = null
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
        @Volatile private var activeService: DevCopVpnService? = null

        /** Scan sockets are outside any VPN when no service is active; otherwise exempt via VpnService. */
        fun protectSocket(fd: Int): Boolean = activeService?.protect(fd) ?: true

        const val ACTION_CONNECT = "app.devcop.app.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "app.devcop.app.ACTION_DISCONNECT"
        private const val CHANNEL_ID = "devcop_vpn"
        private const val NOTIFICATION_ID = 4711
    }
}
