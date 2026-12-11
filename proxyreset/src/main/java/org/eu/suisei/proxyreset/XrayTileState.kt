package org.eu.suisei.proxyreset

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.util.AtomicFile
import androidx.annotation.StringRes
import java.io.File

/** The only three things the Quick Settings tile shows: its subtitle and whether it is lit. */
enum class TileStatus(@StringRes val subtitle: Int, val active: Boolean) {
    ON(R.string.tile_on, true),
    OFF(R.string.tile_off, false),
    /** Half set (Xray exited or proxy off), a failed tap, or no way to act. */
    ERROR(R.string.tile_error, false);

    companion object {
        fun of(state: XrayState): TileStatus = when (state) {
            XrayState.ON -> ON
            XrayState.OFF -> OFF
            XrayState.EXITED, XrayState.PROXY_OFF -> ERROR
        }

        /** No root: On while a proxy is set (a tap resets it); Error without WRITE_SECURE_SETTINGS. */
        fun withoutRoot(hasPermission: Boolean, proxySet: Boolean): TileStatus = when {
            !hasPermission -> ERROR
            proxySet -> ON
            else -> OFF
        }
    }
}

/**
 * The tile's last known status, shared between the app and the tile's own process through a
 * small file (SharedPreferences do not reload across processes). A fresh entry lets the tile
 * render without running su again.
 */
object XrayTileState {
    /** How long a stored status counts as current. */
    const val FRESH_MS = 5_000L

    private fun file(context: Context) = AtomicFile(File(context.filesDir, "xray_tile"))

    /** The stored status if it was written in the last [maxAgeMs]. */
    fun read(context: Context, maxAgeMs: Long = Long.MAX_VALUE): TileStatus? = runCatching {
        val (name, at) = file(context).readFully().decodeToString().split('\n')
        val age = SystemClock.elapsedRealtime() - at.toLong()
        TileStatus.valueOf(name).takeIf { age in 0..maxAgeMs }
    }.getOrNull()

    fun write(context: Context, status: TileStatus) {
        val f = file(context)
        val out = runCatching { f.startWrite() }.getOrNull() ?: return
        try {
            out.write("${status.name}\n${SystemClock.elapsedRealtime()}".encodeToByteArray())
            f.finishWrite(out)
        } catch (_: Exception) {
            f.failWrite(out)
        }
    }

    /** Asks the system to bind the tile once so it re-renders. The tile never polls. */
    fun requestUpdate(context: Context) {
        runCatching {
            TileService.requestListeningState(context, ComponentName(context, XrayTileService::class.java))
        }
    }

    /** The app learned the state: hand it to the tile (no extra su), only when it changed. */
    fun publish(context: Context, status: TileStatus) {
        if (read(context) == status) return
        write(context, status)
        requestUpdate(context)
    }
}
