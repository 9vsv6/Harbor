package app.harbor.android.data

import org.junit.Assert.*
import org.junit.Test

class ProfileSecurityTest {
    @Test fun pinHashesUseIndependentSalts() {
        val first = ProfilePins.hash("0123")
        val second = ProfilePins.hash("0123")
        assertNotEquals(first, second)
        assertTrue(ProfilePins.verify("0123", first))
        assertTrue(ProfilePins.verify("0123", second))
        assertFalse(ProfilePins.verify("1230", first))
    }

    @Test fun corruptHashesFailClosed() {
        listOf("", "bad", ":", "x:y", "AA==:AA==").forEach { hash -> assertFalse(ProfilePins.verify("0123", hash)) }
    }

    @Test fun onlyFourAsciiDigitsCanProtectAProfile() {
        listOf("123", "12345", "abcd", "１２３４").forEach { pin ->
            assertTrue(runCatching { ProfilePins.hash(pin) }.isFailure)
        }
    }
}
