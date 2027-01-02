package com.melox.player.ui.screen.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.melox.player.ui.component.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.melox.player.R
import com.melox.player.model.BottomBarTab
import com.melox.player.model.defaultHomePageChoices
import com.melox.player.ui.rootNavigationItems
import com.melox.player.ui.component.PageCard as Card
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference
import com.melox.player.ui.component.OverlayDropdownPreference
import com.melox.player.ui.component.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun SettingsScreen(
    defaultHomePage: BottomBarTab,
    bottomBarOrder: List<BottomBarTab>,
    bottomBarItemCount: Int,
    onDefaultHomePageChange: (BottomBarTab) -> Unit,
    onOpenThemeSettings: () -> Unit,
    onOpenLyricsSettings: () -> Unit,
    onOpenPlaybackBehavior: () -> Unit,
    onOpenAudioOutput: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenUpdate: () -> Unit,
    scrollBehavior: ScrollBehavior,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .scrollEndHaptic()
            .overScrollVertical(scrollBehavior = scrollBehavior)
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = contentPadding,
        overscrollEffect = null,
    ) {
        item(key = "personalization_title") {
            SmallTitle(text = stringResource(R.string.settings_section_personalization))
        }
        item(key = "personalization") {
            SettingsCard {
                DefaultHomePagePreference(
                    selectedPage = defaultHomePage,
                    availablePages = bottomBarOrder.defaultHomePageChoices(bottomBarItemCount),
                    onSelectedPageChange = onDefaultHomePageChange,
                )
                ArrowPreference(
                    title = stringResource(R.string.settings_theme_settings_title),
                    onClick = onOpenThemeSettings,
                )
                ArrowPreference(
                    title = stringResource(R.string.settings_lyrics_entry_title),
                    onClick = onOpenLyricsSettings,
                )
            }
        }
        item(key = "playback_title") {
            SmallTitle(text = stringResource(R.string.settings_section_playback))
        }
        item(key = "playback") {
            SettingsCard {
                ArrowPreference(
                    title = stringResource(R.string.settings_audio_output_title),
                    onClick = onOpenAudioOutput,
                )
                ArrowPreference(
                    title = stringResource(R.string.settings_playback_behavior_title),
                    onClick = onOpenPlaybackBehavior,
                )
            }
        }
        item(key = "other_title") {
            SmallTitle(text = stringResource(R.string.settings_section_other))
        }
        item(key = "other") {
            SettingsCard {
                ArrowPreference(
                    title = stringResource(R.string.settings_about_title),
                    onClick = onOpenAbout,
                )
                ArrowPreference(
                    title = stringResource(R.string.settings_check_update_title),
                    onClick = onOpenUpdate,
                )
            }
        }
    }
}

@Composable
private fun DefaultHomePagePreference(
    selectedPage: BottomBarTab,
    availablePages: List<BottomBarTab>,
    onSelectedPageChange: (BottomBarTab) -> Unit,
) {
    val pageItems = rootNavigationItems(availablePages)
    OverlayDropdownPreference(
        items = pageItems.map { it.label },
        selectedIndex = availablePages.indexOf(selectedPage).coerceAtLeast(0),
        title = stringResource(R.string.settings_default_home_title),
        onSelectedIndexChange = { index ->
            availablePages.getOrNull(index)?.let(onSelectedPageChange)
        },
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
        content = { content() },
    )
}
