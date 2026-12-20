package app.qsmusic.core.data.player

import org.junit.Assert.*
import org.junit.Test

class DeviceTimingTest {
    @Test fun automaticByDefault() {
        for (kind in OutputKind.values()) {
            assertNull(savedTiming(kind, null, 0))
            assertEquals(0L, DeviceTiming("", kind, "", null).offsetMs)
        }
    }

    @Test fun inheritBluetoothDelayOnlyUntilExplicitReset() {
        assertEquals(-150, savedTiming(OutputKind.Bluetooth, null, 150))
        assertNull(savedTiming(OutputKind.Wired, null, 150))
        assertNull(savedTiming(OutputKind.Bluetooth, Int.MIN_VALUE, 150))
        assertEquals(0, savedTiming(OutputKind.Bluetooth, 0, 150))
    }

    @Test fun signedOverridesAreBounded() {
        assertEquals(500, savedTiming(OutputKind.Bluetooth, 700, 150))
        assertEquals(-500, savedTiming(OutputKind.Usb, -700, 0))
        assertEquals(20, savedTiming(OutputKind.Wired, 20, 0))
    }

    @Test fun bluetoothIdentitySurvivesProfileAndNameChanges() {
        val first = timingKey(OutputKind.Bluetooth, 8, "AB:01", "Headphones")
        assertEquals(first, timingKey(OutputKind.Bluetooth, 26, "ab:01", "Other"))
        assertNotEquals(first, timingKey(OutputKind.Bluetooth, 8, "AB:02", "Headphones"))
        assertTrue(first.matches(Regex("[0-9a-f]{64}")))
    }

    @Test fun fallbackUsesNameWithinOutputKind() {
        assertEquals(timingKey(OutputKind.Usb, 22, "/dev/bus/usb/001", "DAC"),
            timingKey(OutputKind.Usb, 22, "/dev/bus/usb/004", "dac"))
        assertNotEquals(timingKey(OutputKind.Bluetooth, 8, "02:00:00:00:00:00", "A"),
            timingKey(OutputKind.Bluetooth, 8, "", "B"))
    }
}
