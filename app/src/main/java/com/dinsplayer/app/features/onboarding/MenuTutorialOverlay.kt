package com.dinsplayer.app.features.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dinsplayer.app.core.i18n.S
import com.dinsplayer.app.features.mobile.tvFocusRing
import com.dinsplayer.app.ui.theme.AccentBlue
import com.dinsplayer.app.ui.theme.BgDialog
import com.dinsplayer.app.ui.theme.DividerColor
import com.dinsplayer.app.ui.theme.ElectricBlue
import com.dinsplayer.app.ui.theme.TextPrimary
import com.dinsplayer.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay

private data class TutorialSpec(
    val icon: ImageVector,
    val title: String,
    val bullets: List<String>,
)

@Composable
private fun tutorialSpecFor(target: TutorialTarget): TutorialSpec = when (target) {
    TutorialTarget.BERANDA -> TutorialSpec(
        icon = Icons.Filled.Home,
        title = S.tutHomeTitle,
        bullets = listOf(S.tutHomeBullet1, S.tutHomeBullet2, S.tutHomeBullet3),
    )
    TutorialTarget.LOKAL -> TutorialSpec(
        icon = Icons.Filled.FolderOpen,
        title = S.tutLocalTitle,
        bullets = listOf(S.tutLocalBullet1, S.tutLocalBullet2, S.tutLocalBullet3),
    )
    TutorialTarget.LIVETV -> TutorialSpec(
        icon = Icons.Filled.Tv,
        title = S.tutLiveTvTitle,
        bullets = listOf(S.tutLiveTvBullet1, S.tutLiveTvBullet2, S.tutLiveTvBullet3),
    )
    TutorialTarget.PLAYLIST -> TutorialSpec(
        icon = Icons.AutoMirrored.Filled.List,
        title = S.tutPlaylistTitle,
        bullets = listOf(S.tutPlaylistBullet1, S.tutPlaylistBullet2, S.tutPlaylistBullet3),
    )
    TutorialTarget.SETELAN -> TutorialSpec(
        icon = Icons.Filled.Settings,
        title = S.tutSettingsTitle,
        bullets = listOf(S.tutSettingsBullet1, S.tutSettingsBullet2, S.tutSettingsBullet3),
    )
    TutorialTarget.PLAYER -> TutorialSpec(
        icon = Icons.Filled.SmartDisplay,
        title = S.tutPlayerTitle,
        bullets = listOf(S.tutPlayerBullet1, S.tutPlayerBullet2, S.tutPlayerBullet3),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScreenTutorialDialog(
    target: TutorialTarget,
    onGotIt: () -> Unit,
    onSkipAll: () -> Unit,
) {
    val spec = tutorialSpecFor(target)
    val primaryFocusRequester = remember { FocusRequester() }

    LaunchedEffect(target) {
        for (delayMs in listOf(50L, 120L, 250L)) {
            delay(delayMs)
            if (runCatching { primaryFocusRequester.requestFocus() }.isSuccess) break
        }
    }

    val latestOnGotIt by rememberUpdatedState(onGotIt)

    Dialog(
        onDismissRequest = onGotIt,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.68f))
                .pointerInput(Unit) {
                    detectTapGestures { latestOnGotIt() }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 300.dp, max = 480.dp)
                    .fillMaxWidth(0.90f)
                    .heightIn(max = 560.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(BgDialog)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { /* consume taps inside card */ }
                    },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                ) {
                    // Badge chip with screen icon
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentBlue.copy(alpha = 0.16f))
                            .border(1.dp, AccentBlue.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = spec.icon,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = S.tutorialBadge,
                            color = ElectricBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Text(
                        text = spec.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                        ),
                    )

                    Spacer(Modifier.height(14.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        spec.bullets.forEachIndexed { index, bullet ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 1.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(AccentBlue.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "${index + 1}",
                                        color = ElectricBlue,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = bullet,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = DividerColor, thickness = 0.8.dp)

                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = onSkipAll,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .tvFocusRing(RoundedCornerShape(10.dp)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = S.tutorialSkipAll,
                            color = TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    Button(
                        onClick = onGotIt,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentBlue,
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .focusRequester(primaryFocusRequester)
                            .tvFocusRing(RoundedCornerShape(12.dp)),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = S.tutorialGotIt,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
