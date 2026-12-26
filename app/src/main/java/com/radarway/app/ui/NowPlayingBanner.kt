package com.radarway.app.ui

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.media.NowPlaying
import com.radarway.app.media.NowPlayingFormat
import kotlinx.coroutines.delay

/**
 * Signage "Now playing" mini-player (UI candidate C player plate): white plate with ink border +
 * hard shadow, 44 dp album cover with ink border, black title / muted artist, thin sign-blue
 * progress bar on the surfaceVariant track and square ink-bordered transport plates (play =
 * sign-blue plate). Shown for a few seconds over the map whenever the track changes (or opened
 * from [NowPlayingHandle]).
 */
@Composable
fun NowPlayingBanner(
    item: NowPlaying,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier
) {
    // While playing, tick once a second so the position text / progress bar advance.
    var nowElapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(item.isPlaying, item.title, item.packageName) {
        while (item.isPlaying) {
            nowElapsed = SystemClock.elapsedRealtime()
            delay(1_000L)
        }
    }
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.outline
    val positionMs = if (item.isPlaying) item.positionAt(nowElapsed) else item.positionMs.coerceAtLeast(0L)
    val elapsedText = NowPlayingFormat.timeText(positionMs) ?: "0:00"
    val totalText = NowPlayingFormat.timeText(item.durationMs)
    val fraction = NowPlayingFormat.fraction(positionMs, item.durationMs)

    GlassPanel(
        modifier = modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        padding = PaddingValues(start = 10.dp, end = 10.dp, top = 9.dp, bottom = 10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Album cover: 44 dp plate with ink border; music-note placeholder when there is no art.
            val coverShape = RoundedCornerShape(6.dp)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(coverShape)
                    .background(scheme.surfaceVariant)
                    .border(1.5.dp, ink, coverShape),
                contentAlignment = Alignment.Center
            ) {
                val art = item.art
                if (art != null && !art.isRecycled) {
                    Image(
                        bitmap = art.asImageBitmap(),
                        contentDescription = s.t("Album cover", "Pochette d'album"),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.title,
                        modifier = Modifier.weight(1f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = s.t("Hide the player", "Masquer le lecteur"),
                        tint = ink,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RW.chipCorner)
                            .clickable(onClick = onCollapse)
                            .padding(3.dp)
                    )
                }
                Text(
                    text = item.artist.ifBlank { s.t("Unknown artist", "Artiste inconnu") },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = elapsedText,
                        fontSize = 10.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(5.dp))
                    if (fraction != null) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(scheme.surfaceVariant)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .background(scheme.primary)
                            )
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = totalText ?: "--:--",
                        fontSize = 10.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.actions.previous) {
                    TransportButton(
                        icon = Icons.Filled.SkipPrevious,
                        contentDescription = s.t("Previous track", "Piste précédente"),
                        onClick = onPrevious
                    )
                }
                if (item.actions.playPause) {
                    TransportButton(
                        icon = if (item.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (item.isPlaying) s.t("Pause", "Pause") else s.t("Play", "Lecture"),
                        onClick = onPlayPause,
                        primary = true
                    )
                }
                if (item.actions.next) {
                    TransportButton(
                        icon = Icons.Filled.SkipNext,
                        contentDescription = s.t("Next track", "Piste suivante"),
                        onClick = onNext
                    )
                }
            }
        }
    }
}

/** 36 dp square transport plate: 1.5 dp ink border, hard 2 dp shadow; play = sign-blue plate. */
@Composable
private fun TransportButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    primary: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(6.dp)
    val ink = scheme.outline
    val fill = if (primary) scheme.primary else scheme.surface
    val tint = if (primary) scheme.onPrimary else scheme.onSurface
    Box(modifier = Modifier.size(36.dp)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .clickable(onClick = onClick),
            shape = shape,
            color = fill,
            contentColor = tint,
            border = BorderStroke(1.5.dp, ink),
            shadowElevation = 0.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Small plate chip shown above the bottom HUD (speed card) whenever a music track is known: a
 * music note with an up-chevron that opens the Now Playing plate on demand.
 */
@Composable
fun NowPlayingHandle(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.outline
    val shape = RW.chipCorner
    SignShadowBox(modifier = modifier, shape = shape, offset = 2.dp) {
        Surface(
            modifier = Modifier
                .clip(shape)
                .clickable(onClick = onClick),
            shape = shape,
            color = scheme.surface,
            contentColor = scheme.onSurface,
            border = BorderStroke(1.5.dp, ink),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.MusicNote,
                    contentDescription = s.t("Show the Now Playing player", "Afficher le lecteur"),
                    tint = scheme.primary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowUp,
                    contentDescription = null,
                    tint = ink,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}
