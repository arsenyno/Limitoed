package com.pixelclawd.overlay

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.N)
class ClawdTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        if (isOverlayServiceRunning()) {
            stopService(Intent(this, ClawdOverlayService::class.java))
            setTileActive(false)
        } else {
            if (!Settings.canDrawOverlays(this)) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                openActivityAndCollapseCompat(permIntent)
                return
            }
            val cfg = ClawdConfigStore.load(this)
            val svc = Intent(this, ClawdOverlayService::class.java).apply {
                putExtra("theme", cfg.theme)
                putExtra("customColorHex", cfg.customColorHex)
                putExtra("vibrationEnabled", cfg.vibrationEnabled)
                putExtra("vibTapMs", cfg.vibTapMs)
                putExtra("vibBounceMs", cfg.vibBounceMs)
                putExtra("vibPetMs", cfg.vibPetMs)
                putExtra("pixelSize", cfg.pixelSize)
                putExtra("gravity", cfg.gravity)
                putExtra("selectedHat", cfg.selectedHat)
                putExtra("hatOffsetX", cfg.hatOffsetX)
                putExtra("hatOffsetY", cfg.hatOffsetY)
                putExtra("landingDurationMs", cfg.landingDurationMs)
                putExtra("autoJumpIntervalSec", cfg.autoJumpIntervalSec)
                putExtra("jumpHeightMinPx", cfg.jumpHeightMinPx)
                putExtra("jumpHeightMaxPx", cfg.jumpHeightMaxPx)
                putExtra("lookDirectionIntervalSec", cfg.lookDirectionIntervalSec)
                putExtra("walkSwitchIntervalSec", cfg.walkSwitchIntervalSec)
                putExtra("walkSpeedPx", cfg.walkSpeedPx)
                putExtra("phrasesEnabled", cfg.phrasesEnabled)
                putExtra("idlePhraseIntervalSec", cfg.idlePhraseIntervalSec)
                putExtra("phraseShowDurationSec", cfg.phraseShowDurationSec)
                putExtra("newPhysicsEnabled", cfg.newPhysicsEnabled)
                putExtra("noclipSpeedThreshold", cfg.noclipSpeedThreshold)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc)
            } else {
                startService(svc)
            }
            setTileActive(true)
        }
    }

    private fun openActivityAndCollapseCompat(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTileState() {
        setTileActive(isOverlayServiceRunning())
    }

    private fun setTileActive(active: Boolean) {
        val tile = qsTile ?: return
        tile.label = "Клодик"
        val icoId = resources.getIdentifier("settings_ico", "drawable", packageName)
        tile.icon = Icon.createWithResource(this, if (icoId != 0) icoId else R.drawable.app_logo)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (active) "На экране" else "Выключен"
        }
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    private fun isOverlayServiceRunning(): Boolean {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        return am.getRunningServices(Int.MAX_VALUE).any {
            it.service.className == ClawdOverlayService::class.java.name
        }
    }

    companion object {
        fun requestTileRefresh(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    requestListeningState(context, ComponentName(context, ClawdTileService::class.java))
                } catch (_: Throwable) {
                }
            }
        }
    }
}
