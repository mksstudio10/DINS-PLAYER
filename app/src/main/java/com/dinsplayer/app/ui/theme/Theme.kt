package com.dinsplayer.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.dinsplayer.app.core.i18n.AppLanguage
import com.dinsplayer.app.core.i18n.AppLocaleState
import com.dinsplayer.app.data.KEY_APP_LANGUAGE
import com.dinsplayer.app.data.KEY_THEME_CUSTOM_ARGB
import com.dinsplayer.app.data.KEY_THEME_PRESET
import com.dinsplayer.app.data.settingsDataStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private data class ThemeLanguagePrefs(
    val presetKey: String,
    val customArgb: Int,
    val languageCode: String?,
)

@Composable
fun DINSPLAYERTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    // Project only the three keys that style the root theme so unrelated writes (wallpaper slot,
    // sort toggles, playback progress) never recompose the entire MaterialTheme tree.
    val themePrefsFlow = remember(context) {
        context.settingsDataStore.data
            .map { prefs ->
                ThemeLanguagePrefs(
                    presetKey = prefs[KEY_THEME_PRESET] ?: ThemePreset.BLUE.key,
                    customArgb = prefs[KEY_THEME_CUSTOM_ARGB] ?: ThemePreset.BLUE.argb,
                    languageCode = prefs[KEY_APP_LANGUAGE],
                )
            }
            .distinctUntilChanged()
    }
    val themePrefs by themePrefsFlow.collectAsState(initial = null)
    val tokens = remember(themePrefs) {
        val loaded = themePrefs
        if (loaded != null) resolveThemeTokens(loaded.presetKey, loaded.customArgb)
        else AppThemeState.tokens
    }
    val appLanguage = remember(themePrefs) {
        val loaded = themePrefs
        if (loaded != null) AppLanguage.fromCode(loaded.languageCode)
        else AppLocaleState.currentLanguage
    }
    val layoutDirection = if (appLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    SideEffect {
        if (themePrefs != null) {
            if (AppThemeState.tokens != tokens) {
                AppThemeState.tokens = tokens
            }
            if (AppLocaleState.currentLanguage != appLanguage) {
                AppLocaleState.currentLanguage = appLanguage
            }
        }
    }

    val colorScheme = remember(tokens) {
        darkColorScheme(
            primary = tokens.accent,
            onPrimary = TextOnAccent,
            primaryContainer = tokens.accentSoft,
            onPrimaryContainer = TextPrimary,
            secondary = CinemaGold,
            onSecondary = tokens.bgDeep,
            background = tokens.bgBase,
            onBackground = TextPrimary,
            surface = tokens.bgElevated,
            onSurface = TextPrimary,
            surfaceVariant = tokens.bgSurface,
            onSurfaceVariant = TextSecondary,
            outline = tokens.divider,
            error = ColorError,
            onError = Color.White,
            scrim = Color(0xCC000000),
        )
    }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = DinsTypography,
            content = content
        )
    }
}
