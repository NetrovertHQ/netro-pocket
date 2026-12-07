package com.netrovert.pocket

import android.app.Application
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Opens MainActivity the way the launcher does, so a crash on the launch path fails a test instead of a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(application = PocketApp::class, sdk = [26, 30, 34, 36])
class LaunchTest {
    @Test fun opensOnCleanInstall() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        c.get().finish()
    }
}
