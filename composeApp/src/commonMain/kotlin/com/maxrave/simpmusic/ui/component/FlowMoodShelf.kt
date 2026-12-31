/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Based on Joseo by SrCapuchino (Flow moods, 29a4b55).
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file).
 */

package com.maxrave.simpmusic.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.maxrave.simpmusic.viewModel.HomeViewModel.Companion.HOME_PARAMS_COMMUTE
import com.maxrave.simpmusic.viewModel.HomeViewModel.Companion.HOME_PARAMS_FOCUS
import com.maxrave.simpmusic.viewModel.HomeViewModel.Companion.HOME_PARAMS_PARTY
import com.maxrave.simpmusic.viewModel.HomeViewModel.Companion.HOME_PARAMS_RELAX
import com.maxrave.simpmusic.viewModel.HomeViewModel.Companion.HOME_PARAMS_SLEEP
import com.maxrave.simpmusic.viewModel.HomeViewModel.Companion.HOME_PARAMS_WORKOUT
import com.maxrave.simpmusic.ui.theme.typo
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import simpmusic.composeapp.generated.resources.Res
import simpmusic.composeapp.generated.resources.flow_mood_chill
import simpmusic.composeapp.generated.resources.flow_mood_drive
import simpmusic.composeapp.generated.resources.flow_mood_focus
import simpmusic.composeapp.generated.resources.flow_mood_party
import simpmusic.composeapp.generated.resources.flow_mood_sleep
import simpmusic.composeapp.generated.resources.flow_mood_workout
import simpmusic.composeapp.generated.resources.flow_moods_title

enum class FlowMood(
    val labelRes: StringResource,
    val homeParams: String,
    val startColor: Long,
    val endColor: Long,
) {
    FOCUS(Res.string.flow_mood_focus, HOME_PARAMS_FOCUS, 0xFF0E7490, 0xFF1E3A8A),
    CHILL(Res.string.flow_mood_chill, HOME_PARAMS_RELAX, 0xFF047857, 0xFF0F766E),
    DRIVE(Res.string.flow_mood_drive, HOME_PARAMS_COMMUTE, 0xFF4338CA, 0xFF6D28D9),
    WORKOUT(Res.string.flow_mood_workout, HOME_PARAMS_WORKOUT, 0xFFB91C1C, 0xFFEA580C),
    PARTY(Res.string.flow_mood_party, HOME_PARAMS_PARTY, 0xFF9D174D, 0xFF7E22CE),
    SLEEP(Res.string.flow_mood_sleep, HOME_PARAMS_SLEEP, 0xFF1E293B, 0xFF334155),
}

@Composable
fun FlowMoodShelf(
    onSelectMood: (FlowMood) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text(
            text = stringResource(Res.string.flow_moods_title),
            style = typo().titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(FlowMood.entries, key = { it.name }) { mood ->
                Box(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(mood.startColor), Color(mood.endColor)),
                                ),
                            ).clickable { onSelectMood(mood) }
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(mood.labelRes),
                        style = typo().labelLarge,
                        color = Color.White,
                    )
                }
            }
        }
    }
}
