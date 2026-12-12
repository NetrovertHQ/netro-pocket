package com.netrovert.pocket

import androidx.core.content.FileProvider
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The share card renders a PNG with the fox-ear mark and the FileProvider in the manifest can hand it to the share sheet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = PocketApp::class, sdk = [34])
class ShareCardTest {
    @Test fun rendersAndShares() {
        val ctx = RuntimeEnvironment.getApplication()
        val f = ShareCard.render(ctx, "My best trade · BONK", "+142%", "+$310.22 realized", "Realized on one token: what I sold it for minus what it cost me (average cost).", 1)
        assertTrue(f.exists() && f.length() > 1000)
        System.getenv("SHARE_CARD_OUT")?.let { f.copyTo(java.io.File(it), overwrite = true) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".share", f)
        assertEquals("content", uri.scheme)
    }
}
