package com.dinsplayer.app.features.onboarding

import com.dinsplayer.app.features.mobile.TAB_BERANDA
import com.dinsplayer.app.features.mobile.TAB_LIVETV
import com.dinsplayer.app.features.mobile.TAB_LOKAL
import com.dinsplayer.app.features.mobile.TAB_PLAYLIST
import com.dinsplayer.app.features.mobile.TAB_SETELAN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingStateTest {

    @Test
    fun initialSetupShowsOnlyAfterPrefsLoadAndNeverBlocksPendingShareImport() {
        assertFalse(
            shouldShowInitialSetup(
                prefsLoaded = false,
                initialSetupDone = false,
                hasPendingImport = false,
            )
        )
        assertTrue(
            shouldShowInitialSetup(
                prefsLoaded = true,
                initialSetupDone = false,
                hasPendingImport = false,
            )
        )
        assertFalse(
            shouldShowInitialSetup(
                prefsLoaded = true,
                initialSetupDone = true,
                hasPendingImport = false,
            )
        )
        assertFalse(
            shouldShowInitialSetup(
                prefsLoaded = true,
                initialSetupDone = false,
                hasPendingImport = true,
            )
        )
    }

    @Test
    fun menuTutorialWaitsForSetupAndSuppressionGuardsAndTracksEachTabOnce() {
        assertNull(
            activeMenuTutorial(
                prefsLoaded = false,
                initialSetupDone = true,
                hasPendingImport = false,
                hasBlockingDialog = false,
                effectiveTab = TAB_BERANDA,
                seenKeys = emptySet(),
            )
        )
        assertNull(
            activeMenuTutorial(
                prefsLoaded = true,
                initialSetupDone = false,
                hasPendingImport = false,
                hasBlockingDialog = false,
                effectiveTab = TAB_BERANDA,
                seenKeys = emptySet(),
            )
        )
        assertNull(
            activeMenuTutorial(
                prefsLoaded = true,
                initialSetupDone = true,
                hasPendingImport = true,
                hasBlockingDialog = false,
                effectiveTab = TAB_PLAYLIST,
                seenKeys = emptySet(),
            )
        )
        assertNull(
            activeMenuTutorial(
                prefsLoaded = true,
                initialSetupDone = true,
                hasPendingImport = false,
                hasBlockingDialog = true,
                effectiveTab = TAB_LIVETV,
                seenKeys = emptySet(),
            )
        )

        val expectedTabs = listOf(
            TAB_BERANDA to TutorialTarget.BERANDA,
            TAB_LOKAL to TutorialTarget.LOKAL,
            TAB_LIVETV to TutorialTarget.LIVETV,
            TAB_PLAYLIST to TutorialTarget.PLAYLIST,
            TAB_SETELAN to TutorialTarget.SETELAN,
        )
        expectedTabs.forEach { (tab, target) ->
            assertEquals(
                target,
                activeMenuTutorial(
                    prefsLoaded = true,
                    initialSetupDone = true,
                    hasPendingImport = false,
                    hasBlockingDialog = false,
                    effectiveTab = tab,
                    seenKeys = emptySet(),
                )
            )
        }

        val afterHomeSeen = markTutorialSeen(emptySet(), TutorialTarget.BERANDA)
        assertNull(
            activeMenuTutorial(
                prefsLoaded = true,
                initialSetupDone = true,
                hasPendingImport = false,
                hasBlockingDialog = false,
                effectiveTab = TAB_BERANDA,
                seenKeys = afterHomeSeen,
            )
        )
        assertEquals(
            TutorialTarget.LIVETV,
            activeMenuTutorial(
                prefsLoaded = true,
                initialSetupDone = true,
                hasPendingImport = false,
                hasBlockingDialog = false,
                effectiveTab = TAB_LIVETV,
                seenKeys = afterHomeSeen,
            )
        )

        val allSeen = markAllTutorialsSeen()
        expectedTabs.forEach { (tab, _) ->
            assertNull(
                activeMenuTutorial(
                    prefsLoaded = true,
                    initialSetupDone = true,
                    hasPendingImport = false,
                    hasBlockingDialog = false,
                    effectiveTab = tab,
                    seenKeys = allSeen,
                )
            )
        }
    }

    @Test
    fun playerTutorialRespectsPipBlockingOverlaysAndReplayReset() {
        assertFalse(
            shouldShowPlayerTutorial(
                prefsLoaded = false,
                initialSetupDone = true,
                seenKeys = emptySet(),
                isPipMode = false,
                hasBlockingOverlay = false,
            )
        )
        assertTrue(
            shouldShowPlayerTutorial(
                prefsLoaded = true,
                initialSetupDone = true,
                seenKeys = emptySet(),
                isPipMode = false,
                hasBlockingOverlay = false,
            )
        )
        assertFalse(
            shouldShowPlayerTutorial(
                prefsLoaded = true,
                initialSetupDone = true,
                seenKeys = emptySet(),
                isPipMode = true,
                hasBlockingOverlay = false,
            )
        )
        assertFalse(
            shouldShowPlayerTutorial(
                prefsLoaded = true,
                initialSetupDone = true,
                seenKeys = emptySet(),
                isPipMode = false,
                hasBlockingOverlay = true,
            )
        )

        val afterPlayerSeen = markTutorialSeen(emptySet(), TutorialTarget.PLAYER)
        assertFalse(
            shouldShowPlayerTutorial(
                prefsLoaded = true,
                initialSetupDone = true,
                seenKeys = afterPlayerSeen,
                isPipMode = false,
                hasBlockingOverlay = false,
            )
        )

        val afterSkipAll = markAllTutorialsSeen()
        assertFalse(
            shouldShowPlayerTutorial(
                prefsLoaded = true,
                initialSetupDone = true,
                seenKeys = afterSkipAll,
                isPipMode = false,
                hasBlockingOverlay = false,
            )
        )

        // Simulates Settings -> Replay reset (initialSetupDone = false, seenKeys = emptySet())
        assertTrue(
            shouldShowInitialSetup(
                prefsLoaded = true,
                initialSetupDone = false,
                hasPendingImport = false,
            )
        )
        assertTrue(
            shouldShowPlayerTutorial(
                prefsLoaded = true,
                initialSetupDone = true,
                seenKeys = emptySet(),
                isPipMode = false,
                hasBlockingOverlay = false,
            )
        )
    }
}
