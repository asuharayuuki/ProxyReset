package org.eu.suisei.proxyreset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayScriptsTest {
    private val target = "127.0.0.1:2080"

    @Test fun defaultStateNeedsProxyAndProcess() {
        assertEquals(XrayState.ON, XrayScripts.parseStatus("PROXY=127.0.0.1:2080\nPID=1234\n", target))
        assertEquals(XrayState.EXITED, XrayScripts.parseStatus("PROXY=127.0.0.1:2080\nPID=\n", target))
        assertEquals(XrayState.PROXY_OFF, XrayScripts.parseStatus("PROXY=:0\nPID=1234\n", target))
        assertEquals(XrayState.OFF, XrayScripts.parseStatus("PROXY=null\nPID=\n", target))
        assertEquals(XrayState.OFF, XrayScripts.parseStatus("PROXY=10.0.0.1:8080\nPID=\n", target))
    }

    @Test fun customStateCommandDecides() {
        assertEquals(XrayState.ON, XrayScripts.parseStatus("PROXY=null\nPID=\nCUSTOM=0\n", target))
        assertEquals(XrayState.OFF, XrayScripts.parseStatus("PROXY=127.0.0.1:2080\nPID=1\nCUSTOM=1\n", target))
    }

    @Test fun noReportWhenSuFailed() {
        assertNull(XrayScripts.parseStatus("", target))
        assertNull(XrayScripts.parseStatus("Permission denied\n", target))
    }

    @Test fun quotingKeepsArgumentsLiteral() {
        assertEquals("'a'\\''b'", XrayScripts.quote("a'b"))
        assertEquals("'\$(rm -rf /)'", XrayScripts.quote("\$(rm -rf /)"))
    }

    @Test fun customCommandsCannotReadTheScript() {
        val c = XrayConfig(startCommand = "cat", stopCommand = "read x", stateCommand = "true")
        assertTrue(XrayScripts.on(c, target).contains("{\ncat\n} </dev/null"))
        assertTrue(XrayScripts.off(c).contains("{\nread x\n} </dev/null"))
        assertTrue(XrayScripts.status(c).contains("{\ntrue\n} </dev/null"))
    }

    @Test fun proxyIsQuotedAndVerified() {
        val script = XrayScripts.on(XrayConfig(), target)
        assertTrue(script.contains("settings put global http_proxy '127.0.0.1:2080'"))
        assertTrue(script.contains("= '127.0.0.1:2080' ]"))
    }

    @Test fun failuresAreReportedAsCodes() {
        val on = XrayScripts.on(XrayConfig(), target)
        assertTrue(on.contains("echo \"ERR=not_started\"; exit 1"))
        assertTrue(on.contains("echo \"ERR=exited\"; exit 1"))
        assertTrue(on.contains("echo \"ERR=proxy_not_set\"; exit 1"))
        assertTrue(XrayScripts.off(XrayConfig()).contains("echo \"ERR=not_stopped\"; exit 1"))
        assertEquals(ScriptError.EXITED, XrayScripts.parseError("some output\nERR=exited\n"))
        assertNull(XrayScripts.parseError("ERR=unknown\n"))
        assertNull(XrayScripts.parseError("Permission denied\n"))
    }
}
