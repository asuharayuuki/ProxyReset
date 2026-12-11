package org.eu.suisei.proxyreset

import android.content.Context
import java.io.IOException

/**
 * Root mode: controls Xray and the proxy together, like Honoka's Xray switch.
 * Every call runs su; call off the main thread.
 */
class XrayController(context: Context, private val proxies: ProxyRepository) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun config(): XrayConfig = XrayConfig(
        startCommand = prefs.getString(KEY_START, null) ?: XrayConfig.DEFAULT_START,
        stopCommand = prefs.getString(KEY_STOP, null).orEmpty(),
        stateCommand = prefs.getString(KEY_STATE, null).orEmpty(),
        processName = prefs.getString(KEY_PROCESS, null) ?: XrayConfig.DEFAULT_PROCESS,
    )

    fun save(config: XrayConfig): Boolean = prefs.edit()
        .putString(KEY_START, config.startCommand)
        .putString(KEY_STOP, config.stopCommand)
        .putString(KEY_STATE, config.stateCommand)
        .putString(KEY_PROCESS, config.processName.trim())
        .commit()

    /** Null when su did not answer (root lost or denied). */
    fun status(target: String): XrayState? {
        val r = RootShell.run(XrayScripts.status(config()), timeoutSeconds = 20)
        return XrayScripts.parseStatus(r.stdout, target)
    }

    /** [before] is null when su did not answer; then nothing was run. */
    class Toggle(val before: XrayState?, val result: Result<Unit>)

    /** Like Honoka's Xray switch: connected -> turn off; anything else (off, exited, half set) -> turn on. */
    fun toggle(target: String): Toggle {
        val endpoint = ProxyEndpoint.parse(target)
        val state = status(endpoint?.toString() ?: target)
        val result = when {
            state == null -> Result.failure(IllegalStateException("Root unavailable"))
            state == XrayState.ON -> turnOff()
            endpoint == null -> Result.failure(IllegalArgumentException("Enter a valid host:port (port 1–65535)"))
            else -> turnOn(endpoint)
        }
        return Toggle(state, result)
    }

    fun turnOn(endpoint: ProxyEndpoint): Result<Unit> =
        run(XrayScripts.on(config(), endpoint.toString())).mapCatching { proxies.awaitApplied(endpoint).getOrThrow() }

    fun turnOff(): Result<Unit> =
        run(XrayScripts.off(config())).mapCatching { proxies.awaitApplied(null).getOrThrow() }

    fun setProxy(endpoint: ProxyEndpoint): Result<Unit> =
        run(XrayScripts.setProxy(endpoint.toString())).mapCatching { proxies.awaitApplied(endpoint).getOrThrow() }

    private fun run(script: String): Result<Unit> {
        val r = RootShell.run(script)
        if (r.isSuccess) return Result.success(Unit)
        val message = when {
            r.stderr == "timeout" -> "Timed out"
            r.exitCode == RootShell.NOT_RUN -> "Root unavailable"
            else -> (r.stdout.lineSequence().lastOrNull { it.isNotBlank() }
                ?: r.stderr.lineSequence().firstOrNull { it.isNotBlank() }
                ?: "Command failed (exit ${r.exitCode})").trim()
        }
        return Result.failure(IOException(message))
    }

    private companion object {
        const val PREFS = "anywhere_proxy_prefs"
        const val KEY_START = "xray_start_command"
        const val KEY_STOP = "xray_stop_command"
        const val KEY_STATE = "xray_state_command"
        const val KEY_PROCESS = "xray_process_name"
    }
}
