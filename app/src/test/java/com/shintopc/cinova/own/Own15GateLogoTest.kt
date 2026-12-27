/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.own

import android.app.Activity
import com.shintopc.cinova.FeatureFlags
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.ui.screens.profiles.ProfileSession
import com.shintopc.cinova.ui.theme.AccentTone
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * OWN-15 (owner 2026-11-22: locked profile, app swiped away, unlock hours later: force close, then stuck on the logo;
 * device run 45039700220 showed the logo staying after the PIN): after "Who's watching?" the app opens straight in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Own15GateLogoTest {
    @Test fun flagIsOn() = assertTrue(FeatureFlags.isOn(FeatureFlags.Flag.GATE_SKIPS_LOGO))

    @Test fun openingTheCurrentProfileFromTheGateSkipsTheLogo() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        ProfileSession.chosen.value = false
        ProfileSession.open(activity, Profiles.currentId(activity))
        assertTrue("the gate closes", ProfileSession.chosen.value)
        assertTrue(ProfileSession.passedGate)
        assertFalse("no second logo after the gate", ProfileSession.showLogo())
    }

    @Test fun restartingAfterSelectingAnotherProfileSkipsTheLogo() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        ProfileSession.signOut()
        // Add a second profile so askAtStart is true.
        val other = Profiles.add(activity, "Second", AccentTone.AO)
        Profiles.select(activity, other.id)
        Profiles.passRestart(activity, other.id)
        ProfileSession.decide(activity)
        assertTrue("the gate closes after profile restart", ProfileSession.chosen.value)
        assertTrue("passedGate is set when consumePass succeeds", ProfileSession.passedGate)
        assertFalse("no second logo after selecting another profile", ProfileSession.showLogo())
    }

    @Test fun theAppAsksTheSessionBeforeShowingTheLogo() {
        val app = File("src/main/java/com/shintopc/cinova/ui/screens/MTPlayerApp.kt").readText()
        assertTrue(app.contains("mutableStateOf(com.shintopc.cinova.ui.screens.profiles.ProfileSession.showLogo())"))
        val ui = File("src/main/java/com/shintopc/cinova/ui/screens/profiles/ProfileUi.kt").readText()
        assertTrue("open never throws to the gate", ui.contains("CrashLog.nonFatal(\"ProfileSession.open\", t)"))
    }
}
