package org.eu.suisei.proxyreset

import android.content.Context
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Quick Settings tile for the same switch as the home screen, like Honoka's Xray tile.
 *
 * Nothing runs in the background: the tile is an active tile, so the system binds it only when
 * it is tapped or when the app asks it to re-render (never just because the panel opened).
 * It lives in its own `:tile` process, which exits once the system unbinds it and no work is left.
 */
class XrayTileService : TileService() {

    private var listening = false

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onTileAdded() {
        super.onTileAdded()
        XrayTileState.requestUpdate(this)
    }

    override fun onStartListening() {
        super.onStartListening()
        listening = true
        if (busy.get()) {
            render(null, applying = true)
            return
        }
        val fresh = XrayTileState.read(this, XrayTileState.FRESH_MS)
        if (fresh != null) render(fresh) else work(flip = false)
    }

    override fun onStopListening() {
        listening = false
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }

    override fun onDestroy() {
        listening = false
        if (instance === this) instance = null
        super.onDestroy()
        exitWhenIdle()
    }

    private fun toggle() {
        when {
            // A tap binds the tile and starts a status check first; run the toggle right after it.
            busy.get() && !flipping -> flipQueued = true
            busy.get() -> return
            else -> work(flip = true)
        }
        render(null, applying = true)
    }

    /** Toggles, or only reads the status, on the worker thread. Main thread only. */
    private fun work(flip: Boolean) {
        busy.set(true)
        flipping = flip
        val app = applicationContext
        worker.execute {
            val status = runCatching { if (flip) flip(app) else query(app) }.getOrDefault(TileStatus.FAILED)
            XrayTileState.write(app, status)
            main.post {
                busy.set(false)
                flipping = false
                val tile = instance
                if (flipQueued) {
                    flipQueued = false
                    if (tile != null) {
                        tile.work(flip = true)
                        return@post
                    }
                }
                // Unbound meanwhile: ask for one more bind, which renders the stored status.
                if (tile != null && tile.listening) tile.render(status) else XrayTileState.requestUpdate(app)
                exitWhenIdle()
            }
        }
    }

    private fun render(status: TileStatus?, applying: Boolean = false) {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(this, R.drawable.ic_xray)
        tile.label = getString(R.string.xray_tile_label)
        if (status != null) tile.state = if (status.active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        val text = if (applying) APPLYING else status?.subtitle
        tile.subtitle = text
        tile.stateDescription = text
        tile.updateTile()
    }

    companion object {
        private const val APPLYING = "Applying…"

        // Touched on the main thread only, except busy, which exitWhenIdle also reads there.
        private val busy = AtomicBoolean(false)
        private var flipping = false
        private var flipQueued = false
        private val worker = Executors.newSingleThreadExecutor()
        private val main = Handler(Looper.getMainLooper())
        private var instance: XrayTileService? = null

        private fun target(context: Context, current: ProxyEndpoint?): String =
            ProxyEndpoint.target(
                current,
                context.getSharedPreferences("anywhere_proxy_prefs", Context.MODE_PRIVATE).getString("target_proxy", null),
            )

        /** One su call with root; without root, only the proxy setting is read. */
        private fun query(context: Context): TileStatus {
            val proxies = ProxyRepository(context)
            val current = proxies.current()
            val state = XrayController(context, proxies).status(target(context, current))
            return state?.let(TileStatus::of) ?: TileStatus.withoutRoot(proxies.hasPermission(), current != null)
        }

        /** Same as the home switch: root toggles Xray; without root it only resets the proxy. */
        private fun flip(context: Context): TileStatus {
            val proxies = ProxyRepository(context)
            val xray = XrayController(context, proxies)
            val target = target(context, proxies.current())
            val toggle = xray.toggle(target)
            if (toggle.before == null) {
                if (!proxies.hasPermission()) return TileStatus.NO_PERMISSION
                return if (proxies.setAndVerify(null).isSuccess) TileStatus.NO_ROOT else TileStatus.FAILED
            }
            val after = xray.status(target) ?: return TileStatus.FAILED
            // A failed command only matters if it did not leave Xray running (as in Honoka).
            return if (toggle.result.isFailure && after != XrayState.ON) TileStatus.FAILED else TileStatus.of(after)
        }

        /** Ends the `:tile` process once the system has unbound the tile and no work is left. */
        private fun exitWhenIdle() {
            main.postDelayed({
                if (instance == null && !busy.get()) Process.killProcess(Process.myPid())
            }, 1_000)
        }
    }
}
