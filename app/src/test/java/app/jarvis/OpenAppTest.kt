package app.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenAppTest {
    private val apps = listOf("YouTube", "YouTube Music", "Play Store", "WhatsApp", "Chrome")

    @Test fun saidNamesFindApps() {
        assertEquals("YouTube", pickApp("youtube", apps))
        assertEquals("YouTube", pickApp("you tube", apps))
        assertEquals("Play Store", pickApp("playstore", apps))
        assertEquals("YouTube Music", pickApp("music", apps))
        assertNull(pickApp("spotify", apps))
    }

    @Test fun commandsWithoutAnApi() {
        assertEquals(Action.OpenApp("YouTube"), parseCommand("Jarvis, open YouTube"))
        assertEquals(Action.OpenApp("camera"), parseCommand("launch the camera app"))
        assertEquals(Action.WebSearch("cricket score"), parseCommand("search for cricket score"))
    }
}
