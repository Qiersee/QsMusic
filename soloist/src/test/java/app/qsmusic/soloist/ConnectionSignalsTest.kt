package app.qsmusic.soloist

import org.junit.Assert.*
import org.junit.Test

class ConnectionSignalsTest {
    @Test fun stripsTerminalColors() {
        val line = ConnectionSignals.clean("ZeroConf service on port \u001b[32m1234\u001b[0m path /zc\u001b[0m")
        assertEquals(1234 to "/zc", ConnectionSignals.endpoint(line))
    }

    @Test fun requiresLocalSocketAndValidEndpoint() {
        assertNull(ConnectionSignals.socket("websocket server listening on 0.0.0.0:80"))
        assertEquals(8765, ConnectionSignals.socket("websocket server listening on 127.0.0.1:8765"))
        assertNull(ConnectionSignals.endpoint("ZeroConf service on port 65536 path /"))
        assertNull(ConnectionSignals.endpoint("ZeroConf service on port 1 path invalid"))
    }

    @Test fun waitsForBothSignals() {
        assertFalse(ConnectionSignals.canPair(true, null, "QsMusic"))
        assertFalse(ConnectionSignals.canPair(true, false, null))
        assertFalse(ConnectionSignals.canPair(false, false, "QsMusic"))
        assertFalse(ConnectionSignals.canPair(true, true, "QsMusic"))
        assertTrue(ConnectionSignals.canPair(true, false, "QsMusic (2)"))
    }

    @Test fun distinguishesNetworkErrors() {
        assertEquals(6, ConnectionSignals.networkError("CURL error: 6"))
        assertEquals(7, ConnectionSignals.networkError("CURL error: 7"))
        assertNull(ConnectionSignals.networkError("CURL error: 60"))
    }
}
