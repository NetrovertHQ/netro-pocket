package com.netrovert.pocket

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = PocketApp::class, sdk = [34])
class LogoTest {
    @Test fun decodesGeckoTerminalPng() {
        val f = File("/workspace/pocket-upgrade-probe/trump.png")
        if (!f.exists()) return
        val b = LogoLoader.decode(f.readBytes())
        assertNotNull(b); println("decoded " + b!!.width + "x" + b.height)
        assertTrue(b.width <= 250)
    }
    @Test fun parsesLogoUrl() {
        assertEquals("https://assets.geckoterminal.com/abc", logoUrl(org.json.JSONObject("""{"image_url":"https://assets.geckoterminal.com/abc"}""")))
        assertNull(logoUrl(org.json.JSONObject("""{"image_url":null}""")))
    }
}
