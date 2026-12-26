package ir.zamansaz.pro.vpn

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ir.zamansaz.pro.MainActivity

class ZurvanVpnTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val snap = VpnRuntimeBus.state.value
        if (snap.status == VpnStatus.CONNECTED || snap.status == VpnStatus.CONNECTING) {
            val stopIntent = Intent(this, ZurvanVpnService::class.java).apply {
                action = ZurvanVpnService.ACTION_STOP
            }
            startService(stopIntent)
            refreshTile()
            return
        }

        // Check if VPN consent is already granted
        val prep = VpnService.prepare(this)
        if (prep != null) {
            // Need interactive permission grant: open Zurvan
            val openApp = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = android.app.PendingIntent.getActivity(
                    this, 9021, openApp,
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(openApp)
            }
            return
        }

        val repo = VpnRepository(this)
        val servers = repo.loadServers()
        val selectedId = repo.loadSelectedServerId()
        val target = servers.firstOrNull { it.id == selectedId } ?: servers.firstOrNull()
        if (target == null) {
            val openApp = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = android.app.PendingIntent.getActivity(
                    this, 9022, openApp,
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(openApp)
            }
            return
        }

        val settings = repo.loadSettings()
        val pool = if (settings.autoFailoverEnabled) servers else emptyList()
        val configJson = SingBoxConfigGenerator.buildConfig(target, settings, pool)
        val failoverCount = if (settings.autoFailoverEnabled && servers.size >= 2) servers.size.coerceAtMost(8) else 1

        val startIntent = Intent(this, ZurvanVpnService::class.java).apply {
            action = ZurvanVpnService.ACTION_START
            putExtra(ZurvanVpnService.EXTRA_CONFIG_JSON, configJson)
            putExtra(ZurvanVpnService.EXTRA_SERVER_ID, target.id)
            putExtra(ZurvanVpnService.EXTRA_SERVER_NAME, target.name)
            putExtra(ZurvanVpnService.EXTRA_FAILOVER_COUNT, failoverCount)
            if (settings.bypassIranApps) {
                putStringArrayListExtra(ZurvanVpnService.EXTRA_BYPASS_PACKAGES, ArrayList(settings.bypassedPackages))
            }
            putExtra(ZurvanVpnService.EXTRA_DNSTT_ENABLED, settings.dnsttEnabled)
            putExtra(ZurvanVpnService.EXTRA_DNSTT_RESOLVER, settings.dnsttResolver)
            putExtra(ZurvanVpnService.EXTRA_DNSTT_DOMAIN, settings.dnsttDomain)
            putExtra(ZurvanVpnService.EXTRA_DNSTT_PUBKEY, settings.dnsttPubKey)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(startIntent)
        } else {
            startService(startIntent)
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val snap = VpnRuntimeBus.state.value
        tile.label = "فیلترشکن Zurvan"
        when (snap.status) {
            VpnStatus.CONNECTED -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = snap.activeServerName.ifBlank { "متصل" }
                }
            }
            VpnStatus.CONNECTING, VpnStatus.TESTING -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "در حال اتصال..."
                }
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "قطع"
                }
            }
        }
        tile.updateTile()
    }
}
