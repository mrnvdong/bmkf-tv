package com.bmkf.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary

// Feathered left & bottom vignettes melting the exact 16:9 cinema frame into pure obsidian black
private val StageLeftFeather = Brush.horizontalGradient(
    0.0f to CinemaBackground,
    0.18f to CinemaBackground.copy(alpha = 0.86f),
    0.42f to CinemaBackground.copy(alpha = 0.30f),
    0.66f to Color.Transparent
)

private val StageBottomFeather = Brush.verticalGradient(
    0.0f to Color.Transparent,
    0.62f to Color.Transparent,
    0.86f to CinemaBackground.copy(alpha = 0.72f),
    1.0f to CinemaBackground
)

/**
 * Zero-crop 16:9 right-anchored Netflix TV cinema backdrop stage.
 *
 * Why this NEVER cuts off actors' heads or movie art:
 * - Container uses exact 16:9 (`aspectRatio(16f / 9f)`), matching real 16:9 backdrops with 0% crop!
 * - Uses `Alignment.TopCenter` so even slightly taller stills preserve faces & eyes cleanly.
 * - Automatically detects portrait-only source images (`intrinsicHeight > intrinsicWidth * 1.05`)
 *   and switches to `ContentScale.Fit` (aligned right) so portrait posters are NEVER zoomed 300%!
 */
@Composable
fun CinemaStageBackdrop(
    imageUrl: String,
    contentDescription: String,
    stageHeight: Dp,
    modifier: Modifier = Modifier
) {
    var isPortraitImage by remember(imageUrl) { mutableStateOf(false) }
    val request = rememberBackdropRequest(imageUrl)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(stageHeight)
            .background(CinemaBackground)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxHeight()
                .aspectRatio(16f / 9f)
                .background(CinemaBackground)
        ) {
            if (imageUrl.isNotBlank()) {
                AsyncImage(
                    model = request,
                    contentDescription = contentDescription,
                    contentScale = if (isPortraitImage) ContentScale.Fit else ContentScale.Crop,
                    alignment = if (isPortraitImage) Alignment.CenterEnd else Alignment.TopCenter,
                    onSuccess = { state ->
                        val d = state.result.drawable
                        val w = d.intrinsicWidth
                        val h = d.intrinsicHeight
                        if (w > 0 && h > 0) {
                            // Switch to Fit for portrait or tall 4:3 posters so heads are NEVER clipped off top edge!
                            isPortraitImage = (w.toFloat() / h.toFloat()) < 1.50f
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Seamless left & bottom fade into theater black (keeps right/top image 100% pure & vibrant)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StageLeftFeather)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StageBottomFeather)
            )
        }
    }
}

/**
 * True Netflix TV fixed upper Billboard Stage:
 * Updates effortlessly as the user browses any row below — zero competing focus buttons,
 * zero cropped faces, zero pill-box clutter, pure cinema typography on obsidian black.
 */
@Composable
fun NetflixHomeBillboard(
    movie: MovieItem,
    shelfContextLabel: String,
    actionHint: String,
    modifier: Modifier = Modifier
) {
    val backdropUrl = movie.backdropUrl.ifBlank { movie.posterUrl }
    val cleanTitle = remember(movie.title) { prettifyCardTitle(movie.title) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(276.dp)
            .background(CinemaBackground)
    ) {
        // 1. Exact 16:9 right-anchored backdrop (491 x 276 dp = 16:9 exact — ZERO cropping!)
        CinemaStageBackdrop(
            imageUrl = backdropUrl,
            contentDescription = cleanTitle,
            stageHeight = 276.dp
        )

        // 2. Pure unobstructed editorial info column on left theater black
        Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.52f)
                .fillMaxHeight()
                .padding(start = 28.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)
        ) {
            if (shelfContextLabel.isNotBlank()) {
                Text(
                    text = shelfContextLabel,
                    color = CinemaTextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
            }

            Text(
                text = cleanTitle,
                color = Color.White,
                fontSize = 27.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 32.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(8.dp))

            // Clean Netflix-style typographic metadata line (NO pill-box soup!)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (movie.rating.isNotBlank()) {
                    Text(
                        text = "★ ${movie.rating}",
                        color = CinemaGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                val metaText = remember(movie) {
                    listOfNotNull(
                        movie.year.takeIf { it.isNotBlank() },
                        movie.quality.takeIf { it.isNotBlank() && movie.source != SourceId.SPORT_TV },
                        movie.episodeCurrent.takeIf { it.isNotBlank() && it != movie.title },
                        movie.lang.takeIf { it.isNotBlank() }
                    ).take(3).joinToString("   •   ")
                }
                if (metaText.isNotBlank()) {
                    Text(
                        text = if (movie.rating.isNotBlank()) "•   $metaText" else metaText,
                        color = CinemaTextPrimary.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val blurb = remember(movie.description, movie.originTitle, cleanTitle) {
                when {
                    movie.description.isNotBlank() -> movie.description
                    movie.originTitle.isNotBlank() && !movie.originTitle.equals(cleanTitle, ignoreCase = true) -> movie.originTitle
                    else -> ""
                }
            }
            if (blurb.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = blurb,
                    color = CinemaTextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (actionHint.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = actionHint,
                    color = CinemaTextMuted,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}
