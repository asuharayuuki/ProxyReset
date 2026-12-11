package org.eu.suisei.proxyreset

import org.junit.Assert.assertEquals
import org.junit.Test

class TileStatusTest {
    @Test fun rootStatesMapToTileTexts() {
        assertEquals("On", TileStatus.of(XrayState.ON).subtitle)
        assertEquals("Off", TileStatus.of(XrayState.OFF).subtitle)
        assertEquals("Error (01)", TileStatus.of(XrayState.EXITED).subtitle)
        assertEquals("Error (10)", TileStatus.of(XrayState.PROXY_OFF).subtitle)
    }

    @Test fun withoutRoot() {
        assertEquals(TileStatus.NO_PERMISSION, TileStatus.withoutRoot(hasPermission = false, proxySet = true))
        assertEquals(TileStatus.NO_ROOT_PROXY_SET, TileStatus.withoutRoot(hasPermission = true, proxySet = true))
        assertEquals(TileStatus.NO_ROOT, TileStatus.withoutRoot(hasPermission = true, proxySet = false))
    }

    @Test fun targetPrefersTheProxyInUse() {
        assertEquals("10.0.0.1:8080", ProxyEndpoint.target(ProxyEndpoint("10.0.0.1", 8080), "127.0.0.1:1080"))
        assertEquals("127.0.0.1:1080", ProxyEndpoint.target(null, "127.0.0.1:1080"))
        assertEquals("127.0.0.1:2080", ProxyEndpoint.target(null, "bad"))
        assertEquals("127.0.0.1:2080", ProxyEndpoint.target(null, null))
    }
}
