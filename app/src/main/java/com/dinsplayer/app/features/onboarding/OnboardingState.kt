package com.dinsplayer.app.features.onboarding

import com.dinsplayer.app.features.mobile.TAB_BERANDA
import com.dinsplayer.app.features.mobile.TAB_LIVETV
import com.dinsplayer.app.features.mobile.TAB_LOKAL
import com.dinsplayer.app.features.mobile.TAB_PLAYLIST
import com.dinsplayer.app.features.mobile.TAB_SETELAN

internal enum class TutorialTarget(val key: String) {
    BERANDA("beranda"),
    LOKAL("lokal"),
    LIVETV("livetv"),
    PLAYLIST("playlist"),
    SETELAN("setelan"),
    PLAYER("player"),
}

internal val ALL_TUTORIAL_KEYS: Set<String> = TutorialTarget.entries.map { it.key }.toSet()

internal fun tutorialTargetForTab(tabIndex: Int): TutorialTarget? = when (tabIndex) {
    TAB_BERANDA -> TutorialTarget.BERANDA
    TAB_LOKAL -> TutorialTarget.LOKAL
    TAB_LIVETV -> TutorialTarget.LIVETV
    TAB_PLAYLIST -> TutorialTarget.PLAYLIST
    TAB_SETELAN -> TutorialTarget.SETELAN
    else -> null
}

/**
 * Shows first-run setup once preferences load unless an external Share/Open-With import
 * needs immediate access to the Add Playlist flow.
 */
internal fun shouldShowInitialSetup(
    prefsLoaded: Boolean,
    initialSetupDone: Boolean,
    hasPendingImport: Boolean,
): Boolean = prefsLoaded && !initialSetupDone && !hasPendingImport

/**
 * Returns the first-visit tutorial for [effectiveTab] after initial setup completes,
 * suppressed while another modal or external playlist import is active.
 */
internal fun activeMenuTutorial(
    prefsLoaded: Boolean,
    initialSetupDone: Boolean,
    hasPendingImport: Boolean,
    hasBlockingDialog: Boolean,
    effectiveTab: Int,
    seenKeys: Set<String>,
): TutorialTarget? {
    if (!prefsLoaded || !initialSetupDone || hasPendingImport || hasBlockingDialog) return null
    val target = tutorialTargetForTab(effectiveTab) ?: return null
    return if (target.key in seenKeys) null else target
}

internal fun shouldShowPlayerTutorial(
    prefsLoaded: Boolean,
    initialSetupDone: Boolean,
    seenKeys: Set<String>,
    isPipMode: Boolean,
    hasBlockingOverlay: Boolean,
): Boolean =
    prefsLoaded &&
        initialSetupDone &&
        TutorialTarget.PLAYER.key !in seenKeys &&
        !isPipMode &&
        !hasBlockingOverlay

internal fun markTutorialSeen(
    seenKeys: Set<String>,
    target: TutorialTarget,
): Set<String> = seenKeys + target.key

internal fun markAllTutorialsSeen(): Set<String> = ALL_TUTORIAL_KEYS
