package app.harbor.android.ui.manga

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressTest {
    @Test fun knowsAddressesThatMeanThisDevice() {
        for (a in listOf("http://127.0.0.1:4567", "127.0.0.1:4567/", "localhost:4567", "HTTP://LocalHost", "0.0.0.0:4567", "http://[::1]:4567")) assertTrue(a, thisDevice(a))
        for (a in listOf("http://192.168.1.10:4567", "localhost.example.com", "127.example.com", "10.0.0.1", "")) assertFalse(a, thisDevice(a))
    }
}
