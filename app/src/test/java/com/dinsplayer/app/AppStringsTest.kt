package com.dinsplayer.app

import com.dinsplayer.app.core.i18n.AppLanguage
import com.dinsplayer.app.core.i18n.AppLocaleState
import com.dinsplayer.app.core.i18n.S
import com.dinsplayer.app.core.i18n.stringsForLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStringsTest {

    @Test
    fun supportsNineLanguagesWithEnglishAsDefault() {
        assertEquals(9, AppLanguage.entries.size)
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode(null))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode(""))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("unknown"))

        assertEquals(AppLanguage.INDONESIAN, AppLanguage.fromCode("id"))
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromCode("es"))
        assertEquals(AppLanguage.FRENCH, AppLanguage.fromCode("fr"))
        assertEquals(AppLanguage.GERMAN, AppLanguage.fromCode("de"))
        assertEquals(AppLanguage.ITALIAN, AppLanguage.fromCode("it"))
        assertEquals(AppLanguage.PORTUGUESE, AppLanguage.fromCode("pt"))
        assertEquals(AppLanguage.RUSSIAN, AppLanguage.fromCode("ru"))
        assertEquals(AppLanguage.ARABIC, AppLanguage.fromCode("ar"))
    }

    @Test
    fun onlyArabicIsRtl() {
        assertTrue(AppLanguage.ARABIC.isRtl)
        AppLanguage.entries.filter { it != AppLanguage.ARABIC }.forEach { lang ->
            assertFalse("${lang.code} should be LTR", lang.isRtl)
        }
    }

    @Test
    fun allLanguagesProvideCompleteNonBlankStringsAndFormatters() {
        AppLanguage.entries.forEach { lang ->
            val s = stringsForLanguage(lang)
            assertTrue(lang.nativeName.isNotBlank())
            assertTrue(lang.englishName.isNotBlank())
            assertTrue(s.cancel.isNotBlank())
            assertTrue(s.save.isNotBlank())
            assertTrue(s.apply.isNotBlank())
            assertTrue(s.navHome.isNotBlank())
            assertTrue(s.navSettings.isNotBlank())
            assertTrue(s.languageTitle.isNotBlank())
            assertTrue(s.languageDialogTitle.isNotBlank())
            assertTrue(s.themeColorTitle.isNotBlank())
            assertTrue(s.epgSourceTitle.isNotBlank())
            assertTrue(s.streamTestTitle.isNotBlank())
            assertTrue(s.pause.isNotBlank())
            assertTrue(s.playlistActivate.isNotBlank())
            assertTrue(s.reorderPlaylist.isNotBlank())
            assertTrue(s.reorderHintTv.isNotBlank())
            assertTrue(s.moreOptions.isNotBlank())
            assertTrue(s.selectServer.isNotBlank())
            assertTrue(s.allServersFailed.isNotBlank())

            val onboardingTexts = listOf(
                s.setupWelcomeTitle,
                s.setupWelcomeSub,
                s.setupReadyTitle,
                s.setupReadyEmptyBody,
                s.setupFeatureLiveTv,
                s.setupFeatureMultiTv,
                s.setupFeatureShare,
                s.setupSkip,
                s.setupNext,
                s.setupAddPlaylistCta,
                s.setupEnterAppCta,
                s.tutorialBadge,
                s.tutorialGotIt,
                s.tutorialSkipAll,
                s.tutHomeTitle,
                s.tutHomeBullet1,
                s.tutHomeBullet2,
                s.tutHomeBullet3,
                s.tutLocalTitle,
                s.tutLocalBullet1,
                s.tutLocalBullet2,
                s.tutLocalBullet3,
                s.tutLiveTvTitle,
                s.tutLiveTvBullet1,
                s.tutLiveTvBullet2,
                s.tutLiveTvBullet3,
                s.tutPlaylistTitle,
                s.tutPlaylistBullet1,
                s.tutPlaylistBullet2,
                s.tutPlaylistBullet3,
                s.tutSettingsTitle,
                s.tutSettingsBullet1,
                s.tutSettingsBullet2,
                s.tutSettingsBullet3,
                s.tutPlayerTitle,
                s.tutPlayerBullet1,
                s.tutPlayerBullet2,
                s.tutPlayerBullet3,
                s.replayGuideTitle,
                s.replayGuideSub,
                s.replayAction,
                s.replayGuideDoneToast,
                s.fmtSetupStep(1, 2),
                s.fmtSetupReadyExistingBody(3),
                s.sleepSchedule.groupSleepSchedule,
                s.sleepSchedule.sleepModeTitle,
                s.sleepSchedule.sleepModeOffSub,
                s.sleepSchedule.sleepActionSet,
                s.sleepSchedule.sleepTemplatesLabel,
                s.sleepSchedule.sleepCustomLabel,
                s.sleepSchedule.sleepHoursLabel,
                s.sleepSchedule.sleepMinutesLabel,
                s.sleepSchedule.sleepStartCustom,
                s.sleepSchedule.sleepCancelTimer,
                s.sleepSchedule.sleepExtend15m,
                s.sleepSchedule.sleepActionWhenDone,
                s.sleepSchedule.sleepActionStopOnly,
                s.sleepSchedule.sleepActionStopOnlySub,
                s.sleepSchedule.sleepActionCloseApp,
                s.sleepSchedule.sleepActionCloseAppSub,
                s.sleepSchedule.sleepStartedToast,
                s.sleepSchedule.sleepCanceledToast,
                s.sleepSchedule.powerScheduleTitle,
                s.sleepSchedule.powerScheduleNoneSub,
                s.sleepSchedule.scheduleOnTab,
                s.sleepSchedule.scheduleOffTab,
                s.sleepSchedule.scheduleEnableOn,
                s.sleepSchedule.scheduleEnableOff,
                s.sleepSchedule.scheduleRepeatLabel,
                s.sleepSchedule.scheduleDaily,
                s.sleepSchedule.scheduleWeekdays,
                s.sleepSchedule.scheduleSpecificDate,
                s.sleepSchedule.scheduleTimeLabel,
                s.sleepSchedule.scheduleDateLabel,
                s.sleepSchedule.scheduleDayLabel,
                s.sleepSchedule.scheduleMonthLabel,
                s.sleepSchedule.scheduleYearLabel,
                s.sleepSchedule.scheduleSaveAction,
                s.sleepSchedule.scheduleSavedToast,
                s.sleepSchedule.scheduleDisabledToast,
                s.sleepSchedule.scheduleInvalidDateToast,
                s.sleepSchedule.scheduleExactAlarmHint,
                s.sleepSchedule.scheduleExactAlarmAction,
                s.sleepSchedule.scheduleOverlayHint,
                s.sleepSchedule.scheduleOverlayAction,
                s.sleepSchedule.scheduleStandbyNote,
                s.sleepSchedule.scheduleOnNotifTitle,
                s.sleepSchedule.scheduleOnNotifBody,
                s.sleepSchedule.fmtSleepRemaining("15:00"),
                s.sleepSchedule.fmtSleepMinutes(30),
                s.sleepSchedule.fmtScheduleNext("22:00"),
                s.sleepSchedule.fmtScheduleSummaryOn("07:00"),
                s.sleepSchedule.fmtScheduleSummaryOff("23:00"),
            ) + s.sleepSchedule.weekdayShorts
            assertEquals("Expected 7 weekday shorts for ${lang.code}", 7, s.sleepSchedule.weekdayShorts.size)
            onboardingTexts.forEach { text ->
                assertTrue("Expected non-blank onboarding text for ${lang.code}", text.isNotBlank())
                assertFalse("Unexpected em dash in onboarding text for ${lang.code}: $text", text.contains("\u2014"))
            }

            assertEquals(AppLanguage.entries.size, s.languageNames.size)
            AppLanguage.entries.forEach { target ->
                assertTrue(s.languageNames[target]?.isNotBlank() == true)
            }
            assertTrue(s.fmtChannels(5).contains("5"))
            assertTrue(s.fmtSelectedOf4(2).contains("2"))
            assertTrue(s.fmtSlotN(1).contains("1"))
            assertTrue(s.fmtBufferSeconds(32).contains("32"))
            assertTrue(s.fmtActivePlaylist("Demo").contains("Demo"))
            assertTrue(s.fmtStartMulti(3).contains("3"))
            assertTrue(s.fmtEpgSummaryActiveOnly(2, 2).contains("2"))
            assertTrue(s.fmtEpgActiveHttp(200).contains("200"))
            assertTrue(s.fmtEpgActivePrograms(15).contains("15"))
            assertTrue(s.fmtSwitchingBackupServer(1, 2).let { it.contains("1") && it.contains("2") })
            assertTrue(s.fmtRetryingStream(1, 2).let { it.contains("1") && it.contains("2") })
            assertTrue(s.fmtSetupStep(1, 2).let { it.contains("1") && it.contains("2") })
            assertTrue(s.fmtSetupReadyExistingBody(4).contains("4"))
        }
    }

    @Test
    fun reactiveAccessorFollowsLocaleState() {
        val original = AppLocaleState.currentLanguage
        try {
            AppLocaleState.currentLanguage = AppLanguage.ENGLISH
            assertEquals("Settings", S.settingsTitle)

            AppLocaleState.currentLanguage = AppLanguage.INDONESIAN
            assertEquals("Setelan", S.settingsTitle)

            AppLocaleState.currentLanguage = AppLanguage.ARABIC
            assertTrue(S.settingsTitle.isNotBlank())
        } finally {
            AppLocaleState.currentLanguage = original
        }
    }
}
