package org.eu.suisei.proxyreset

/** User-configurable Xray control, as in Honoka's Xray switch. */
data class XrayConfig(
    val startCommand: String = DEFAULT_START,
    /** Runs before the built-in stop (SIGTERM, then SIGKILL of [processName]). */
    val stopCommand: String = "",
    /** Exit code 0 = connected. Blank: proxy is the target and [processName] is running. */
    val stateCommand: String = "",
    val processName: String = DEFAULT_PROCESS,
) {
    val process: String get() = processName.trim().ifEmpty { DEFAULT_PROCESS }

    companion object {
        const val DEFAULT_START =
            "/system/bin/setsid -d /data/local/tmp/xray/xray run -c /data/local/tmp/xray/config.json </dev/null >/dev/null 2>&1 &"
        const val DEFAULT_PROCESS = "xray"
        private val PROCESS = Regex("^[A-Za-z0-9._\\-]{1,64}$")

        fun isValidProcessName(value: String) = value.isBlank() || PROCESS.matches(value.trim())
    }
}

/** Why a root script failed; the script prints `ERR=<code>` and the app shows it in its own language. */
enum class ScriptError(val code: String) {
    NOT_STARTED("not_started"),
    EXITED("exited"),
    PROXY_NOT_SET("proxy_not_set"),
    NOT_STOPPED("not_stopped"),
}

/** What the root status check found. */
enum class XrayState {
    /** Proxy set to the target and the process running (or the custom state command succeeded). */
    ON,
    /** Proxy still set, but the process is gone. */
    EXITED,
    /** Process running, but the proxy is not set. */
    PROXY_OFF,
    OFF,
}

/**
 * Shell scripts for the root mode. Pure string building, so it is unit tested.
 * Custom commands run inside `{ ...; } </dev/null`, so they cannot read the rest of the
 * script from su's stdin.
 */
object XrayScripts {

    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun group(command: String) = "{\n$command\n} </dev/null"

    /** Polls [test] for up to [tenths]/10 seconds; ends with the test's own status. */
    private fun waitUntil(test: String, tenths: Int) = """
        |i=0
        |while [ ${'$'}i -lt $tenths ]; do
        |  $test && break
        |  sleep 0.1 2>/dev/null || sleep 1
        |  i=${'$'}((i + 1))
        |done
        |$test
    """.trimMargin()

    private fun up(c: XrayConfig) = "[ -n \"\$(pidof ${quote(c.process)})\" ]"
    private fun down(c: XrayConfig) = "[ -z \"\$(pidof ${quote(c.process)})\" ]"

    /** The custom stop command first; the SIGTERM -> SIGKILL fallback always follows. */
    private fun stop(c: XrayConfig) = buildString {
        if (c.stopCommand.isNotBlank()) appendLine(group(c.stopCommand))
        val proc = quote(c.process)
        appendLine("p=\$(pidof $proc); [ -n \"\$p\" ] && kill \$p 2>/dev/null")
        appendLine(waitUntil(down(c), 30))
        appendLine("p=\$(pidof $proc); [ -n \"\$p\" ] && kill -9 \$p 2>/dev/null")
        appendLine(waitUntil(down(c), 10))
    }

    private const val CLEAR_PROXY = "settings put global http_proxy :0"

    private fun fail(e: ScriptError) = "echo \"ERR=${e.code}\"; exit 1"

    /** The error a failed script reported, if it printed one. */
    fun parseError(output: String): ScriptError? = output.lineSequence()
        .lastOrNull { it.startsWith("ERR=") }
        ?.let { line -> ScriptError.entries.firstOrNull { it.code == line.removePrefix("ERR=").trim() } }

    /** Restarts Xray and sets the proxy; success means the process is still alive after a grace period. */
    fun on(c: XrayConfig, proxy: String): String {
        val px = quote(proxy)
        return """
            |${stop(c)}
            |${group(c.startCommand)}
            |${waitUntil(up(c), 30)} || { $CLEAR_PROXY; ${fail(ScriptError.NOT_STARTED)}; }
            |sleep 1
            |${up(c)} || { $CLEAR_PROXY; ${fail(ScriptError.EXITED)}; }
            |settings put global http_proxy $px
            |[ "${'$'}(settings get global http_proxy)" = $px ] || { ${fail(ScriptError.PROXY_NOT_SET)}; }
        """.trimMargin()
    }

    /** Clears the proxy, then stops Xray. */
    fun off(c: XrayConfig): String = """
        |$CLEAR_PROXY
        |${stop(c)}
        |${down(c)} || { ${fail(ScriptError.NOT_STOPPED)}; }
    """.trimMargin()

    /** Sets only the proxy (changing the address while connected). */
    fun setProxy(proxy: String): String {
        val px = quote(proxy)
        return """
            |settings put global http_proxy $px
            |[ "${'$'}(settings get global http_proxy)" = $px ] || { ${fail(ScriptError.PROXY_NOT_SET)}; }
        """.trimMargin()
    }

    /** Prints PROXY=, PID= and (with a custom state command) CUSTOM=<exit code>. */
    fun status(c: XrayConfig): String = buildString {
        appendLine("echo \"PROXY=\$(settings get global http_proxy)\"")
        appendLine("echo \"PID=\$(pidof ${quote(c.process)})\"")
        if (c.stateCommand.isNotBlank()) {
            appendLine("${group(c.stateCommand)} >/dev/null 2>&1")
            appendLine("echo \"CUSTOM=\$?\"")
        }
    }

    /** Reads the output of [status]. Null if it is not a status report (e.g. su failed). */
    fun parseStatus(output: String, target: String): XrayState? {
        val values = output.lineSequence()
            .mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it) to line.substring(it + 1).trim() } }
            .toMap()
        val proxy = values["PROXY"] ?: return null
        val running = values["PID"].orEmpty().isNotEmpty()
        values["CUSTOM"]?.let { return if (it == "0") XrayState.ON else XrayState.OFF }
        val proxySet = proxy == target
        return when {
            proxySet && running -> XrayState.ON
            proxySet -> XrayState.EXITED
            running -> XrayState.PROXY_OFF
            else -> XrayState.OFF
        }
    }
}
