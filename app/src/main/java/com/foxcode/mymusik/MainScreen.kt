package com.foxcode.mymusik

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val DeepBlack = Color(0xFF0A0A0A)
private val TextWhite = Color(0xFFEEEEEE)
private val TextGrey = Color(0xFFAAAAAA)
private val DefaultAccent = Color(0xFFFFCC00)

@Composable
fun AiMusicAppTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = DefaultAccent,
        background = DeepBlack,
        surface = Color(0xFF1C1C1C),
        onPrimary = Color.Black,
        onBackground = TextWhite,
        onSurface = TextWhite
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun MainScreen(
    state: PlaybackUiState,
    onDownloadAndIndexClick: () -> Unit,
    onPrevTrackClick: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onNextTrackClick: () -> Unit,
    onLikeClick: () -> Unit,
    onDislikeClick: () -> Unit,
    onMoodChange: (Mood) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onTrackMoodOverrideChange: (String, TrackMoodOverride?) -> Unit,
    audioLevel: Float = 0f
) {
    val artwork = rememberArtwork(state.currentArtwork)
    val dominantColor = artwork?.accent ?: DefaultAccent
    var debugMenuVisible by rememberSaveable { mutableStateOf(false) }
    val playPauseTapTimes = remember { mutableStateListOf<Long>() }
    val animatedLevel by animateFloatAsState(
        targetValue = if (state.isPlaying) audioLevel else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "audioLevelSmooth"
    )

    fun handlePlayPauseTap() {
        onPlayPauseClick()

        val now = SystemClock.elapsedRealtime()
        val recentTaps = playPauseTapTimes.filter { now - it <= DEBUG_TAP_WINDOW_MS }
        playPauseTapTimes.clear()
        playPauseTapTimes.addAll(recentTaps)
        playPauseTapTimes.add(now)

        if (playPauseTapTimes.size >= DEBUG_TAP_COUNT) {
            playPauseTapTimes.clear()
            debugMenuVisible = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBlack)
    ) {
        LiquidBackground(
            baseColor = dominantColor,
            audioLevel = animatedLevel,
            modifier = Modifier.fillMaxSize()
        )

        Image(
            painter = painterResource(id = R.drawable.noise_overlay),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            alpha = 0.06f
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DeepBlack.copy(alpha = 0.6f))
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp)
        ) {
            val isCompact = maxHeight < 680.dp

            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (isCompact) 8.dp else 12.dp)
            ) {
                HeaderSection(
                    totalTracks = state.totalTracks,
                    totalFavorites = state.totalFavorites
                )

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    HeroArtwork(
                        image = artwork?.image,
                        accentColor = dominantColor,
                        audioLevel = animatedLevel,
                        isPlaying = state.isPlaying,
                        modifier = if (isCompact) {
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = this@BoxWithConstraints.maxHeight * 0.34f)
                        } else {
                            Modifier.fillMaxWidth()
                        }
                    )

                    Spacer(modifier = Modifier.height(if (isCompact) 16.dp else 24.dp))

                    TrackInfoSection(
                        title = state.currentTrackTitle ?: "FoxCode Music",
                        artist = state.currentArtist ?: "AI DJ Ready"
                    )

                    Spacer(modifier = Modifier.height(if (isCompact) 16.dp else 20.dp))

                    MoodSelectorPill(
                        currentMood = state.mood,
                        accentColor = dominantColor,
                        onMoodChange = onMoodChange
                    )

                    Spacer(modifier = Modifier.height(if (isCompact) 12.dp else 16.dp))

                    PlayerControls(
                        isFavorite = state.isFavorite,
                        isPlaying = state.isPlaying,
                        isBusy = state.isBusy,
                        accentColor = dominantColor,
                        repeatMode = state.repeatMode,
                        shuffleEnabled = state.shuffleEnabled,
                        onPrev = onPrevTrackClick,
                        onPlayPause = ::handlePlayPauseTap,
                        onNext = onNextTrackClick,
                        onLike = onLikeClick,
                        onDislike = onDislikeClick,
                        onToggleShuffle = onToggleShuffle,
                        onCycleRepeatMode = onCycleRepeatMode
                    )
                }

                FooterSection(
                    status = state.status,
                    isBusy = state.isBusy,
                    permissionRequired = state.permissionRequired,
                    onSync = onDownloadAndIndexClick
                )
            }
        }

        if (debugMenuVisible) {
            DebugMenuOverlay(
                state = state.debugMenu,
                accentColor = dominantColor,
                onClose = { debugMenuVisible = false },
                onTrackMoodOverrideChange = onTrackMoodOverrideChange
            )
        }
    }
}

private const val DEBUG_TAP_COUNT = 5
private const val DEBUG_TAP_WINDOW_MS = 2_000L

@Composable
private fun DebugMenuOverlay(
    state: DebugMenuUiState,
    accentColor: Color,
    onClose: () -> Unit,
    onTrackMoodOverrideChange: (String, TrackMoodOverride?) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBlack.copy(alpha = 0.96f))
            .systemBarsPadding()
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Debug mood menu",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextWhite
                    )
                    Text(
                        text = "5 taps on play/pause within 2 seconds",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextGrey
                    )
                }

                TextButton(onClick = onClose) {
                    Text("Close", color = accentColor)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DebugStatCard(
                    label = "Tracks",
                    value = state.totalTracks.toString(),
                    accentColor = accentColor,
                    modifier = Modifier.weight(1f)
                )
                DebugStatCard(
                    label = "Calm",
                    value = state.calmTracks.toString(),
                    accentColor = accentColor,
                    modifier = Modifier.weight(1f)
                )
                DebugStatCard(
                    label = "Fun",
                    value = state.funTracks.toString(),
                    accentColor = accentColor,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = "Auto uses the built-in model. Calm/Fun forces manual classification for that track.",
                style = MaterialTheme.typography.bodySmall,
                color = TextGrey
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.tracks, key = { it.id }) { track ->
                    DebugTrackRow(
                        track = track,
                        accentColor = accentColor,
                        onTrackMoodOverrideChange = onTrackMoodOverrideChange
                    )
                }
            }
        }
    }
}

@Composable
private fun DebugStatCard(
    label: String,
    value: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.05f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextGrey
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = accentColor
            )
        }
    }
}

@Composable
private fun DebugTrackRow(
    track: DebugTrackUiState,
    accentColor: Color,
    onTrackMoodOverrideChange: (String, TrackMoodOverride?) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.05f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextGrey,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildDebugTrackSubtitle(track),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextGrey
                )
            }

            SegmentedPill(
                options = listOf("Auto", "Calm", "Fun"),
                selectedIndex = when (track.override) {
                    null -> 0
                    TrackMoodOverride.CALM -> 1
                    TrackMoodOverride.FUN -> 2
                },
                accentColor = accentColor,
                onSelected = { index ->
                    val override = when (index) {
                        1 -> TrackMoodOverride.CALM
                        2 -> TrackMoodOverride.FUN
                        else -> null
                    }
                    onTrackMoodOverrideChange(track.id, override)
                }
            )
        }
    }
}

private fun buildDebugTrackSubtitle(track: DebugTrackUiState): String {
    val effective = when (track.effectiveMood) {
        TrackMoodOverride.CALM -> "effective calm"
        TrackMoodOverride.FUN -> "effective fun"
        null -> "effective auto"
    }
    return "calm %.2f  fun %.2f  •  %s".format(track.calmScore, track.funScore, effective)
}

@Composable
private fun LiquidBackground(
    baseColor: Color,
    audioLevel: Float,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "liquid_bg")
    val progress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(30000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "progress"
    )
    val angle = progress * (2f * PI.toFloat())

    Canvas(
        modifier = modifier.blur(
            radius = 80.dp,
            edgeTreatment = BlurredEdgeTreatment.Unbounded
        )
    ) {
        val width = size.width
        val height = size.height
        val beat = audioLevel * 0.15f

        drawRect(color = baseColor.copy(alpha = 0.2f))

        drawFluidBlob(
            center = Offset(width * 0.5f + cos(angle) * width * 0.3f, height * 0.4f + sin(angle + 1f) * height * 0.2f),
            radius = width * 0.6f * (1f + beat),
            color = baseColor,
            alpha = 0.6f
        )
        drawFluidBlob(
            center = Offset(width * 0.3f + cos(angle + 2f) * width * 0.35f, height * 0.6f + sin(angle + 0.5f) * height * 0.25f),
            radius = width * 0.55f * (1f + beat * 0.8f),
            color = Color(0xFFEF6C00),
            alpha = 0.5f
        )
        drawFluidBlob(
            center = Offset(width * 0.7f + cos(angle + 4f) * width * 0.25f, height * 0.3f + sin(angle + 2.5f) * height * 0.2f),
            radius = width * 0.45f * (1f + beat * 1.2f),
            color = Color(0xFF00BCD4),
            alpha = 0.45f
        )
    }
}

private fun DrawScope.drawFluidBlob(
    center: Offset,
    radius: Float,
    color: Color,
    alpha: Float
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                color.copy(alpha = alpha),
                color.copy(alpha = alpha * 0.5f),
                Color.Transparent
            ),
            center = center,
            radius = radius
        ),
        center = center,
        radius = radius,
        blendMode = BlendMode.Screen
    )
}

@Composable
private fun HeroArtwork(
    image: ImageBitmap?,
    accentColor: Color,
    audioLevel: Float,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val scale by animateFloatAsState(
        targetValue = if (isPlaying) 1f + (audioLevel * 0.05f) else 1f,
        label = "coverScale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .aspectRatio(1f)
            .scale(scale)
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
            modifier = Modifier.fillMaxSize(0.9f)
        ) {
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = "Artwork",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(accentColor.copy(alpha = 0.7f), DeepBlack)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.favorite_24dp),
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.size(64.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackInfoSection(title: String, artist: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp
            ),
            color = TextWhite,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = artist,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
            color = TextGrey,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MoodSelectorPill(
    currentMood: Mood,
    accentColor: Color,
    onMoodChange: (Mood) -> Unit
) {
    SegmentedPill(
        options = Mood.entries.map { it.name.lowercase().replaceFirstChar(Char::titlecase) },
        selectedIndex = Mood.entries.indexOf(currentMood),
        accentColor = accentColor,
        onSelected = { onMoodChange(Mood.entries[it]) }
    )
}

@Composable
private fun SegmentedPill(
    options: List<String>,
    selectedIndex: Int,
    accentColor: Color,
    onSelected: (Int) -> Unit
) {
    Surface(
        color = Color.White.copy(alpha = 0.06f),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val segmentWidth = maxWidth / options.size
            val transition = updateTransition(
                targetState = selectedIndex,
                label = "segmentedTransition"
            )

            val indicatorOffset by transition.animateDp(
                transitionSpec = {
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                },
                label = "indicatorOffset"
            ) { index -> segmentWidth * index }

            val indicatorWidth by transition.animateDp(
                transitionSpec = {
                    keyframes {
                        durationMillis = 350
                        segmentWidth at 0
                        segmentWidth * 1.25f at 140
                        segmentWidth at 350
                    }
                },
                label = "indicatorWidth"
            ) { segmentWidth }

            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(indicatorWidth)
                    .height(maxHeight)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(accentColor.copy(alpha = 0.95f), accentColor.copy(alpha = 0.7f))
                        )
                    )
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                options.forEachIndexed { index, label ->
                    val isSelected = index == selectedIndex
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) Color.Black else TextWhite,
                        animationSpec = tween(200),
                        label = "segmentColor"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                onSelected(index)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = textColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerControls(
    isFavorite: Boolean,
    isPlaying: Boolean,
    isBusy: Boolean,
    accentColor: Color,
    repeatMode: Int,
    shuffleEnabled: Boolean,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onLike: () -> Unit,
    onDislike: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit
) {
    val playPauseScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.05f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "playPauseScale"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(0.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDislike, modifier = Modifier.size(50.dp)) {
                Icon(
                    painter = painterResource(id = R.drawable.heart_broken_24dp),
                    contentDescription = "Dislike",
                    tint = accentColor,
                    modifier = Modifier.size(28.dp)
                )
            }

            IconButton(onClick = onPrev, modifier = Modifier.size(50.dp)) {
                Icon(
                    painter = painterResource(id = R.drawable.skip_previous_24dp),
                    contentDescription = "Previous",
                    tint = TextGrey,
                    modifier = Modifier.size(28.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(72.dp)
                    .scale(playPauseScale)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(accentColor, accentColor.copy(alpha = 0.8f))
                        )
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = !isBusy,
                        onClick = onPlayPause
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isBusy) {
                    CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(32.dp))
                } else {
                    AnimatedContent(
                        targetState = isPlaying,
                        transitionSpec = {
                            (scaleIn(initialScale = 0.8f) + fadeIn()) togetherWith
                                (scaleOut(targetScale = 0.8f) + fadeOut())
                        },
                        label = "playPauseIcon"
                    ) { playing ->
                        val iconId = if (playing) R.drawable.pause_24dp else R.drawable.play_arrow_24dp
                        Icon(
                            painter = painterResource(id = iconId),
                            contentDescription = "Play/Pause",
                            tint = Color.Black,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }

            IconButton(onClick = onNext, modifier = Modifier.size(50.dp)) {
                Icon(
                    painter = painterResource(id = R.drawable.skip_next_24dp),
                    contentDescription = "Next",
                    tint = TextGrey,
                    modifier = Modifier.size(28.dp)
                )
            }

            IconButton(onClick = onLike, modifier = Modifier.size(50.dp)) {
                Icon(
                    painter = painterResource(
                        id = if (isFavorite) R.drawable.favorite_full_24dp else R.drawable.favorite_24dp
                    ),
                    contentDescription = "Like",
                    tint = accentColor,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun FooterSection(
    status: String,
    isBusy: Boolean,
    permissionRequired: Boolean,
    onSync: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = if (isBusy) "Analysing your music..." else status,
            style = MaterialTheme.typography.bodySmall,
            color = TextGrey.copy(alpha = 0.7f),
            textAlign = TextAlign.Center
        )

        TextButton(onClick = onSync) {
            Text(if (permissionRequired) "Allow Access" else "index library", color = TextGrey)
        }
    }
}

@Composable
private fun HeaderSection(totalTracks: Int, totalFavorites: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center
    ) {
        Text(
            text = "MY MUSIK • $totalTracks TRACKS • $totalFavorites FAVORITES",
            style = MaterialTheme.typography.labelSmall,
            letterSpacing = 2.sp,
            color = TextGrey.copy(alpha = 0.7f)
        )
    }
}

@Immutable
private data class ArtworkVisual(val image: ImageBitmap, val accent: Color)

@Composable
private fun rememberArtwork(data: ByteArray?): ArtworkVisual? {
    return remember(data) {
        data?.let {
            val bitmap = BitmapFactory.decodeByteArray(it, 0, it.size) ?: return@let null
            ArtworkVisual(bitmap.asImageBitmap(), calcDominantColor(bitmap))
        }
    }
}

private fun calcDominantColor(bitmap: Bitmap): Color {
    val palette = Palette.from(bitmap).generate()
    val colorInt = palette.vibrantSwatch?.rgb
        ?: palette.dominantSwatch?.rgb
        ?: palette.darkVibrantSwatch?.rgb
        ?: DefaultAccent.value.toInt()
    return Color(colorInt)
}
