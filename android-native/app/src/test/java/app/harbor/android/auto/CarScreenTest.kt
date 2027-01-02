package app.harbor.android.auto

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarScreenTest {
    @Test fun `the display the car opened Harbor on is the car's`() = assertTrue(CarScreen.isCar(display = 7, launchedOn = 7, carMode = false))

    @Test fun `car mode on a second display is the car's`() = assertTrue(CarScreen.isCar(display = 7, launchedOn = null, carMode = true))

    @Test fun `the phone's own screen never is, even after the car or in car mode`() {
        assertFalse(CarScreen.isCar(display = 0, launchedOn = 7, carMode = false))
        assertFalse(CarScreen.isCar(display = 0, launchedOn = 0, carMode = true))
    }

    @Test fun `another display, such as a desktop, is not the car`() = assertFalse(CarScreen.isCar(display = 3, launchedOn = null, carMode = false))
}
