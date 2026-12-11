package com.bmkf.tv.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary

private val HeroTagShape = RoundedCornerShape(6.dp)

// Apple TV + Netflix dual cinema vignette: melts artwork cleanly into pure black bottom & left text stage
private val HeroLeftScrim = Brush.horizontalGradient(
    0.0f to CinemaBackground.copy(alpha = 0.94f),
    0.42f to CinemaBackground.copy(alpha = 0.68f),
    0.72f to CinemaBackground.copy(alpha = 0.18f),
    1.0f to Color.Transparent
)

private val HeroBottomScrim = Brush.verticalGradient(
    0.0f to CinemaBackground.copy(alpha = 0.35f),
    0.22f to Color.Transparent,
    0.60f to CinemaBackground.copy(alpha = 0.55f),
    0.88f to CinemaBackground.copy(alpha = 0.94f),
    1.0f to CinemaBackground
)

/**
 * Full-bleed edge-to-edge Apple TV / Netflix Hero Showcase.
 * No card border, no side margins — bleeds seamlessly into the obsidian TV canvas with smooth 340ms Crossfade.
 */
@Composable
fun HeroSpotlight(
    movie: MovieItem,
    featuredCount: Int,
    activeIndex: Int,
    onPrevFeatured: () -> Unit,
    onNextFeatured: () -> Unit,
    onWatchNow: (MovieItem) -> Unit,
    onOpenDetail: (MovieItem) -> Unit,
    onHeroFocused: () -> Unit = {},
    watchFocusRequester: FocusRequester? = null,
    upFocusTarget: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(358.dp)
            .background(CinemaBackground)
    ) {
        // 1. Edge-to-edge crossfading cinema backdrop
        Crossfade(
            targetState = movie.backdropUrl.ifBlank { movie.posterUrl },
            animationSpec = tween(durationMillis = 360),
            label = "heroBackdropCrossfade"
        ) { url ->
            val request = rememberBackdropRequest(url)
            AsyncImage(
                model = request,
                contentDescription = movie.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. Cinema left + bottom gradient vignettes (melts seamlessly into shelves below & top nav above)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(HeroLeftScrim)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(HeroBottomScrim)
        )

        // 3. Editorial Hero Metadata + Apple TV Pill Actions (padded below floating Top Pill Nav)
        Column(
            verticalArrangement = Arrangement.Bottom,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.66f)
                .padding(top = 74.dp, start = 42.dp, end = 24.dp, bottom = 22.dp)
        ) {
            Crossfade(
                targetState = movie,
                animationSpec = tween(durationMillis = 260),
                label = "heroTextCrossfade"
            ) { item ->
                Column {
                    // Clean minimal metadata line
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SourceBadge(source = item.source, compact = false)
                        if (item.year.isNotBlank()) HeroMetaPill(item.year)
                        if (item.quality.isNotBlank()) HeroMetaPill(item.quality, highlight = true)
                        if (item.rating.isNotBlank()) HeroMetaPill("★ ${item.rating}", gold = true)
                        if (item.episodeCurrent.isNotBlank()) HeroMetaPill(item.episodeCurrent)
                    }

                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = item.title,
                        color = Color.White,
                        fontSize = 31.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 36.sp,
                        letterSpacing = (-0.4).sp
                    )

                    if (item.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = item.description,
                            color = CinemaTextSecondary.copy(alpha = 0.88f),
                            fontSize = 13.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 19.sp
                        )
                    } else if (item.originTitle.isNotBlank() && item.originTitle != item.title) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.originTitle,
                            color = CinemaTextSecondary.copy(alpha = 0.72f),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            val upMod = if (upFocusTarget != null) {
                Modifier.focusProperties { up = upFocusTarget }
            } else {
                Modifier
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.onFocusChanged { state ->
                    if (state.hasFocus) onHeroFocused()
                }
            ) {
                TvActionButton(
                    label = "Xem ngay",
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                    modifier = upMod.let {
                        if (watchFocusRequester != null) it.focusRequester(watchFocusRequester) else it
                    },
                    onClick = { onWatchNow(movie) }
                )
                TvActionButton(
                    label = "Chi tiết",
                    icon = Icons.Rounded.Info,
                    primary = false,
                    modifier = upMod,
                    onClick = { onOpenDetail(movie) }
                )
                if (featuredCount > 1) {
                    TvActionButton(
                        label = "",
                        icon = Icons.Rounded.ChevronLeft,
                        primary = false,
                        modifier = upMod,
                        onClick = onPrevFeatured
                    )
                    TvActionButton(
                        label = "",
                        icon = Icons.Rounded.ChevronRight,
                        primary = false,
                        modifier = upMod,
                        onClick = onNextFeatured
                    )
                }
            }
        }

        // 4. Minimal Apple TV pill dot indicator at bottom-right
        if (featuredCount > 1) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 42.dp, bottom = 34.dp)
            ) {
                for (idx in 0 until featuredCount) {
                    val selected = idx == activeIndex
                    Box(
                        modifier = Modifier
                            .height(5.dp)
                            .width(if (selected) 22.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (selected) Color.White else Color.White.copy(alpha = 0.30f))
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroMetaPill(
    text: String,
    highlight: Boolean = false,
    gold: Boolean = false
) {
    Box(
        modifier = Modifier
            .clip(HeroTagShape)
            .background(
                when {
                    gold -> CinemaGold.copy(alpha = 0.20f)
                    highlight -> Color.White.copy(alpha = 0.18f)
                    else -> Color.White.copy(alpha = 0.11f)
                }
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = if (gold) CinemaGold else CinemaTextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
