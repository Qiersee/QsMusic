package app.qsmusic.soloist

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class LocalControlTest {
    @Test fun acceptsOnlyLocalPortNumbersAndClearsStaleFiles() {
        val dir = Files.createTempDirectory("soloist-port").toFile()
        try {
            val port = File(dir, "ws.port")
            for (bad in listOf("0","65536","example.org:80","127.0.0.1:80","12\n34","0".repeat(100))) {
                port.writeText(bad)
                assertNull(LocalControl.port(dir))
            }
            port.writeText("43122\n")
            assertEquals(43122, LocalControl.port(dir))
            val addr = File(dir,"ws.addr").apply { writeText("127.0.0.1") }
            val session = File(dir,"session").apply { writeText("keep") }
            LocalControl.clear(dir)
            assertNull(LocalControl.port(dir))
            assertFalse(addr.exists())
            assertTrue(session.isFile)
        } finally { dir.deleteRecursively() }
    }
}
