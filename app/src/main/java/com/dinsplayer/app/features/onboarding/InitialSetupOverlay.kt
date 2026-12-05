package com.dinsplayer.app.features.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dinsplayer.app.R
import com.dinsplayer.app.core.i18n.AppLanguage
import com.dinsplayer.app.core.i18n.S
import com.dinsplayer.app.features.mobile.tvFocusRing
import com.dinsplayer.app.ui.theme.AccentBlue
import com.dinsplayer.app.ui.theme.BgDialog
import com.dinsplayer.app.ui.theme.DividerColor
import com.dinsplayer.app.ui.theme.ElectricBlue
import com.dinsplayer.app.ui.theme.TextPrimary
import com.dinsplayer.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay

@Composable
internal fun InitialSetupOverlay(
    currentLanguage: AppLanguage,
    playlistCount: Int,
    playlistsLoaded: Boolean,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSkip: () -> Unit,
    onFinish: () -> Unit,
    onFinishAndOpenPlaylist: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val selectedLanguageFocusRequester = remember { FocusRequester() }
    val primaryCtaFocusRequester = remember { FocusRequester() }

    LaunchedEffect(step) {
        val target = if (step == 0) selectedLanguageFocusRequester else primaryCtaFocusRequester
        for (delayMs in listOf(60L, 160L, 320L)) {
            delay(delayMs)
            if (runCatching { target.requestFocus() }.isSuccess) break
        }
    }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        BackHandler(enabled = true) {
            if (step > 0) step = 0 else onSkip()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                        if (step > 0) step = 0 else onSkip()
                        true
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 300.dp, max = 560.dp)
                    .fillMaxWidth(0.92f)
                    .heightIn(max = 620.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(BgDialog)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp)),
            ) {
                // Sticky Header: Step indicator + Skip action
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(AccentBlue.copy(alpha = 0.16f))
                                .border(1.dp, AccentBlue.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = S.fmtSetupStep(step + 1, 2),
                                color = ElectricBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = onSkip,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .tvFocusRing(RoundedCornerShape(10.dp)),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = S.setupSkip,
                                color = TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        repeat(2) { index ->
                            val filled = index <= step
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (filled) AccentBlue else Color.White.copy(alpha = 0.12f)
                                    ),
                            )
                        }
                    }
                }

                HorizontalDivider(color = DividerColor, thickness = 0.8.dp)

                // Scrollable middle body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                ) {
                    if (step == 0) {
                        SetupLanguageStep(
                            currentLanguage = currentLanguage,
                            selectedLanguageFocusRequester = selectedLanguageFocusRequester,
                            onSelectLanguage = onSelectLanguage,
                        )
                    } else {
                        SetupReadyStep(
                            playlistCount = playlistCount,
                            playlistsLoaded = playlistsLoaded,
                        )
                    }
                }

                HorizontalDivider(color = DividerColor, thickness = 0.8.dp)

                // Sticky footer actions
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (step == 0) {
                        Button(
                            onClick = { step = 1 },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentBlue,
                                contentColor = Color.White,
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .tvFocusRing(RoundedCornerShape(12.dp)),
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = S.setupNext,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = { step = 0 },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .tvFocusRing(RoundedCornerShape(12.dp)),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = S.back,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }

                        val hasExistingPlaylists = playlistsLoaded && playlistCount > 0
                        if (!hasExistingPlaylists) {
                            OutlinedButton(
                                onClick = onFinish,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .tvFocusRing(RoundedCornerShape(12.dp)),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    text = S.setupEnterAppCta,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Button(
                                onClick = onFinishAndOpenPlaylist,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentBlue,
                                    contentColor = Color.White,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .focusRequester(primaryCtaFocusRequester)
                                    .tvFocusRing(RoundedCornerShape(12.dp)),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    text = S.setupAddPlaylistCta,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        } else {
                            Button(
                                onClick = onFinish,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentBlue,
                                    contentColor = Color.White,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .focusRequester(primaryCtaFocusRequester)
                                    .tvFocusRing(RoundedCornerShape(12.dp)),
                                contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    text = S.setupEnterAppCta,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupLanguageStep(
    currentLanguage: AppLanguage,
    selectedLanguageFocusRequester: FocusRequester,
    onSelectLanguage: (AppLanguage) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(AccentBlue.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Language,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = S.setupWelcomeTitle,
                style = MaterialTheme.typography.titleMedium.copy(
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = S.setupWelcomeSub,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                ),
            )
        }
    }

    Spacer(Modifier.height(16.dp))

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 420.dp) 2 else 1
        val rows = AppLanguage.entries.chunked(columns)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowItems.forEach { lang ->
                        val selected = lang == currentLanguage
                        val localizedName = S.languageNames[lang] ?: lang.englishName
                        val secondaryLabel = if (localizedName == lang.nativeName) lang.code.uppercase() else localizedName
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .then(if (selected) Modifier.focusRequester(selectedLanguageFocusRequester) else Modifier)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) AccentBlue.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.05f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (selected) AccentBlue else Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .tvFocusRing(RoundedCornerShape(12.dp))
                                .clickable { onSelectLanguage(lang) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = lang.nativeName,
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = secondaryLabel,
                                    color = TextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                contentDescription = if (selected) S.active else null,
                                tint = if (selected) ElectricBlue else Color.White.copy(alpha = 0.30f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (rowItems.size < columns) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupReadyStep(
    playlistCount: Int,
    playlistsLoaded: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AccentBlue.copy(alpha = 0.16f))
                .border(1.dp, AccentBlue.copy(alpha = 0.28f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_dins_logo),
                contentDescription = null,
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = S.setupReadyTitle,
                style = MaterialTheme.typography.titleMedium.copy(
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                ),
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = if (playlistsLoaded && playlistCount > 0) {
                    S.fmtSetupReadyExistingBody(playlistCount)
                } else {
                    S.setupReadyEmptyBody
                },
                style = MaterialTheme.typography.bodySmall.copy(
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                ),
            )
        }
    }

    Spacer(Modifier.height(16.dp))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SetupHighlightRow(
            icon = Icons.Filled.Tv,
            text = S.setupFeatureLiveTv,
        )
        SetupHighlightRow(
            icon = Icons.Filled.GridView,
            text = S.setupFeatureMultiTv,
        )
        SetupHighlightRow(
            icon = Icons.Filled.Share,
            text = S.setupFeatureShare,
        )
    }
}

@Composable
private fun SetupHighlightRow(
    icon: ImageVector,
    text: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(AccentBlue.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ElectricBlue,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = text,
            color = TextPrimary,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
    }
}
