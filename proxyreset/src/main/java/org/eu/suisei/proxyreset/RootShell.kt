package org.eu.suisei.proxyreset

import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Runs shell scripts through `su`. Each call starts a short-lived su process that exits when
 * the script ends, so nothing stays resident. Call off the main thread.
 */
object RootShell {

    data class Result(val exitCode: Int, val stdout: String, val stderr: String) {
        val isSuccess: Boolean get() = exitCode == 0
    }

    /** Exit code used when su could not be started or the script timed out. */
    const val NOT_RUN = -1

    fun run(script: String, timeoutSeconds: Long = 60): Result {
        val process = try {
            ProcessBuilder("su").start()
        } catch (e: Exception) {
            return Result(NOT_RUN, "", e.message ?: "su not found")
        }
        val out = StringBuilder()
        val err = StringBuilder()
        val outReader = thread(name = "su-out") {
            runCatching { process.inputStream.bufferedReader().forEachLine { out.appendLine(it) } }
        }
        val errReader = thread(name = "su-err") {
            runCatching { process.errorStream.bufferedReader().forEachLine { err.appendLine(it) } }
        }
        return try {
            runCatching {
                process.outputStream.bufferedWriter().use { w ->
                    w.write(script)
                    w.newLine()
                    w.write("exit")
                    w.newLine()
                }
            }
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroy()
                return Result(NOT_RUN, out.toString(), "timeout")
            }
            outReader.join(1000)
            errReader.join(1000)
            Result(process.exitValue(), out.toString(), err.toString())
        } catch (e: Exception) {
            process.destroy()
            Result(NOT_RUN, out.toString(), e.message ?: "error")
        }
    }

    /** True only when su really grants uid 0. */
    fun isAvailable(): Boolean {
        val r = run("id", timeoutSeconds = 20)
        return r.isSuccess && r.stdout.contains("uid=0")
    }
}
