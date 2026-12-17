package io.mirr.plexplay.ui

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import android.view.KeyEvent as AndroidKeyEvent
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.content.res.ResourcesCompat
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.TimeBar
import io.mirr.plexplay.R
import io.mirr.plexplay.data.PlaybackQuality
import io.mirr.plexplay.data.PlaybackSource
import io.mirr.plexplay.data.PlaybackSubtitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.ArrayList
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private data class VlcTrack(
    val id: Int,
    val name: String,
)

private data class VlcAudioTrackFormat(
    val codec: String?,
    val channels: Int,
    val sampleRate: Int,
)

private fun readVlcAudioTrackFormat(player: MediaPlayer): VlcAudioTrackFormat? = runCatching {
    val selectedId = player.audioTrack
    if (selectedId < 0) return@runCatching null
    val media = player.media ?: return@runCatching null
    try {
        val track = (0 until media.trackCount)
            .mapNotNull { media.getTrack(it) as? IMedia.AudioTrack }
            .firstOrNull { it.id == selectedId } ?: return@runCatching null
        VlcAudioTrackFormat(
            codec = if (track.fourcc == 0x64687274) "truehd"
                else track.originalCodec.takeIf { isVlcTrueHdAudioCodec(it) } ?: track.codec,
            channels = track.channels,
            sampleRate = track.rate,
        )
    } finally {
        media.release()
    }
}.getOrNull()

private fun readVlcVideoFrameRate(player: MediaPlayer): Double? = runCatching {
    val selectedId = player.videoTrack
    if (selectedId < 0) return@runCatching null
    val media = player.media ?: return@runCatching null
    try {
        val track = (0 until media.trackCount).asSequence()
            .mapNotNull { media.getTrack(it) as? IMedia.VideoTrack }
            .firstOrNull { it.id == selectedId } ?: return@runCatching null
        if (track.frameRateNum <= 0 || track.frameRateDen <= 0) return@runCatching null
        track.frameRateNum.toDouble() / track.frameRateDen
    } finally { media.release() }
}.getOrNull()

private enum class VlcSettingsPage(
    val title: String,
) {
    MAIN("재생 설정"),
    SUBTITLE("자막 설정"),
    SUBTITLE_STYLE("자막 사용자 설정"),
    SUBTITLE_POSITION("자막 위치 · 세로쓰기"),
    SPEED("재생 속도"),
    DISPLAY("화면 설정"),
    DISPLAY_ADVANCED("고급 화면 설정"),
    AUDIO("오디오"),
    QUALITY("재생 품질 변환"),
    OPTIMIZATION("기기 성능 최적화"),
    STORAGE("저장공간"),
}

private enum class VlcGestureMode {
    VOLUME,
    BRIGHTNESS,
    SEEK,
    SCALE,
    SUBTITLE_POSITION,
}

private enum class VlcPictureMode(
    val storage: String,
    val label: String,
    val description: String,
    val brightness: Float,
    val contrast: Float,
    val blackLevel: Float,
    val colorDepth: Float,
    val colorTemperature: Float,
) {
    STANDARD("standard", "표준 화면", "원본에 가까운 균형 잡힌 화면", 0f, 0f, 0f, 0f, 0f),
    VIVID("vivid", "선명한 화면", "밝고 색감이 풍부한 화면", 10f, 12f, 0f, 12f, 3f),
    CINEMA("cinema", "영화 화면", "어두운 공간에서 편안한 색감", 3f, -4f, 0f, -3f, -8f),
    BRIGHT_ROOM("bright_room", "밝은 공간", "낮이나 조명이 밝은 공간용", 14f, 6f, 2f, 5f, 0f),
    EYE_COMFORT("eye_comfort", "눈이 편안한 화면", "밝기와 푸른빛을 낮춘 화면", -8f, -6f, 2f, -8f, -18f),
    CUSTOM("custom", "사용자 설정", "고급 화면 설정에서 직접 조정", 0f, 0f, 0f, 0f, 0f),
    ;

    companion object {
        fun fromStorage(value: String?): VlcPictureMode =
            entries.firstOrNull { it.storage == value } ?: STANDARD
    }
}

private data class VlcVideoSettings(
    val screenBrightness: Float = 100f,
    val pictureMode: VlcPictureMode = VlcPictureMode.STANDARD,
    val pictureBrightness: Float = 0f,
    val pictureContrast: Float = 0f,
    val pictureBlackLevel: Float = 0f,
    val pictureColorDepth: Float = 0f,
    val pictureColorTemperature: Float = 0f,
) {
    fun applyPictureMode(mode: VlcPictureMode): VlcVideoSettings = copy(
        pictureMode = mode,
        pictureBrightness = mode.brightness,
        pictureContrast = mode.contrast,
        pictureBlackLevel = mode.blackLevel,
        pictureColorDepth = mode.colorDepth,
        pictureColorTemperature = mode.colorTemperature,
    )
}

private const val VlcVideoSettingsSchemaKey = "vlc_video_settings_schema"
private const val VlcVideoSettingsSchema = 2
private const val VlcVideoPresetSchemaSuffix = "settings_schema"

/**
 * Keeps the neutral picture path truly neutral and rejects stale/corrupt values.
 *
 * Older builds shared the window-brightness preference with screen controls that
 * used a different scale. On the first schema-2 load, reset only that physical
 * display override to the current neutral default. Subsequent user adjustments
 * are retained. Named picture modes are canonical presets; only CUSTOM stores
 * independent slider values.
 */
private fun VlcVideoSettings.normalizedForPlayback(
    resetLegacyWindowBrightness: Boolean = false,
): VlcVideoSettings {
    val normalizedWindowBrightness = if (resetLegacyWindowBrightness) {
        VlcVideoSettings().screenBrightness
    } else {
        screenBrightness.takeIf { it.isFinite() }
            ?.coerceIn(1f, 100f)
            ?: VlcVideoSettings().screenBrightness
    }
    val normalizedPicture = when (pictureMode) {
        VlcPictureMode.CUSTOM -> copy(
            pictureBrightness = pictureBrightness.sanitizedVlcPictureValue(),
            pictureContrast = pictureContrast.sanitizedVlcPictureValue(),
            pictureBlackLevel = pictureBlackLevel.sanitizedVlcPictureValue(),
            pictureColorDepth = pictureColorDepth.sanitizedVlcPictureValue(),
            pictureColorTemperature = pictureColorTemperature.sanitizedVlcPictureValue(),
        )
        else -> applyPictureMode(pictureMode)
    }
    return normalizedPicture.copy(screenBrightness = normalizedWindowBrightness)
}

private fun Float.sanitizedVlcPictureValue(): Float =
    takeIf { it.isFinite() }?.coerceIn(-50f, 50f) ?: 0f

private enum class VlcVideoScale(
    val storage: String,
    val label: String,
    val scaleX: Float,
    val scaleY: Float,
) {
    SMALL("small", "화면 축소 · 85%", .85f, .85f),
    FILL("fill", "화면 꽉 채우기 · 가장자리 잘림", 1f, 1f),
    FIT("fit", "화면 맞춤 · 100%", 1f, 1f),
    ZOOM("zoom", "화면 확대 · 115%", 1.15f, 1.15f),
    ZOOM_LARGE("zoom_large", "화면 확대 · 130%", 1.3f, 1.3f),
    STRETCH("stretch", "가로 늘이기 · 112%", 1.12f, 1f),
    ;

    companion object {
        fun fromStorage(value: String?): VlcVideoScale =
            entries.firstOrNull { it.storage == value } ?: FIT
    }
}

private enum class VlcSubtitleFont(
    val storage: String,
    val label: String,
) {
    SYSTEM("system", "시스템 기본"),
    ASIA_B("asia_cinema_b", "a시네마B"),
    ASIA_M("asia_cinema_m", "a시네마M"),
    ASIA_L("asia_cinema_l", "a시네마L"),
    CUSTOM("custom", "사용자 폰트"),
    GOWUN("gowun", "고운바탕"),
    GOTHIC("gothic", "고딕체"),
    SERIF("serif", "명조체"),
    ROUNDED("rounded", "둥근 고딕"),
    ;

    companion object {
        fun fromStorage(value: String?): VlcSubtitleFont =
            when (value) {
                "cinema" -> ASIA_B
                else -> entries.firstOrNull { it.storage == value } ?: SYSTEM
            }
    }
}

private enum class VlcSubtitleEdge(
    val storedValue: Int,
    val label: String,
) {
    NONE(0, "없음"),
    OUTLINE(1, "외곽선"),
    SHADOW(2, "그림자"),
    ;

    companion object {
        fun fromStoredValue(value: Int): VlcSubtitleEdge =
            entries.firstOrNull { it.storedValue == value } ?: OUTLINE
    }
}

private data class VlcSubtitleStyle(
    val font: VlcSubtitleFont = VlcSubtitleFont.SYSTEM,
    val sizePercent: Int = 100,
    val color: Int = AndroidColor.WHITE,
    val background: Int = AndroidColor.TRANSPARENT,
    val edgeColor: Int = AndroidColor.BLACK,
    val edge: VlcSubtitleEdge = VlcSubtitleEdge.OUTLINE,
    val horizontalOffsetPercent: Int = 0,
    val verticalOffsetPercent: Int = 0,
    val verticalWriting: Boolean = false,
)

private val VlcSubtitleSizes = listOf(50, 75, 100, 125, 150, 200)
private val VlcSubtitleColors = listOf(
    "흰색" to AndroidColor.WHITE,
    "노란색" to AndroidColor.YELLOW,
    "하늘색" to AndroidColor.CYAN,
    "연두색" to AndroidColor.GREEN,
)
private val VlcSubtitleBackgrounds = listOf(
    "투명" to AndroidColor.TRANSPARENT,
    "반투명" to 0x99000000.toInt(),
    "검정" to AndroidColor.BLACK,
)
private val VlcSubtitleEdgeColors = listOf(
    "검정" to AndroidColor.BLACK,
    "흰색" to AndroidColor.WHITE,
    "파랑" to AndroidColor.BLUE,
)

@Composable
fun VlcPlayerScreen(
    source: PlaybackSource,
    playbackQuality: PlaybackQuality,
    hasPreviousPlayback: Boolean,
    previousPlaybackTitle: String?,
    hasNextPlayback: Boolean,
    nextPlaybackTitle: String?,
    autoPlayNext: Boolean,
    onPlaybackQualityChanged: (PlaybackQuality, Long) -> Unit,
    onAutoPlayNextChanged: (Boolean) -> Unit,
    onPlayPrevious: (Long) -> Unit,
    onPlayNext: (Long) -> Unit,
    onClose: () -> Unit,
    onPlaybackCompleted: (PlaybackSource, Long) -> Unit,
    onProgress: (PlaybackSource, Long, String) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as? Activity
    val preferences = remember {
        context.getSharedPreferences("player_settings", Context.MODE_PRIVATE)
    }
    val audioManager = remember {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    var subtitleStyle by remember {
        val loaded = preferences.loadVlcSubtitleStyle()
        val storedCustomFont = File(context.filesDir, "custom_subtitle_font")
        mutableStateOf(
            if (
                loaded.font == VlcSubtitleFont.CUSTOM &&
                (!storedCustomFont.isFile || storedCustomFont.length() == 0L)
            ) {
                loaded.copy(font = VlcSubtitleFont.GOWUN)
            } else {
                loaded
            },
        )
    }
    var draftSubtitleStyle by remember { mutableStateOf(subtitleStyle) }
    var rendererRevision by remember { mutableIntStateOf(0) }
    var videoLayout by remember { mutableStateOf<VLCVideoLayout?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var controlsVisible by remember { mutableStateOf(false) }
    var settingsVisible by remember { mutableStateOf(false) }
    var settingsPage by remember { mutableStateOf(VlcSettingsPage.MAIN) }
    var playbackSpeed by remember {
        mutableFloatStateOf(preferences.getFloat("playback_speed", 1f))
    }
    var videoScale by remember {
        mutableStateOf(VlcVideoScale.fromStorage(preferences.getString("video_scale_mode", null)))
    }
    var videoSettings by remember {
        mutableStateOf(preferences.loadVlcVideoSettings())
    }
    var optimizationMode by remember {
        mutableStateOf(
            VlcOptimizationMode.fromStorage(
                preferences.getString("device_optimization_mode", null),
            ),
        )
    }
    var decoderMode by remember {
        mutableStateOf(VlcDecoderMode.fromStorage(preferences.getString("vlc_decoder_mode", null)))
    }
    var softwareFallbackUsed by remember(source.playbackId, decoderMode) { mutableStateOf(false) }
    var detectedVideoFrameRate by remember(source.playbackId) { mutableStateOf(source.videoFrameRate) }
    var frameRateController by remember { mutableStateOf<VideoFrameRateController?>(null) }
    var playbackHasProgressed by remember(source.playbackId, decoderMode) { mutableStateOf(false) }
    val lowMemoryDevice = remember(context) {
        runCatching {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            manager.isLowRamDevice || manager.memoryClass < 192
        }.getOrDefault(true)
    }
    val bufferProfile = remember(optimizationMode, source, lowMemoryDevice) {
        vlcBufferProfile(
            optimizationMode, source.videoWidth, source.videoHeight,
            source.videoFrameRate, lowMemoryDevice,
        )
    }
    var resumePausedAfterRestart by remember(source.playbackId) { mutableStateOf(false) }
    var selectedVideoPreset by remember { mutableIntStateOf(0) }
    var gestureFeedback by remember { mutableStateOf<String?>(null) }
    var gestureFeedbackRevision by remember { mutableIntStateOf(0) }
    var controlsInteractionRevision by remember { mutableIntStateOf(0) }
    var leftLongPressSeeking by remember { mutableStateOf(false) }
    var rightLongPressSeeking by remember { mutableStateOf(false) }
    val remoteSeek = remember(source.playbackId, source.url, rendererRevision) { RemoteSeekState() }
    val remoteSeekAnchor = remember(remoteSeek) { RemoteSeekAnchor() }
    val remoteSeekInput = remember(remoteSeek) { RemoteSeekKeyInput() }
    var confirmLongPressConsumed by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var positionMs by remember(source.playbackId) {
        mutableLongStateOf(source.resumePositionMs)
    }
    var durationMs by remember(source.playbackId) {
        mutableLongStateOf(source.durationMs.coerceAtLeast(1L))
    }
    var seekPreview by remember(source.playbackId) {
        mutableFloatStateOf(source.resumePositionMs.toFloat())
    }
    var draggingProgress by remember { mutableStateOf(false) }
    var audioTracks by remember { mutableStateOf(emptyList<VlcTrack>()) }
    var subtitleTracks by remember { mutableStateOf(emptyList<VlcTrack>()) }
    val plexSubtitleChoices = remember(source.subtitles, source.compatibilitySubtitles) {
        (source.subtitles + source.compatibilitySubtitles).distinctBy { it.stableId }
    }
    var selectedAudioTrack by remember { mutableIntStateOf(-1) }
    var defaultAudioTrack by remember(source.ratingKey) { mutableIntStateOf(-1) }
    var automaticAudioSelection by remember(source.ratingKey) { mutableStateOf(true) }
    var preferredAudioTrack by remember(source.ratingKey) { mutableStateOf<Int?>(null) }
    var audioOutputMode by remember { mutableStateOf(loadVlcAudioOutputMode(context)) }
    var audioTrackFormat by remember(source.url) { mutableStateOf<VlcAudioTrackFormat?>(null) }
    var audioRouteRevision by remember { mutableIntStateOf(0) }
    var audioPassthroughFailed by remember(source.url) { mutableStateOf(false) }
    var appliedAudioPassthrough by remember(source.url) { mutableStateOf(false) }
    val audioOutputDecision = remember(
        audioOutputMode, audioTrackFormat, source.audioCodec,
        audioRouteRevision, audioPassthroughFailed, playbackSpeed,
    ) {
        when {
            audioPassthroughFailed -> VlcAudioOutputDecision(
                false, "PCM · 호환 출력", "디지털 출력 실패로 PCM을 사용합니다.",
            )
            kotlin.math.abs(playbackSpeed - 1f) > .001f -> VlcAudioOutputDecision(
                false, "PCM · 배속 재생", "배속 조절 중에는 앱에서 오디오를 해독합니다.",
            )
            else -> detectVlcAudioOutput(
                context, audioOutputMode,
                audioTrackFormat?.codec ?: source.audioCodec,
                audioTrackFormat?.channels, audioTrackFormat?.sampleRate,
            )
        }
    }
    var selectedSubtitleTrack by remember { mutableIntStateOf(-1) }
    var subtitlesDisabled by remember(source.ratingKey) { mutableStateOf(false) }
    var preferredSubtitleTrack by remember(source.ratingKey) { mutableStateOf<Int?>(null) }
    var selectedPlexSubtitleId by remember(source.ratingKey) {
        mutableStateOf(
            plexSubtitleChoices.firstOrNull { it.isPreferredKoreanTextSubtitle() }?.stableId
                ?: plexSubtitleChoices.firstOrNull { it.selected }?.stableId,
        )
    }
    val selectedPlexSubtitle = plexSubtitleChoices.firstOrNull {
        it.stableId == selectedPlexSubtitleId
    }
    val selectedExternalSubtitleUrl = selectedPlexSubtitle?.url
    var restorePositionMs by remember(source.playbackId) {
        mutableLongStateOf(source.resumePositionMs)
    }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val controlsFocusRequester = remember { FocusRequester() }
    var transportView by remember { mutableStateOf<PlayerControlView?>(null) }
    val settingsButtonFocusRequester = remember { FocusRequester() }
    val latestAutoPlayNext by rememberUpdatedState(autoPlayNext)
    val latestHasNextPlayback by rememberUpdatedState(hasNextPlayback)
    val latestOnPlaybackCompleted by rememberUpdatedState(onPlaybackCompleted)
    val latestOnProgress by rememberUpdatedState(onProgress)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val latestPlaybackSpeed by rememberUpdatedState(playbackSpeed)

    DisposableEffect(audioManager) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                audioRouteRevision++
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                audioRouteRevision++
            }
        }
        val registered = runCatching {
            audioManager.registerAudioDeviceCallback(callback, mainHandler)
        }.isSuccess
        onDispose {
            if (registered) runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
        }
    }

    LaunchedEffect(audioOutputMode, audioTrackFormat) {
        if (audioOutputMode != VlcAudioOutputMode.PCM && audioTrackFormat != null) {
            // A user can switch between already-connected outputs without a device callback.
            while (true) {
                delay(2_000L)
                if (isPlaying || settingsVisible) audioRouteRevision++
            }
        }
    }

    LaunchedEffect(
        mediaPlayer, audioOutputDecision.passthrough, playbackSpeed,
        audioTrackFormat, appliedAudioPassthrough,
    ) {
        val player = mediaPlayer ?: return@LaunchedEffect
        val requested = audioOutputDecision.passthrough
        if (requested != appliedAudioPassthrough) {
            val accepted = runCatching { player.setAudioDigitalOutputEnabled(requested) }
                .getOrDefault(false)
            if (accepted) {
                appliedAudioPassthrough = requested
            } else {
                runCatching { player.setAudioDigitalOutputEnabled(false) }
                appliedAudioPassthrough = false
                audioPassthroughFailed = true
            }
        }
        runCatching { player.rate = playbackSpeed }
    }
    val customFontFile = remember { File(context.filesDir, "custom_subtitle_font") }
    var customFontRevision by remember { mutableIntStateOf(0) }
    val selectedAppTextSubtitle = selectedPlexSubtitle
        ?.takeUnless { subtitlesDisabled }
        ?.takeIf { it.isManualTextSubtitle() }
    // A new selection must never inherit another sidecar's cues, loading
    // result, or renderer ownership, even when the two URLs happen to match.
    var styledSubtitleCues by remember(source.ratingKey, selectedAppTextSubtitle) {
        mutableStateOf<List<ManualSubtitleCue>?>(null)
    }
    var styledSubtitleText by remember(source.ratingKey, selectedAppTextSubtitle) { mutableStateOf("") }
    var styledSubtitleLoading by remember(source.ratingKey, selectedAppTextSubtitle) {
        mutableStateOf(selectedAppTextSubtitle != null)
    }
    var styledSubtitleLoadFailed by remember(source.ratingKey, selectedAppTextSubtitle) {
        mutableStateOf(false)
    }
    val useStyledSubtitleOverlay =
        !subtitlesDisabled && selectedAppTextSubtitle != null &&
            !styledSubtitleCues.isNullOrEmpty()
    val automaticSubtitleSelection = !subtitlesDisabled &&
        preferredSubtitleTrack == null &&
        selectedExternalSubtitleUrl == null
    val preferredNativeTrackName = preferredSubtitleTrack?.let { preferredId ->
        subtitleTracks.firstOrNull { it.id == preferredId }?.name
    }
    // Use Media3 as a subtitle-only companion after the direct loader fails
    // or when a LibVLC-discovered track was selected. Video and
    // audio renderers are disabled inside the bridge, so VLC remains the sole
    // A/V decoder.
    val subtitleBridgeEnabled = !subtitlesDisabled &&
        !useStyledSubtitleOverlay &&
        (
            (selectedAppTextSubtitle != null && styledSubtitleLoadFailed) ||
                selectedPlexSubtitle == null
            )
    val subtitleBridge = rememberUniversalSubtitleBridge(
        source = source,
        enabled = subtitleBridgeEnabled,
        selectedPlexSubtitleId = selectedPlexSubtitleId,
        preferredNativeTrackName = preferredNativeTrackName,
        automatic = automaticSubtitleSelection,
        vlcPlayer = mediaPlayer,
        playbackPositionMs = positionMs,
        mainPlayerIsPlaying = isPlaying,
        playbackSpeed = playbackSpeed,
    )
    val useCompanionSubtitleOverlay = subtitleBridgeEnabled && subtitleBridge.active
    val useAppSubtitleOverlay = useStyledSubtitleOverlay || useCompanionSubtitleOverlay
    val appSubtitleOwnsSelection = appOwnsVlcSubtitleSelection(
        disabled = subtitlesDisabled,
        textSelected = selectedAppTextSubtitle != null,
        externalTextSelected = selectedAppTextSubtitle?.isEmbedded == false,
        directLoadFailed = styledSubtitleLoadFailed,
        directOverlayActive = useStyledSubtitleOverlay,
        bridgeEnabled = subtitleBridgeEnabled,
        bridgeActive = subtitleBridge.active,
        bridgePreparing = subtitleBridge.status == UniversalSubtitleBridgeStatus.PREPARING,
        bridgeBitmapOnly = subtitleBridge.bitmapOnly,
    )
    val appSubtitleText = if (useStyledSubtitleOverlay) {
        styledSubtitleText
    } else {
        subtitleBridge.text
    }
    val subtitleRendererStatus = when {
        subtitlesDisabled -> null
        useStyledSubtitleOverlay -> "사용자 자막 적용됨 · 자막 파일 직접 읽기"
        useCompanionSubtitleOverlay -> "사용자 자막 적용됨 · 원본 텍스트 트랙"
        styledSubtitleLoading -> "사용자 자막 준비 중… · 영상은 계속 재생됩니다"
        subtitleBridgeEnabled &&
            subtitleBridge.status == UniversalSubtitleBridgeStatus.PREPARING ->
            "사용자 자막 준비 중…"
        subtitleBridge.bitmapOnly -> "이미지 자막 · 글꼴/색상 변경 불가"
        selectedAppTextSubtitle?.isEmbedded == false && styledSubtitleLoadFailed ->
            "외부 자막을 읽지 못했습니다 · 다른 자막을 선택해 주세요"
        subtitleBridgeEnabled &&
            subtitleBridge.status in setOf(
                UniversalSubtitleBridgeStatus.NO_TEXT_TRACKS,
                UniversalSubtitleBridgeStatus.NO_SELECTED_TRACK,
                UniversalSubtitleBridgeStatus.ERROR,
            ) -> "VLC 원본 자막 · 사용자 설정 제한"
        selectedPlexSubtitle != null && !selectedPlexSubtitle.isManualTextSubtitle() ->
            "이미지 또는 원본 형식 자막 · 사용자 설정 제한"
        else -> null
    }
    val subtitleRendererLimited = subtitleRendererStatus?.contains("제한") == true ||
        subtitleRendererStatus?.contains("변경 불가") == true ||
        subtitleRendererStatus?.contains("읽지 못했습니다") == true
    val latestSubtitlesDisabled by rememberUpdatedState(subtitlesDisabled)
    val latestSelectedExternalSubtitleUrl by rememberUpdatedState(selectedExternalSubtitleUrl)
    val latestSelectedAppTextSubtitle by rememberUpdatedState(selectedAppTextSubtitle)
    val latestPreferredSubtitleTrack by rememberUpdatedState(preferredSubtitleTrack)
    val latestAppSubtitleOwnsSelection by rememberUpdatedState(appSubtitleOwnsSelection)
    val styledSubtitleTypeface = remember(subtitleStyle.font, customFontRevision) {
        resolveVlcSubtitleTypeface(context, subtitleStyle.font, customFontFile)
    }
    val subtitleDrag = remember(source.playbackId, source.url, subtitleStyle) { SubtitleDragState() }
    var longPressSubtitleMoving by remember(source.playbackId, source.url) { mutableStateOf(false) }
    var longPressSubtitleText by remember(source.playbackId, source.url) { mutableStateOf("") }
    val displayedSubtitleText = if (longPressSubtitleMoving) longPressSubtitleText else appSubtitleText
    val subtitleDragPreview = subtitleDrag.preview
    val sharedSubtitleAppearance = remember(subtitleStyle, subtitleDragPreview) {
        subtitleStyle.toSharedSubtitleAppearance().let { appearance ->
            subtitleDragPreview?.let { position ->
                appearance.copy(
                    horizontalOffsetPercent = position.horizontal,
                    verticalOffsetPercent = position.vertical,
                )
            } ?: appearance
        }
    }

    fun applySubtitleStyleChange(updated: VlcSubtitleStyle) {
        if (updated == subtitleStyle && updated == draftSubtitleStyle) return
        val position = preferences.resolveSubtitlePositionChange(
            previousVertical = subtitleStyle.verticalWriting,
            nextVertical = updated.verticalWriting,
            previousX = subtitleStyle.horizontalOffsetPercent,
            previousY = subtitleStyle.verticalOffsetPercent,
            nextX = updated.horizontalOffsetPercent,
            nextY = updated.verticalOffsetPercent,
        )
        val resolved = updated.copy(
            horizontalOffsetPercent = position.first,
            verticalOffsetPercent = position.second,
        )
        draftSubtitleStyle = resolved
        subtitleStyle = resolved
        preferences.saveVlcSubtitleStyle(resolved)
        // App-rendered text updates immediately. Never tear down a running
        // 4K decoder for a font, color, size, or position change. Bitmap/native
        // fallback tracks explicitly report their styling limitations.
    }

    val fontPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val result = runCatching {
                val pendingFontFile = File(context.cacheDir, "pending_vlc_subtitle_font")
                context.contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input)
                    pendingFontFile.outputStream().use(input::copyTo)
                }
                require(pendingFontFile.length() in 1..32_000_000)
                android.graphics.Typeface.createFromFile(pendingFontFile)
                pendingFontFile.copyTo(customFontFile, overwrite = true)
                pendingFontFile.delete()
                val displayName = context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
                preferences.edit()
                    .putString("custom_subtitle_font_name", displayName ?: "사용자 폰트")
                    .apply()
                customFontRevision++
                applySubtitleStyleChange(
                    subtitleStyle.copy(font = VlcSubtitleFont.CUSTOM),
                )
            }
            Toast.makeText(
                context,
                if (result.isSuccess) "사용자 글꼴을 불러왔습니다." else "글꼴 파일을 열 수 없습니다.",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun updateTrackLists(player: MediaPlayer) {
        readVlcVideoFrameRate(player)?.let { detectedVideoFrameRate = it }
        audioTrackFormat = readVlcAudioTrackFormat(player)
        audioTracks = player.audioTracks.orEmpty().map { VlcTrack(it.id, it.name) }
        subtitleTracks = player.spuTracks.orEmpty().map { VlcTrack(it.id, it.name) }
        selectedAudioTrack = player.audioTrack
        if (defaultAudioTrack < 0 && player.audioTrack >= 0) defaultAudioTrack = player.audioTrack
        selectedSubtitleTrack = player.spuTrack
    }

    fun prepareAudioTrackChange(player: MediaPlayer): Boolean {
        if (appliedAudioPassthrough &&
            !runCatching { player.setAudioDigitalOutputEnabled(false) }.getOrDefault(false)
        ) {
            errorMessage = "오디오 출력을 변경하지 못했습니다. 잠시 후 다시 시도해 주세요."
            return false
        }
        appliedAudioPassthrough = false
        audioTrackFormat = null
        return true
    }

    fun showGestureFeedback(message: String) {
        controlsInteractionRevision++
        gestureFeedback = message
        gestureFeedbackRevision++
    }

    fun remoteSeekDuration(): Long = mediaPlayer?.length?.takeIf { it > 0L } ?: source.durationMs

    fun progressPosition(): Long = remoteSeekAnchor.baseOrFallback(
        mediaPlayer?.time, positionMs, android.os.SystemClock.uptimeMillis(), isBuffering,
    )

    fun commitRemoteSeek(): Long? {
        val player = mediaPlayer ?: run { remoteSeek.cancel(); return null }
        val target = remoteSeek.finish(remoteSeekDuration()) ?: return null
        remoteSeekAnchor.issued(target, android.os.SystemClock.uptimeMillis())
        player.setTime(target, true)
        positionMs = target
        seekPreview = target.toFloat()
        controlsVisible = true
        showGestureFeedback("이동 ${formatVlcTime(target)}")
        return target
    }

    fun cancelRemoteSeek(resetInput: Boolean = true) {
        remoteSeek.cancel()
        if (resetInput) remoteSeekInput.reset()
        leftLongPressSeeking = false
        rightLongPressSeeking = false
    }
    val latestCancelRemoteSeek by rememberUpdatedState({ remoteSeekAnchor.clear(); cancelRemoteSeek(resetInput = false) })

    fun openSettings(page: VlcSettingsPage = VlcSettingsPage.MAIN) {
        commitRemoteSeek()
        cancelRemoteSeek()
        audioRouteRevision++
        controlsVisible = false
        settingsPage = page
        settingsVisible = true
    }

    fun navigateBackFromSettings() {
        when {
            settingsPage == VlcSettingsPage.DISPLAY_ADVANCED -> {
                settingsPage = VlcSettingsPage.DISPLAY
            }
            settingsPage == VlcSettingsPage.SUBTITLE_STYLE -> {
                settingsPage = VlcSettingsPage.SUBTITLE
            }
            settingsPage == VlcSettingsPage.SUBTITLE_POSITION -> {
                settingsPage = VlcSettingsPage.SUBTITLE_STYLE
            }
            settingsPage != VlcSettingsPage.MAIN -> {
                settingsPage = VlcSettingsPage.MAIN
            }
            else -> settingsVisible = false
        }
    }

    fun updateVideoSettings(value: VlcVideoSettings) {
        val normalized = value.normalizedForPlayback()
        selectedVideoPreset = 0
        videoSettings = normalized
        preferences.saveVlcVideoSettings(normalized)
        applyVlcWindowBrightness(activity, normalized.screenBrightness)
        videoLayout?.let { applyVlcVideoAppearance(it, normalized) }
    }

    fun seekBy(deltaMs: Long, deferred: Boolean = false) {
        val player = mediaPlayer ?: return
        val now = android.os.SystemClock.uptimeMillis()
        val clock = remoteSeekAnchor.baseOrFallback(player.time, positionMs, now, isBuffering)
        val target = if (deferred) {
            remoteSeek.hold(deltaMs, clock, remoteSeekDuration(), now)
        } else remoteSeek.step(deltaMs, clock, remoteSeekDuration())
        if (target == null) return
        updateRemoteSeekPreview(transportView, target, formatVlcTime(target))
        controlsVisible = true
        showGestureFeedback(
            if (deferred) "이동 ${formatVlcTime(target)}"
            else if (deltaMs >= 0) "+${formatVlcTime(deltaMs)}" else "−${formatVlcTime(-deltaMs)}",
        )
    }

    LaunchedEffect(remoteSeek, remoteSeek.isHolding, remoteSeek.revision) {
        if (!remoteSeek.isHolding && remoteSeek.previewMs != null) {
            delay(RemoteSeekTapCoalesceMs)
            commitRemoteSeek()
        }
    }
    LaunchedEffect(remoteSeek, remoteSeek.isHolding) {
        if (remoteSeek.isHolding) {
            controlsVisible = true
            while (remoteSeek.isHolding) {
                delay(RemoteSeekFrameMs)
                val now = android.os.SystemClock.uptimeMillis()
                if (remoteSeek.holdExpired(now)) {
                    commitRemoteSeek()
                } else remoteSeek.advanceHold(now, remoteSeekDuration())?.let { target ->
                    val label = formatVlcTime(target)
                    updateRemoteSeekPreview(transportView, target, label)
                    showGestureFeedback("이동 $label")
                }
            }
        }
    }
    DisposableEffect(remoteSeek) { onDispose { remoteSeek.cancel() } }

    fun togglePlayback() {
        val wasPlaying = isPlaying || mediaPlayer?.isPlaying == true
        commitRemoteSeek()
        cancelRemoteSeek()
        val player = mediaPlayer ?: return
        if (wasPlaying) player.pause() else player.play()
        controlsVisible = true
    }

    DisposableEffect(activity) {
        val window = activity?.window
        val previousOrientation = activity?.requestedOrientation
        val previousScreenBrightness = window?.attributes?.screenBrightness
        val insetsController = window?.let {
            WindowCompat.getInsetsController(it, it.decorView)
        }
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            insetsController?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController?.hide(WindowInsetsCompat.Type.systemBars())
            applyVlcWindowBrightness(activity, videoSettings.screenBrightness)
        }
        if (activity != null) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            cleanupPlayback(
                onFailure = { step, error -> Log.w("PlexPlayUniversal", "VLC window cleanup: $step", error) },
                "screen flag" to { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); Unit },
                "system bars" to { insetsController?.show(WindowInsetsCompat.Type.systemBars()); Unit },
                "orientation" to {
                    if (activity != null && previousOrientation != null) activity.requestedOrientation = previousOrientation
                },
                "brightness" to {
                    if (window != null && previousScreenBrightness != null) {
                        window.attributes = window.attributes.apply { screenBrightness = previousScreenBrightness }
                    }
                },
            )
        }
    }

    val transportCallbacks by rememberUpdatedState(
        Triple<(Boolean) -> Unit, (Long) -> Unit, (Boolean) -> Unit>(
            { play ->
                commitRemoteSeek()
                cancelRemoteSeek()
                controlsInteractionRevision++
                if (play) mediaPlayer?.play() else mediaPlayer?.pause()
            },
            { target ->
                remoteSeekAnchor.clear()
                cancelRemoteSeek()
                controlsInteractionRevision++
                mediaPlayer?.setTime(target, true)
                positionMs = target
                seekPreview = target.toFloat()
            },
            { next ->
                val position = commitRemoteSeek() ?: progressPosition()
                cancelRemoteSeek()
                controlsInteractionRevision++
                if (next) onPlayNext(position) else onPlayPrevious(position)
            },
        ),
    )
    val transportPlayer = remember(source.playbackId) {
        VlcTransportPlayer(
            { transportCallbacks.first(it) }, { transportCallbacks.second(it) },
            { transportCallbacks.third(false) }, { transportCallbacks.third(true) },
        )
    }
    SideEffect {
        transportPlayer.update(TransportSnapshot(
            remoteSeek.previewMs ?: positionMs, durationMs, isPlaying, isBuffering, hasPreviousPlayback, hasNextPlayback,
        ))
    }
    DisposableEffect(transportPlayer) {
        onDispose { transportPlayer.release() }
    }

    DisposableEffect(source.playbackId, source.ratingKey, source.url, videoLayout, rendererRevision) {
        val layout = videoLayout
        if (layout == null) {
            onDispose { }
        } else {
            val libVlc = try {
                val args = buildVlcArguments(
                    context,
                    subtitleStyle,
                    customFontFile,
                    optimizationMode,
                    bufferProfile,
                )
                LibVLC(context.applicationContext, args)
            } catch (error: Throwable) {
                Log.e("PlexPlayUniversal", "LibVLC initialization failed", error)
                mainHandler.post {
                    isPlaying = false
                    isBuffering = false
                    controlsVisible = true
                    errorMessage = "호환 재생 엔진을 시작할 수 없습니다. 앱을 다시 실행해 주세요."
                }
                return@DisposableEffect onDispose { }
            }
            val player = try {
                MediaPlayer(libVlc).also {
                    // Use Android's routed output. Never force unknown HDMI encodings.
                    runCatching { it.setAudioOutput("android_audiotrack") }
                    runCatching { it.setAudioDigitalOutputEnabled(false) }
                    appliedAudioPassthrough = false
                }
            } catch (error: Throwable) {
                Log.e("PlexPlayUniversal", "VLC player creation failed", error)
                runCatching { libVlc.release() }
                mainHandler.post {
                    isPlaying = false
                    isBuffering = false
                    controlsVisible = true
                    errorMessage = "호환 재생기를 만들 수 없습니다."
                }
                return@DisposableEffect onDispose { }
            }
            var pendingSeek = restorePositionMs.coerceAtLeast(0L)
            var pauseOnFirstPlaying = resumePausedAfterRestart
            var completed = false
            val playbackUrls = (listOf(source.url) + source.fallbackUrls)
                .filter(String::isNotBlank)
                .distinct()
                .ifEmpty { listOf(source.url) }
            var playbackUrlIndex = 0
            var reconnectAttempts = 0
            var restartingPlayback = false
            var restartGeneration = 0
            var externalSubtitleAttached = false
            var recoveryAnchorMs = pendingSeek
            var playbackObservedPlaying = false
            var playbackObservedProgress = false
            var playbackStartPositionMs = pendingSeek
            var disposed = false

            fun startPlaybackUrl(url: String, resumeAtMs: Long) {
                // Handle errors from the new Media even if it never reaches Playing.
                restartingPlayback = false
                // A new Media may select another audio track: do not reuse its old HDMI proof.
                audioTrackFormat = null
                appliedAudioPassthrough = false
                runCatching { player.setAudioDigitalOutputEnabled(false) }
                pendingSeek = resumeAtMs.coerceAtLeast(0L)
                recoveryAnchorMs = pendingSeek
                playbackStartPositionMs = pendingSeek
                playbackObservedPlaying = false
                playbackObservedProgress = false
                externalSubtitleAttached = false
                try {
                    val media = Media(libVlc, Uri.parse(url.withPlexToken(source.token)))
                    val decoder = vlcDecoderConfiguration(decoderMode, softwareFallbackUsed)
                    // A fresh Media must not retain its previous hardware option.
                    // Keep native audio and subtitle decoders available.
                    media.setHWDecoderEnabled(decoder.useHardware, false)
                    decoder.mediaOptions.forEach(media::addOption)
                    media.addOption(":network-caching=${bufferProfile.networkMs}")
                    media.addOption(":file-caching=${bufferProfile.fileMs}")
                    media.addOption(":http-user-agent=Plex Play Universal/1.0")
                    player.media = media
                    media.release()
                    player.play()
                } catch (error: Throwable) {
                    Log.e("PlexPlayUniversal", "VLC media start failed", error)
                    restartingPlayback = false
                    isPlaying = false
                    isBuffering = false
                    controlsVisible = true
                    errorMessage = "호환 재생 스트림을 열 수 없습니다."
                }
            }

            fun schedulePlaybackUrl(url: String, resumeAtMs: Long) {
                restartingPlayback = true
                val scheduledGeneration = ++restartGeneration
                // Stop first, then give the native decoder time to tear down.
                // Starting another Media from an error callback without this
                // gap can crash some OTT MediaCodec implementations.
                runCatching { player.stop() }
                mainHandler.postDelayed(
                    {
                        if (disposed || scheduledGeneration != restartGeneration) {
                            return@postDelayed
                        }
                        startPlaybackUrl(url, resumeAtMs)
                    },
                    450L,
                )
            }

            fun recoverPlayback(resumeAtMs: Long): Boolean {
                if (restartingPlayback) return true
                return when {
                    reconnectAttempts < 2 -> {
                        reconnectAttempts++
                        isBuffering = true
                        controlsVisible = true
                        errorMessage = "재생 연결 복구 중 $reconnectAttempts/2"
                        schedulePlaybackUrl(playbackUrls[playbackUrlIndex], resumeAtMs)
                        true
                    }
                    playbackUrlIndex < playbackUrls.lastIndex -> {
                        playbackUrlIndex++
                        reconnectAttempts = 0
                        isBuffering = true
                        controlsVisible = true
                        errorMessage = "대체 재생 경로로 다시 연결하는 중입니다."
                        schedulePlaybackUrl(playbackUrls[playbackUrlIndex], resumeAtMs)
                        true
                    }
                    else -> false
                }
            }
            fun applyPreferredSubtitleSelection() {
                when {
                    latestSubtitlesDisabled || latestAppSubtitleOwnsSelection -> {
                        if (player.spuTrack >= 0) player.setSpuTrack(-1)
                    }
                    latestSelectedExternalSubtitleUrl != null -> {
                        if (latestSelectedAppTextSubtitle?.isEmbedded == true && player.spuTrack < 0) {
                            player.spuTracks.orEmpty()
                                .firstOrNull { track -> track.name.isKoreanSubtitleName() }
                                ?.let { player.setSpuTrack(it.id) }
                        }
                    }
                    latestPreferredSubtitleTrack != null -> {
                        val preferredId = latestPreferredSubtitleTrack ?: -1
                        if (
                            preferredId >= 0 &&
                            player.spuTracks.orEmpty().any { it.id == preferredId } &&
                            player.spuTrack != preferredId
                        ) {
                            player.setSpuTrack(preferredId)
                        }
                    }
                    player.spuTrack < 0 -> player.spuTracks.orEmpty()
                        .firstOrNull { track -> track.name.isKoreanSubtitleName() }
                        ?.let { player.setSpuTrack(it.id) }
                }
            }
            val attachResult = runCatching {
                // false keeps the broadly compatible SurfaceView output.
                player.attachViews(layout, null, true, false)
            }
            if (attachResult.isFailure) {
                Log.e("PlexPlayUniversal", "VLC output attachment failed", attachResult.exceptionOrNull())
                runCatching { player.release() }
                runCatching { libVlc.release() }
                mainHandler.post {
                    isPlaying = false
                    isBuffering = false
                    controlsVisible = true
                    errorMessage = "호환 재생 화면을 준비할 수 없습니다."
                }
                return@DisposableEffect onDispose { }
            }
            layout.post {
                if (!disposed) {
                    applyVlcVideoScale(layout, videoScale)
                    applyVlcVideoAppearance(layout, videoSettings)
                }
            }
            player.setEventListener { event ->
                if (disposed) return@setEventListener
                mainHandler.post eventDispatch@{
                    if (disposed) return@eventDispatch
                    when (event.type) {
                        MediaPlayer.Event.Opening -> {
                            isBuffering = true
                            errorMessage = null
                        }
                        MediaPlayer.Event.Buffering -> isBuffering = event.buffering < 100f
                        MediaPlayer.Event.Playing -> {
                            restartingPlayback = false
                            playbackObservedPlaying = true
                            isPlaying = true
                            isBuffering = false
                            player.rate = latestPlaybackSpeed
                            if (pendingSeek > 0L) {
                                player.setTime(pendingSeek, true)
                                pendingSeek = 0L
                            }
                            updateTrackLists(player)
                            latestSelectedExternalSubtitleUrl
                                ?.takeIf { latestSelectedAppTextSubtitle?.isEmbedded != true }
                                ?.takeUnless { latestSubtitlesDisabled }
                                ?.takeUnless { latestAppSubtitleOwnsSelection }
                                ?.let { subtitleUrl ->
                                if (!externalSubtitleAttached) {
                                    externalSubtitleAttached = player.addSlave(
                                        IMedia.Slave.Type.Subtitle,
                                        Uri.parse(subtitleUrl.withPlexToken(source.token)),
                                        true,
                                    )
                                }
                            }
                            if (!automaticAudioSelection) {
                                preferredAudioTrack?.let { target ->
                                    if (player.audioTrack != target && prepareAudioTrackChange(player)) {
                                        player.setAudioTrack(target)
                                    }
                                }
                            }
                            applyPreferredSubtitleSelection()
                            updateTrackLists(player)
                            if (pauseOnFirstPlaying) {
                                pauseOnFirstPlaying = false
                                resumePausedAfterRestart = false
                                player.pause()
                                isPlaying = false
                            }
                        }
                        MediaPlayer.Event.Paused -> isPlaying = false
                        MediaPlayer.Event.TimeChanged -> {
                            positionMs = event.timeChanged.coerceAtLeast(0L)
                            if (
                                playbackObservedPlaying &&
                                positionMs >= playbackStartPositionMs + 250L
                            ) {
                                playbackObservedProgress = true
                                playbackHasProgressed = true
                            }
                            if (
                                recoveryAnchorMs != Long.MAX_VALUE &&
                                positionMs - recoveryAnchorMs >= 30_000L
                            ) {
                                reconnectAttempts = 0
                                recoveryAnchorMs = Long.MAX_VALUE
                            }
                            if (!draggingProgress) seekPreview = positionMs.toFloat()
                        }
                        MediaPlayer.Event.LengthChanged -> {
                            durationMs = event.lengthChanged.coerceAtLeast(1L)
                        }
                        MediaPlayer.Event.ESAdded,
                        MediaPlayer.Event.ESDeleted,
                        MediaPlayer.Event.ESSelected,
                        -> {
                            updateTrackLists(player)
                            // LibVLC may asynchronously re-select a native SPU
                            // after an external/app-rendered subtitle was chosen.
                            // Re-assert the logical selection for every ES change,
                            // including ESSelected, to prevent the native renderer
                            // from covering the styled app overlay.
                            applyPreferredSubtitleSelection()
                            updateTrackLists(player)
                        }
                        MediaPlayer.Event.EndReached -> {
                            cancelRemoteSeek()
                            if (!completed) {
                                val actualPosition = player.time
                                    .coerceAtLeast(positionMs)
                                    .coerceAtLeast(0L)
                                val expectedDuration = maxOf(
                                    player.length.coerceAtLeast(0L),
                                    source.durationMs.coerceAtLeast(0L),
                                )
                                val minimumValidProgress = minOf(
                                    10_000L,
                                    (expectedDuration / 2L).coerceAtLeast(1L),
                                )
                                val endedNormally = !restartingPlayback &&
                                    playbackObservedPlaying &&
                                    playbackObservedProgress &&
                                    expectedDuration > 0L &&
                                    actualPosition >= minimumValidProgress &&
                                    (
                                        actualPosition + 5_000L >= expectedDuration ||
                                            actualPosition.toDouble() / expectedDuration >= .98
                                        )
                                if (endedNormally) {
                                    completed = true
                                    latestOnPlaybackCompleted(source, actualPosition)
                                } else if (!recoverPlayback(actualPosition)) {
                                    isPlaying = false
                                    isBuffering = false
                                    controlsVisible = true
                                    errorMessage = "재생이 중간에 종료되었습니다. 서버 원본 경로를 확인해 주세요."
                                }
                            }
                        }
                        MediaPlayer.Event.EncounteredError -> {
                            val resumeAt = remoteSeek.previewMs ?: remoteSeekAnchor.baseOrFallback(
                                player.time, positionMs, android.os.SystemClock.uptimeMillis(), isBuffering,
                            )
                            cancelRemoteSeek()
                            isPlaying = false
                            if (!restartingPlayback) {
                                if (appliedAudioPassthrough && !audioPassthroughFailed) {
                                    // Retry this source once as PCM, without changing saved mode.
                                    audioPassthroughFailed = true
                                    appliedAudioPassthrough = false
                                    runCatching { player.setAudioDigitalOutputEnabled(false) }
                                    schedulePlaybackUrl(playbackUrls[playbackUrlIndex], resumeAt)
                                } else if (recoverPlayback(resumeAt)) {
                                    // Keep decoder choice on transient network/server failures.
                                } else if (shouldRetryVlcWithSoftware(
                                        decoderMode, softwareFallbackUsed,
                                        connectionRecoveryExhausted = true,
                                        playbackHasProgressed = playbackHasProgressed,
                                        videoWidth = source.videoWidth,
                                        videoHeight = source.videoHeight,
                                    )) {
                                    softwareFallbackUsed = true
                                    isBuffering = true
                                    controlsVisible = true
                                    errorMessage = "연결 재시도 후 소프트웨어 디코더로 한 번 더 확인합니다."
                                    schedulePlaybackUrl(playbackUrls[playbackUrlIndex], resumeAt)
                                } else {
                                    restartingPlayback = false
                                    isBuffering = false
                                    controlsVisible = true
                                    errorMessage = "파일 또는 서버 연결을 확인해 주세요. 기기에서 지원하지 않는 코덱은 설정의 소프트웨어 디코더로 시도할 수 있지만 4K는 느릴 수 있습니다."
                                }
                            }
                        }
                    }
                }
            }
            mediaPlayer = player
            startPlaybackUrl(playbackUrls.firstOrNull() ?: source.url, pendingSeek)

            onDispose {
                disposed = true
                restartGeneration++
                runCatching { player.setEventListener(null) }
                restorePositionMs = remoteSeekAnchor.baseOrFallback(
                    runCatching { player.time }.getOrNull(), positionMs,
                    android.os.SystemClock.uptimeMillis(), isBuffering,
                )
                if (!completed) runCatching { latestOnProgress(source, restorePositionMs, "stopped") }
                mediaPlayer = null
                runCatching { player.stop() }
                runCatching { player.detachViews() }
                runCatching { player.release() }
                runCatching { libVlc.release() }
            }
        }
    }

    DisposableEffect(videoLayout, rendererRevision) {
        // attachViews above inflates the video stub. Do not target VLC's subtitle surface.
        val surface = videoLayout?.findViewById<SurfaceView>(org.videolan.R.id.surface_video)
        val controller = surface?.let(::VideoFrameRateController)
        frameRateController = controller
        onDispose {
            controller?.dispose()
            if (frameRateController === controller) frameRateController = null
        }
    }
    LaunchedEffect(frameRateController, detectedVideoFrameRate, playbackSpeed, isPlaying) {
        frameRateController?.update(detectedVideoFrameRate, playbackSpeed, isPlaying)
    }

    LaunchedEffect(source.ratingKey, selectedAppTextSubtitle) {
        styledSubtitleText = ""
        styledSubtitleCues = null
        styledSubtitleLoadFailed = false
        val subtitle = selectedAppTextSubtitle ?: run {
            styledSubtitleLoading = false
            return@LaunchedEffect
        }
        styledSubtitleLoading = true
        val cues = try {
            loadManualSubtitleCues(subtitle, source.token)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            emptyList()
        }
        if (cues.isNotEmpty()) {
            styledSubtitleCues = cues
            // Keep playback running and keep the native renderer disabled;
            // the selected text track belongs to the shared styled overlay.
            mediaPlayer?.setSpuTrack(-1)
            selectedSubtitleTrack = -1
            styledSubtitleLoading = false
            Toast.makeText(
                context,
                "자막 사용자 설정을 적용했습니다.",
                Toast.LENGTH_SHORT,
            ).show()
        } else {
            styledSubtitleCues = emptyList()
            styledSubtitleLoading = false
            styledSubtitleLoadFailed = true
            // Do not silently switch to VLC here. The subtitle-only Media3
            // bridge now gets a chance to read the same sidecar or demux the
            // original container. Only embedded tracks may use native fallback
            // after that path reports no styled text track is available.
        }
    }

    LaunchedEffect(
        subtitleBridge.status,
        subtitleBridge.bitmapOnly,
        subtitleBridgeEnabled,
        selectedPlexSubtitleId,
        preferredSubtitleTrack,
        mediaPlayer,
    ) {
        if (!subtitleBridgeEnabled || subtitlesDisabled) return@LaunchedEffect
        val requiresNativeFallback = subtitleBridge.bitmapOnly ||
            subtitleBridge.status == UniversalSubtitleBridgeStatus.NO_TEXT_TRACKS ||
            subtitleBridge.status == UniversalSubtitleBridgeStatus.NO_SELECTED_TRACK ||
            (subtitleBridge.status == UniversalSubtitleBridgeStatus.READY && !subtitleBridge.active) ||
            subtitleBridge.status == UniversalSubtitleBridgeStatus.ERROR
        if (!requiresNativeFallback) return@LaunchedEffect

        val subtitle = selectedPlexSubtitle
        // An external text selection must not silently become native text:
        // LibVLC cannot apply the selected custom Typeface to that renderer.
        // Preserve the selection and show the explicit read failure instead.
        if (subtitle?.isEmbedded == false && subtitle.isManualTextSubtitle()) {
            mediaPlayer?.setSpuTrack(-1)
            selectedSubtitleTrack = -1
            return@LaunchedEffect
        }
        if (subtitle != null && !subtitle.isEmbedded) {
            val attached = mediaPlayer?.addSlave(
                IMedia.Slave.Type.Subtitle,
                Uri.parse(subtitle.url.withPlexToken(source.token)),
                true,
            ) == true
            if (!attached) {
                Toast.makeText(context, "자막 파일을 읽지 못했습니다.", Toast.LENGTH_LONG).show()
            }
        } else {
            val fallback = preferredSubtitleTrack
                ?.let { id -> subtitleTracks.firstOrNull { it.id == id } }
                ?: subtitleTracks.bestNativeSubtitleMatch(subtitle)
                ?: subtitleTracks.firstOrNull { it.name.isKoreanSubtitleName() }
                ?: subtitleTracks.firstOrNull { it.id >= 0 }
            fallback?.let {
                mediaPlayer?.setSpuTrack(it.id)
                selectedSubtitleTrack = it.id
            }
        }
    }

    LaunchedEffect(mediaPlayer, appSubtitleOwnsSelection, subtitlesDisabled) {
        if (subtitlesDisabled) {
            mediaPlayer?.setSpuTrack(-1)
            selectedSubtitleTrack = -1
        } else if (appSubtitleOwnsSelection) {
            mediaPlayer?.setSpuTrack(-1)
        }
    }

    LaunchedEffect(mediaPlayer, styledSubtitleCues) {
        val cues = styledSubtitleCues ?: return@LaunchedEffect
        if (cues.isEmpty()) {
            styledSubtitleText = ""
            return@LaunchedEffect
        }
        val timeline = withContext(Dispatchers.Default) { SubtitleTimeline(cues) }
        while (true) {
            // TimeChanged is the reliable clock on HLS and several OTT VLC
            // builds. MediaPlayer.time can remain -1/0 even while playback is
            // advancing, which previously kept the app subtitle permanently
            // on the first (usually empty) cue.
            styledSubtitleText = timeline.textAt(positionMs.coerceAtLeast(0L))
            delay(120)
        }
    }

    LaunchedEffect(mediaPlayer, source.ratingKey) {
        while (mediaPlayer != null) {
            delay(10_000)
            mediaPlayer?.let { player ->
                latestOnProgress(
                    source,
                    remoteSeekAnchor.baseOrFallback(player.time, positionMs, android.os.SystemClock.uptimeMillis(), isBuffering),
                    if (isPlaying || player.isPlaying) "playing" else "paused",
                )
            }
        }
    }

    LaunchedEffect(mediaPlayer, videoScale) {
        mediaPlayer?.setVideoScale(
            if (videoScale == VlcVideoScale.FILL) MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
            else MediaPlayer.ScaleType.SURFACE_BEST_FIT,
        )
    }

    LaunchedEffect(controlsVisible, settingsVisible, isPlaying, draggingProgress, controlsInteractionRevision) {
        if (shouldAutoHideTransport(controlsVisible, settingsVisible, isPlaying, draggingProgress)) {
            delay(7_000)
            controlsVisible = false
        }
    }

    LaunchedEffect(controlsVisible, settingsVisible, transportView) {
        if (settingsVisible) return@LaunchedEffect
        if (controlsVisible) {
            delay(60)
            transportView?.findViewById<View>(androidx.media3.ui.R.id.exo_play_pause)?.requestFocus()
        } else {
            runCatching { controlsFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(videoSettings, videoLayout) {
        applyVlcWindowBrightness(activity, videoSettings.screenBrightness)
        videoLayout?.let { layout ->
            layout.post { applyVlcVideoAppearance(layout, videoSettings) }
        }
    }

    LaunchedEffect(gestureFeedbackRevision) {
        if (gestureFeedbackRevision == 0) return@LaunchedEffect
        delay(900)
        gestureFeedback = null
    }

    BackHandler {
        if (settingsVisible) navigateBackFromSettings() else {
            commitRemoteSeek()
            cancelRemoteSeek()
            onClose()
        }
    }

    fun handleRemoteKey(nativeEvent: AndroidKeyEvent): Boolean {
        if (settingsVisible) return true
        val isDown = nativeEvent.action == AndroidKeyEvent.ACTION_DOWN
        val isUp = nativeEvent.action == AndroidKeyEvent.ACTION_UP
        if (!isDown && !isUp) return false
        if (isDown) controlsInteractionRevision++
        if (isUp && nativeEvent.isCanceled) {
            cancelRemoteSeek()
            return true
        }
        if (remoteSeekInput.consumeFastRepeat(nativeEvent, remoteSeek)) return true
        val heldDirectionReleased = isUp && (
            (nativeEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT && leftLongPressSeeking) ||
                (nativeEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT && rightLongPressSeeking)
            )
        val mediaSeekReleased = isUp && nativeEvent.keyCode in listOf(
            AndroidKeyEvent.KEYCODE_MEDIA_REWIND, AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            AndroidKeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD, AndroidKeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
            AndroidKeyEvent.KEYCODE_MEDIA_STEP_BACKWARD, AndroidKeyEvent.KEYCODE_MEDIA_STEP_FORWARD,
            AndroidKeyEvent.KEYCODE_BUTTON_L1, AndroidKeyEvent.KEYCODE_BUTTON_R1,
            AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS, AndroidKeyEvent.KEYCODE_CHANNEL_DOWN,
        )
        if (heldDirectionReleased || mediaSeekReleased) {
            if (remoteSeek.isHolding) commitRemoteSeek()
            leftLongPressSeeking = false
            rightLongPressSeeking = false
            return true
        }
        if (controlsVisible && nativeEvent.keyCode in listOf(
                AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
            ) && transportView?.findViewById<View>(androidx.media3.ui.R.id.exo_progress)?.hasFocus() == true
        ) {
            if (isDown) {
                val backwards = nativeEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT
                if (nativeEvent.repeatCount > 0) {
                    leftLongPressSeeking = backwards
                    rightLongPressSeeking = !backwards
                }
                seekBy(if (backwards) -RemoteSeekStepMs else RemoteSeekStepMs,
                    deferred = nativeEvent.repeatCount > 0)
            }
            return true
        }

        val controllerNavigationKey = nativeEvent.keyCode in listOf(
            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
            AndroidKeyEvent.KEYCODE_ENTER,
            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
            AndroidKeyEvent.KEYCODE_BUTTON_A,
            AndroidKeyEvent.KEYCODE_BUTTON_SELECT,
            AndroidKeyEvent.KEYCODE_BUTTON_START,
            AndroidKeyEvent.KEYCODE_SPACE,
            AndroidKeyEvent.KEYCODE_DPAD_LEFT,
            AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
            AndroidKeyEvent.KEYCODE_DPAD_UP,
            AndroidKeyEvent.KEYCODE_DPAD_DOWN,
        )
        if (controlsVisible && controllerNavigationKey && nativeEvent.repeatCount == 0) {
            if (isUp) {
                when (nativeEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                    AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
                    AndroidKeyEvent.KEYCODE_BUTTON_A,
                    AndroidKeyEvent.KEYCODE_BUTTON_SELECT,
                    AndroidKeyEvent.KEYCODE_BUTTON_START,
                    AndroidKeyEvent.KEYCODE_SPACE,
                    -> if (confirmLongPressConsumed) {
                        confirmLongPressConsumed = false
                        return true
                    }
                }
            }
            return false
        }

        return when (nativeEvent.keyCode) {
            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
            AndroidKeyEvent.KEYCODE_ENTER,
            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
            AndroidKeyEvent.KEYCODE_BUTTON_A,
            AndroidKeyEvent.KEYCODE_BUTTON_SELECT,
            AndroidKeyEvent.KEYCODE_BUTTON_START,
            AndroidKeyEvent.KEYCODE_SPACE,
            -> {
                if (isDown && nativeEvent.repeatCount > 0) {
                    confirmLongPressConsumed = true
                } else if (isUp) {
                    if (confirmLongPressConsumed) {
                        confirmLongPressConsumed = false
                    } else {
                        controlsVisible = true
                    }
                }
                true
            }

            AndroidKeyEvent.KEYCODE_HEADSETHOOK,
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            -> {
                if (isDown && nativeEvent.repeatCount == 0) togglePlayback()
                true
            }

            AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (isDown && nativeEvent.repeatCount == 0) {
                    commitRemoteSeek()
                    cancelRemoteSeek()
                    mediaPlayer?.play()
                }
                true
            }

            AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (isDown && nativeEvent.repeatCount == 0) {
                    commitRemoteSeek()
                    cancelRemoteSeek()
                    mediaPlayer?.pause()
                }
                true
            }

            AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                if (isDown && nativeEvent.repeatCount > 0) {
                    leftLongPressSeeking = true
                    seekBy(-10_000L, deferred = true)
                } else if (isUp) {
                    seekBy(-10_000L)
                }
                true
            }

            AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isDown && nativeEvent.repeatCount > 0) {
                    rightLongPressSeeking = true
                    seekBy(10_000L, deferred = true)
                } else if (isUp) {
                    seekBy(10_000L)
                }
                true
            }

            AndroidKeyEvent.KEYCODE_MEDIA_REWIND,
            AndroidKeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
            AndroidKeyEvent.KEYCODE_MEDIA_STEP_BACKWARD,
            AndroidKeyEvent.KEYCODE_BUTTON_L1,
            -> {
                if (isDown) seekBy(-10_000L, deferred = nativeEvent.repeatCount > 0)
                true
            }

            AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            AndroidKeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
            AndroidKeyEvent.KEYCODE_MEDIA_STEP_FORWARD,
            AndroidKeyEvent.KEYCODE_BUTTON_R1,
            -> {
                if (isDown) seekBy(10_000L, deferred = nativeEvent.repeatCount > 0)
                true
            }

            AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS,
            AndroidKeyEvent.KEYCODE_CHANNEL_DOWN,
            -> {
                if (isDown && nativeEvent.repeatCount == 0 && hasPreviousPlayback) {
                    val position = commitRemoteSeek() ?: progressPosition()
                    cancelRemoteSeek()
                    onPlayPrevious(position)
                    showGestureFeedback("이전화")
                } else if (isDown) {
                    seekBy(-10_000L, deferred = nativeEvent.repeatCount > 0)
                }
                true
            }

            AndroidKeyEvent.KEYCODE_MEDIA_NEXT,
            AndroidKeyEvent.KEYCODE_CHANNEL_UP,
            -> {
                if (isDown && nativeEvent.repeatCount == 0) {
                    if (hasNextPlayback) {
                        val position = commitRemoteSeek() ?: progressPosition()
                        cancelRemoteSeek()
                        onPlayNext(position)
                        showGestureFeedback("다음화")
                    } else {
                        showGestureFeedback("다음 영상이 없습니다")
                    }
                }
                true
            }

            AndroidKeyEvent.KEYCODE_DPAD_UP,
            AndroidKeyEvent.KEYCODE_DPAD_DOWN,
            -> {
                if (isDown && nativeEvent.repeatCount > 0) openSettings()
                else if (isDown) controlsVisible = true
                true
            }

            AndroidKeyEvent.KEYCODE_MENU,
            AndroidKeyEvent.KEYCODE_SETTINGS,
            AndroidKeyEvent.KEYCODE_INFO,
            AndroidKeyEvent.KEYCODE_GUIDE,
            AndroidKeyEvent.KEYCODE_BUTTON_MODE,
            -> {
                if (isDown && nativeEvent.repeatCount == 0) openSettings()
                true
            }

            AndroidKeyEvent.KEYCODE_CAPTIONS -> {
                if (isDown && nativeEvent.repeatCount == 0) openSettings(VlcSettingsPage.SUBTITLE)
                true
            }

            AndroidKeyEvent.KEYCODE_LANGUAGE_SWITCH -> {
                if (isDown && nativeEvent.repeatCount == 0) openSettings(VlcSettingsPage.AUDIO)
                true
            }

            AndroidKeyEvent.KEYCODE_MEDIA_STOP -> {
                if (isDown && nativeEvent.repeatCount == 0) {
                    commitRemoteSeek()
                    cancelRemoteSeek()
                    mediaPlayer?.pause()
                    onClose()
                }
                true
            }

            else -> false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event -> handleRemoteKey(event.nativeKeyEvent) }
            .pointerInput(videoScale) {
                awaitEachGesture {
                    awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial,
                    )
                    var pinchStarted = false
                    var zoomAmount = 1f
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.count { it.pressed } >= 2 && !longPressSubtitleMoving) {
                            pinchStarted = true
                            val eventZoom = event.calculateZoom()
                            if (eventZoom.isFinite() && eventZoom > 0f) zoomAmount *= eventZoom
                        }
                        if (pinchStarted) event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) break
                    }
                    if (pinchStarted) {
                        val zoomModes = listOf(
                            VlcVideoScale.SMALL,
                            VlcVideoScale.FIT,
                            VlcVideoScale.ZOOM,
                            VlcVideoScale.ZOOM_LARGE,
                        )
                        val targetScale = (videoScale.scaleX * zoomAmount).coerceIn(.85f, 1.3f)
                        val selected = zoomModes.minBy { abs(it.scaleX - targetScale) }
                        selectedVideoPreset = 0
                        videoScale = selected
                        preferences.edit().putString("video_scale_mode", selected.storage).apply()
                        showGestureFeedback(selected.label)
                    }
                }
            }
            .subtitleLongPressDrag(
                enabled = !settingsVisible && ((useAppSubtitleOverlay && appSubtitleText.isNotBlank()) || longPressSubtitleMoving),
                appearance = sharedSubtitleAppearance,
                onStart = {
                    cancelRemoteSeek()
                    longPressSubtitleText = appSubtitleText
                    longPressSubtitleMoving = true
                    subtitleDrag.start(subtitleStyle.horizontalOffsetPercent, subtitleStyle.verticalOffsetPercent)
                    showGestureFeedback("자막을 끌어 이동하세요")
                },
                onMove = { x, y, width, height -> subtitleDrag.move(x, y, width, height) },
                onFinish = {
                    subtitleDrag.finish()?.let { position ->
                        applySubtitleStyleChange(subtitleStyle.copy(horizontalOffsetPercent = position.horizontal, verticalOffsetPercent = position.vertical))
                    }
                    longPressSubtitleMoving = false
                },
                onCancel = { subtitleDrag.cancel(); longPressSubtitleMoving = false },
            )
            .pointerInput(
                source.ratingKey,
                source.url,
                activity,
                audioManager,
                videoScale,
                subtitleStyle,
                subtitleDrag,
                useAppSubtitleOverlay,
            ) {
                var startX = 0f
                var startY = 0f
                var totalX = 0f
                var totalY = 0f
                var mode: VlcGestureMode? = null
                var startVolume = 0
                var startBrightness = .5f
                var startPosition = 0L
                var seekTarget = 0L
                detectDragGestures(
                    onDragStart = { offset ->
                        remoteSeekAnchor.clear()
                        cancelRemoteSeek()
                        startX = offset.x
                        startY = offset.y
                        totalX = 0f
                        totalY = 0f
                        mode = null
                        startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        startBrightness = activity?.window?.attributes?.screenBrightness
                            ?.takeIf { it >= 0f }
                            ?: (videoSettings.screenBrightness / 100f)
                        startPosition = mediaPlayer?.time?.coerceAtLeast(0L) ?: positionMs
                        seekTarget = startPosition
                        subtitleDrag.start(
                            subtitleStyle.horizontalOffsetPercent,
                            subtitleStyle.verticalOffsetPercent,
                        )
                    },
                    onDragCancel = {
                        subtitleDrag.cancel()
                        mode = null
                    },
                    onDragEnd = {
                        when (mode) {
                            VlcGestureMode.SEEK -> {
                                mediaPlayer?.setTime(seekTarget, true)
                                positionMs = seekTarget
                                seekPreview = seekTarget.toFloat()
                                onProgress(
                                    source,
                                    seekTarget,
                                    if (mediaPlayer?.isPlaying == true) "playing" else "paused",
                                )
                            }
                            VlcGestureMode.SCALE -> {
                                if (abs(totalX) >= size.width * .12f) {
                                    val modes = VlcVideoScale.entries
                                    val currentIndex = modes.indexOf(videoScale)
                                    val direction = if (totalX > 0f) 1 else -1
                                    val selected = modes[
                                        (currentIndex + direction).coerceIn(0, modes.lastIndex)
                                    ]
                                    selectedVideoPreset = 0
                                    videoScale = selected
                                    preferences.edit()
                                        .putString("video_scale_mode", selected.storage)
                                        .apply()
                                    showGestureFeedback(selected.label)
                                }
                            }
                            VlcGestureMode.SUBTITLE_POSITION -> {
                                subtitleDrag.finish()?.let { position ->
                                    applySubtitleStyleChange(
                                        subtitleStyle.copy(
                                            horizontalOffsetPercent = position.horizontal,
                                            verticalOffsetPercent = position.vertical,
                                        ),
                                    )
                                }
                            }
                            else -> Unit
                        }
                        subtitleDrag.cancel()
                        mode = null
                    },
                ) { change, dragAmount ->
                    totalX += dragAmount.x
                    totalY += dragAmount.y
                    if (mode == null) {
                        val subtitleGestureZone =
                            (
                                selectedSubtitleTrack >= 0 ||
                                    selectedExternalSubtitleUrl != null ||
                                    useAppSubtitleOverlay ||
                                    appSubtitleOwnsSelection
                                ) &&
                                startY >= size.height * .48f &&
                                startY <= size.height * .74f &&
                                startX >= size.width * .16f &&
                                startX <= size.width * .84f
                        mode = when {
                            subtitleGestureZone -> VlcGestureMode.SUBTITLE_POSITION
                            startY >= size.height * .78f && abs(totalX) > abs(totalY) ->
                                VlcGestureMode.SEEK
                            startY <= size.height * .28f && abs(totalX) > abs(totalY) ->
                                VlcGestureMode.SCALE
                            abs(totalY) > abs(totalX) && startX >= size.width * .88f ->
                                VlcGestureMode.VOLUME
                            abs(totalY) > abs(totalX) && startX <= size.width * .12f ->
                                VlcGestureMode.BRIGHTNESS
                            else -> null
                        }
                    }
                    when (mode) {
                        VlcGestureMode.VOLUME -> {
                            change.consume()
                            val maxVolume = audioManager
                                .getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                .coerceAtLeast(1)
                            val volume = (
                                startVolume - totalY / size.height * maxVolume * 1.5f
                                ).roundToInt().coerceIn(0, maxVolume)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
                            showGestureFeedback("볼륨 ${volume * 100 / maxVolume}%")
                        }
                        VlcGestureMode.BRIGHTNESS -> {
                            change.consume()
                            val brightness = (
                                startBrightness - totalY / size.height * 1.5f
                                ).coerceIn(.01f, 1f)
                            val updated = videoSettings.copy(screenBrightness = brightness * 100f)
                            updateVideoSettings(updated)
                            showGestureFeedback("밝기 ${(brightness * 100f).roundToInt()}%")
                        }
                        VlcGestureMode.SEEK -> {
                            change.consume()
                            val seekDelta = (totalX / size.width * 600_000f).toLong()
                            seekTarget = (startPosition + seekDelta)
                                .coerceIn(0L, durationMs.coerceAtLeast(0L))
                            val sign = if (seekDelta >= 0) "+" else "−"
                            showGestureFeedback(
                                "$sign${formatVlcTime(abs(seekDelta))}  ${formatVlcTime(seekTarget)}",
                            )
                        }
                        VlcGestureMode.SCALE -> {
                            change.consume()
                            showGestureFeedback(
                                if (totalX >= 0f) "화면 크기 확대 방향" else "화면 크기 축소 방향",
                            )
                        }
                        VlcGestureMode.SUBTITLE_POSITION -> {
                            change.consume()
                            // Only the overlay observes this preview. Keeping the saved style
                            // (and pointerInput keys) unchanged preserves the active drag and
                            // avoids preference writes or decoder changes on every movement.
                            subtitleDrag.move(totalX, totalY, size.width, size.height)?.let { position ->
                                showGestureFeedback(
                                    "자막 위치 가로 ${position.horizontal}  세로 ${position.vertical}",
                                )
                            }
                        }
                        null -> Unit
                    }
                }
            }
            .focusRequester(controlsFocusRequester)
            .focusable(enabled = !settingsVisible)
            .clickable(enabled = !settingsVisible) { controlsVisible = !controlsVisible },
    ) {
        AndroidView(
            factory = { ctx -> VLCVideoLayout(ctx).also { videoLayout = it } },
            update = { layout ->
                applyVlcVideoScale(layout, videoScale)
                applyVlcVideoAppearance(layout, videoSettings)
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (useAppSubtitleOverlay || longPressSubtitleMoving) {
            HorizontalSubtitleOverlay(
                text = displayedSubtitleText,
                typeface = styledSubtitleTypeface,
                appearance = sharedSubtitleAppearance,
                modifier = Modifier.fillMaxSize(),
            )
            VerticalSubtitleOverlay(
                text = displayedSubtitleText,
                typeface = styledSubtitleTypeface,
                appearance = sharedSubtitleAppearance,
                modifier = Modifier.fillMaxSize(),
            )
        }

        gestureFeedback?.let { feedback ->
            Surface(
                color = Color.Black.copy(alpha = .78f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(20.dp),
            ) {
                Text(
                    feedback,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !settingsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { viewContext ->
                        PlayerControlView(viewContext).apply {
                            transportView = this
                            showTimeoutMs = 0 // The screen's seven-second timer owns visibility.
                            setAnimationEnabled(false)
                            setShowPreviousButton(true)
                            setShowNextButton(true)
                            setShowRewindButton(true)
                            setShowFastForwardButton(true)
                            findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)
                                ?.apply { setKeyTimeIncrement(RemoteSeekStepMs) }
                                ?.addListener(
                                object : TimeBar.OnScrubListener {
                                    override fun onScrubStart(timeBar: TimeBar, position: Long) {
                                        latestCancelRemoteSeek()
                                        draggingProgress = true
                                        controlsInteractionRevision++
                                    }
                                    override fun onScrubMove(timeBar: TimeBar, position: Long) = Unit
                                    override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                                        draggingProgress = false
                                        controlsInteractionRevision++
                                    }
                                },
                            )
                            player = transportPlayer
                            show()
                        }
                    },
                    update = { view ->
                        transportView = view
                        view.player = transportPlayer
                        configureEpisodeNavigationButtons(
                            view, hasPreviousPlayback, hasNextPlayback,
                            { val target = commitRemoteSeek() ?: progressPosition(); cancelRemoteSeek(); controlsInteractionRevision++; onPlayPrevious(target) },
                            { val target = commitRemoteSeek() ?: progressPosition(); cancelRemoteSeek(); controlsInteractionRevision++; onPlayNext(target) },
                            onSeekBy = { delta -> controlsInteractionRevision++; seekBy(delta) },
                        )
                        view.findViewById<View>(androidx.media3.ui.R.id.exo_settings)?.visibility = View.GONE
                        for (id in listOf(
                            androidx.media3.ui.R.id.exo_prev, androidx.media3.ui.R.id.exo_rew,
                            androidx.media3.ui.R.id.exo_play_pause, androidx.media3.ui.R.id.exo_ffwd,
                            androidx.media3.ui.R.id.exo_next,
                            androidx.media3.ui.R.id.exo_rew_with_amount, androidx.media3.ui.R.id.exo_ffwd_with_amount,
                        )) {
                            view.findViewById<View>(id)?.setOnKeyListener { _, _, event ->
                                if (event.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP) {
                                    if (event.action == AndroidKeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                                        settingsButtonFocusRequester.requestFocus()
                                    }
                                    true
                                } else false
                            }
                        }
                    },
                    onRelease = { view ->
                        view.player = null
                        draggingProgress = false
                        if (transportView === view) transportView = null
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                PlaybackTopControls(
                    title = source.title,
                    subtitle = source.subtitle,
                    previousTitle = previousPlaybackTitle.takeIf { hasPreviousPlayback },
                    nextTitle = nextPlaybackTitle.takeIf { hasNextPlayback },
                    videoSize = videoScale.storage,
                    onVideoSize = { value ->
                        videoScale = VlcVideoScale.fromStorage(value)
                        preferences.edit().putString("video_scale_mode", value).apply()
                        controlsInteractionRevision++
                    },
                    onClose = {
                        commitRemoteSeek()
                        cancelRemoteSeek()
                        mediaPlayer?.pause()
                        onClose()
                    },
                    onSettings = { openSettings() },
                    settingsModifier = Modifier.focusRequester(settingsButtonFocusRequester)
                        .onPreviewKeyEvent { event ->
                            val native = event.nativeKeyEvent
                            if (native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN) {
                                if (native.action == AndroidKeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                                    transportView?.findViewById<View>(androidx.media3.ui.R.id.exo_play_pause)?.requestFocus()
                                }
                                true
                            } else false
                        },
                )
                Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp, start = 32.dp, end = 32.dp)) {
                    errorMessage?.let { Text(it, color = Color(0xFFFF6B6B)) }
                    if (isBuffering) Text("재생 준비 중…", color = Color.White)
                }
            }
        }
    }

    if (settingsVisible) {
        VlcSettingsDialog(
            isPlaying = isPlaying,
            page = settingsPage,
            source = source,
            playbackQuality = playbackQuality,
            playbackSpeed = playbackSpeed,
            videoScale = videoScale,
            videoSettings = videoSettings,
            optimizationMode = optimizationMode,
            decoderMode = decoderMode,
            softwareFallbackUsed = softwareFallbackUsed,
            selectedVideoPreset = selectedVideoPreset,
            audioTracks = audioTracks,
            selectedAudioTrack = selectedAudioTrack,
            automaticAudioSelection = automaticAudioSelection,
            audioOutputMode = audioOutputMode,
            audioOutputStatus = audioOutputDecision.label + " · " + audioOutputDecision.reason,
            subtitleTracks = subtitleTracks.filterNot { track ->
                plexSubtitleChoices.bestPlexTextSubtitleMatch(track.name) != null
            },
            selectedSubtitleTrack = selectedSubtitleTrack,
            subtitlesDisabled = subtitlesDisabled,
            automaticSubtitleSelection = automaticSubtitleSelection,
            selectedExternalSubtitleUrl = selectedExternalSubtitleUrl,
            selectedPlexSubtitleId = selectedPlexSubtitleId,
            plexSubtitleChoices = plexSubtitleChoices,
            styledSubtitleLoading = styledSubtitleLoading,
            styledSubtitleLoadFailed = styledSubtitleLoadFailed,
            subtitleRendererStatus = subtitleRendererStatus,
            subtitleRendererLimited = subtitleRendererLimited,
            autoPlayNext = autoPlayNext,
            draftStyle = draftSubtitleStyle,
            customFontName = preferences.getString("custom_subtitle_font_name", null),
            onPageChanged = { settingsPage = it },
            onAudioTrack = { id ->
                mediaPlayer?.let { player ->
                    if (prepareAudioTrackChange(player) && player.setAudioTrack(id)) {
                        automaticAudioSelection = false
                        preferredAudioTrack = id
                        selectedAudioTrack = id
                    }
                }
            },
            onAudioAuto = {
                val target = defaultAudioTrack.takeIf { it >= 0 }
                    ?: audioTracks.firstOrNull { it.id >= 0 }?.id
                if (target != null) {
                    mediaPlayer?.let { player ->
                        if (prepareAudioTrackChange(player) && player.setAudioTrack(target)) {
                            automaticAudioSelection = true
                            preferredAudioTrack = null
                            selectedAudioTrack = target
                        }
                    }
                }
            },
            onAudioOutputModeChanged = { mode ->
                audioOutputMode = mode
                saveVlcAudioOutputMode(context, mode)
                audioPassthroughFailed = false
                audioRouteRevision++
            },
            onSubtitleOff = {
                subtitlesDisabled = true
                preferredSubtitleTrack = -1
                selectedPlexSubtitleId = null
                mediaPlayer?.setSpuTrack(-1)
                selectedSubtitleTrack = -1
            },
            onSubtitleAuto = {
                subtitlesDisabled = false
                preferredSubtitleTrack = null
                val appTextTarget = plexSubtitleChoices
                    .firstOrNull { it.isPreferredKoreanTextSubtitle() }
                if (appTextTarget != null) {
                    selectedPlexSubtitleId = appTextTarget.stableId
                    mediaPlayer?.setSpuTrack(-1)
                    selectedSubtitleTrack = -1
                } else {
                    selectedPlexSubtitleId = null
                    val target = subtitleTracks.firstOrNull { it.name.isKoreanSubtitleName() }
                        ?: subtitleTracks.firstOrNull { it.id >= 0 }
                    mediaPlayer?.setSpuTrack(target?.id ?: -1)
                    selectedSubtitleTrack = target?.id ?: -1
                }
            },
            onSubtitleTrack = { id ->
                subtitlesDisabled = false
                val nativeName = subtitleTracks.firstOrNull { it.id == id }?.name
                val appTextMatch = plexSubtitleChoices.bestPlexTextSubtitleMatch(nativeName)
                if (appTextMatch != null) {
                    preferredSubtitleTrack = null
                    selectedPlexSubtitleId = appTextMatch.stableId
                    mediaPlayer?.setSpuTrack(-1)
                    selectedSubtitleTrack = -1
                } else {
                    preferredSubtitleTrack = id
                    selectedPlexSubtitleId = null
                    mediaPlayer?.setSpuTrack(id)
                    selectedSubtitleTrack = id
                }
            },
            onExternalSubtitle = { subtitle ->
                subtitlesDisabled = false
                preferredSubtitleTrack = null
                selectedPlexSubtitleId = subtitle.stableId
                if (subtitle.isManualTextSubtitle()) {
                    mediaPlayer?.setSpuTrack(-1)
                    selectedSubtitleTrack = -1
                } else {
                    val attached = mediaPlayer?.addSlave(
                        IMedia.Slave.Type.Subtitle,
                        Uri.parse(subtitle.url.withPlexToken(source.token)),
                        true,
                    ) == true
                    if (!attached) {
                        restorePositionMs = mediaPlayer?.time?.coerceAtLeast(0L) ?: positionMs
                        rendererRevision++
                    }
                }
            },
            onPlaybackSpeedChanged = { speed ->
                playbackSpeed = speed
                mediaPlayer?.rate = speed
                preferences.edit().putFloat("playback_speed", speed).apply()
            },
            onPlaybackQualityChanged = { quality ->
                val resumeAt = mediaPlayer?.time?.coerceAtLeast(0L) ?: positionMs
                settingsVisible = false
                settingsPage = VlcSettingsPage.MAIN
                onPlaybackQualityChanged(quality, resumeAt)
            },
            onVideoScaleChanged = { scale ->
                selectedVideoPreset = 0
                videoScale = scale
                preferences.edit().putString("video_scale_mode", scale.storage).apply()
            },
            onVideoSettingsChanged = ::updateVideoSettings,
            onResetVideoSettings = {
                selectedVideoPreset = 0
                updateVideoSettings(VlcVideoSettings())
                videoScale = VlcVideoScale.FIT
                preferences.edit().putString("video_scale_mode", VlcVideoScale.FIT.storage).apply()
            },
            isVideoPresetAvailable = { slot -> preferences.isVlcVideoPresetAvailable(slot) },
            onSaveVideoPreset = { slot ->
                val saved = preferences.saveVlcVideoPreset(slot, videoSettings, videoScale)
                if (saved) selectedVideoPreset = slot
                Toast.makeText(
                    context,
                    if (saved) "화면 설정 $slot 번에 저장했습니다." else "화면 설정을 저장하지 못했습니다.",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onLoadVideoPreset = { slot ->
                val preset = preferences.loadVlcVideoPreset(slot)
                if (preset != null) {
                    updateVideoSettings(preset.first)
                    videoScale = preset.second
                    preferences.edit().putString("video_scale_mode", preset.second.storage).apply()
                    selectedVideoPreset = slot
                    Toast.makeText(context, "화면 설정 $slot 번을 불러왔습니다.", Toast.LENGTH_SHORT).show()
                }
            },
            onOptimizationModeChanged = { mode ->
                if (optimizationMode != mode) {
                    restorePositionMs = mediaPlayer?.time?.coerceAtLeast(0L) ?: positionMs
                    resumePausedAfterRestart = resumePausedAfterRestart || (!isPlaying && !isBuffering)
                    optimizationMode = mode
                    preferences.edit().putString("device_optimization_mode", mode.storage).apply()
                    rendererRevision++
                }
            },
            onDecoderModeChanged = { mode ->
                if (decoderMode != mode) {
                    restorePositionMs = mediaPlayer?.time?.coerceAtLeast(0L) ?: positionMs
                    resumePausedAfterRestart = resumePausedAfterRestart || (!isPlaying && !isBuffering)
                    decoderMode = mode
                    preferences.edit().putString("vlc_decoder_mode", mode.storage).apply()
                    rendererRevision++
                }
            },
            onAutoPlayNextChanged = onAutoPlayNextChanged,
            onDraftStyleChanged = ::applySubtitleStyleChange,
            onPickFont = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream")) },
            onApplyStyle = {
                settingsPage = VlcSettingsPage.SUBTITLE
            },
            onClearCache = {
                val cleared = runCatching {
                    context.cacheDir.listFiles()?.forEach(File::deleteRecursively)
                }.isSuccess
                Toast.makeText(
                    context,
                    if (cleared) "캐시를 삭제했습니다." else "캐시를 삭제하지 못했습니다.",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onNavigateBack = ::navigateBackFromSettings,
        )
    }
}

@Composable
private fun VlcSettingsDialog(
    isPlaying: Boolean,
    page: VlcSettingsPage,
    source: PlaybackSource,
    playbackQuality: PlaybackQuality,
    playbackSpeed: Float,
    videoScale: VlcVideoScale,
    videoSettings: VlcVideoSettings,
    optimizationMode: VlcOptimizationMode,
    decoderMode: VlcDecoderMode,
    softwareFallbackUsed: Boolean,
    selectedVideoPreset: Int,
    audioTracks: List<VlcTrack>,
    selectedAudioTrack: Int,
    automaticAudioSelection: Boolean,
    audioOutputMode: VlcAudioOutputMode,
    audioOutputStatus: String,
    subtitleTracks: List<VlcTrack>,
    selectedSubtitleTrack: Int,
    subtitlesDisabled: Boolean,
    automaticSubtitleSelection: Boolean,
    selectedExternalSubtitleUrl: String?,
    selectedPlexSubtitleId: String?,
    plexSubtitleChoices: List<io.mirr.plexplay.data.PlaybackSubtitle>,
    styledSubtitleLoading: Boolean,
    styledSubtitleLoadFailed: Boolean,
    subtitleRendererStatus: String?,
    subtitleRendererLimited: Boolean,
    autoPlayNext: Boolean,
    draftStyle: VlcSubtitleStyle,
    customFontName: String?,
    onPageChanged: (VlcSettingsPage) -> Unit,
    onAudioTrack: (Int) -> Unit,
    onAudioAuto: () -> Unit,
    onAudioOutputModeChanged: (VlcAudioOutputMode) -> Unit,
    onSubtitleOff: () -> Unit,
    onSubtitleAuto: () -> Unit,
    onSubtitleTrack: (Int) -> Unit,
    onExternalSubtitle: (io.mirr.plexplay.data.PlaybackSubtitle) -> Unit,
    onPlaybackSpeedChanged: (Float) -> Unit,
    onPlaybackQualityChanged: (PlaybackQuality) -> Unit,
    onVideoScaleChanged: (VlcVideoScale) -> Unit,
    onVideoSettingsChanged: (VlcVideoSettings) -> Unit,
    onResetVideoSettings: () -> Unit,
    isVideoPresetAvailable: (Int) -> Boolean,
    onSaveVideoPreset: (Int) -> Unit,
    onLoadVideoPreset: (Int) -> Unit,
    onOptimizationModeChanged: (VlcOptimizationMode) -> Unit,
    onDecoderModeChanged: (VlcDecoderMode) -> Unit,
    onAutoPlayNextChanged: (Boolean) -> Unit,
    onDraftStyleChanged: (VlcSubtitleStyle) -> Unit,
    onPickFont: () -> Unit,
    onApplyStyle: () -> Unit,
    onClearCache: () -> Unit,
    onNavigateBack: () -> Unit,
) {
    val advancedDisplayFocusRequesters = remember { List(6) { FocusRequester() } }

    PlaybackSettingsPanel(
        focusKey = page,
        onDismissRequest = onNavigateBack,
        previewVideo = page == VlcSettingsPage.DISPLAY || page == VlcSettingsPage.DISPLAY_ADVANCED,
        containerColor = Color.Black,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(page.title, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (page) {
                    VlcSettingsPage.MAIN -> {
                        Surface(
                            color = Color(0xFF171717),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text("재생 파일 경로", color = Color(0xFFE5A00D), fontWeight = FontWeight.Bold)
                                Text(
                                    source.filePath ?: "파일 경로 정보 없음",
                                    color = Color.LightGray,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    if (isPlaying) "범용 코덱 · 재생 중" else "범용 코덱 · VLC 로컬 재생",
                                    color = Color(0xFFE5A00D),
                                )
                            }
                        }
                        VlcSelectionRow(
                            label = "다음 영상 자동 재생",
                            selected = autoPlayNext,
                            onClick = { onAutoPlayNextChanged(!autoPlayNext) },
                        )
                        listOf(
                            VlcSettingsPage.SUBTITLE,
                            VlcSettingsPage.SPEED,
                            VlcSettingsPage.DISPLAY,
                            VlcSettingsPage.AUDIO,
                            VlcSettingsPage.QUALITY,
                            VlcSettingsPage.OPTIMIZATION,
                            VlcSettingsPage.STORAGE,
                        ).forEach { destination ->
                            VlcSelectionRow(
                                label = destination.title,
                                selected = false,
                                onClick = { onPageChanged(destination) },
                            )
                        }
                    }

                    VlcSettingsPage.SUBTITLE -> {
                        Text("자막 트랙", color = Color(0xFFE5A00D), fontWeight = FontWeight.Bold)
                        subtitleRendererStatus?.let { status ->
                            Surface(
                                color = if (subtitleRendererLimited) {
                                    Color(0xFF5A3100)
                                } else {
                                    Color(0xFF143D27)
                                },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = status,
                                    color = if (subtitleRendererLimited) {
                                        Color(0xFFFFB74D)
                                    } else {
                                        Color(0xFF8FE3AE)
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                )
                            }
                        }
                        VlcSelectionRow("자막 끔", subtitlesDisabled, onSubtitleOff)
                        VlcSelectionRow(
                            label = "기본 자막(자동) · 한국어 우선",
                            selected = automaticSubtitleSelection,
                            onClick = onSubtitleAuto,
                        )
                        if (
                            subtitleTracks.none { it.id >= 0 } &&
                            plexSubtitleChoices.none { it.isEmbedded }
                        ) {
                            Text("내장 자막을 불러오는 중이거나 이 영상에 내장 자막이 없습니다.", color = Color.LightGray)
                        }
                        subtitleTracks.filter { it.id >= 0 }.forEach { track ->
                            VlcSelectionRow(
                                label = "내장 · ${track.name}",
                                selected = selectedExternalSubtitleUrl == null &&
                                    !automaticSubtitleSelection &&
                                    selectedSubtitleTrack == track.id,
                                onClick = { onSubtitleTrack(track.id) },
                            )
                        }
                        plexSubtitleChoices.forEach { subtitle ->
                            VlcSelectionRow(
                                label = when {
                                    subtitle.isEmbedded && subtitle.isManualTextSubtitle() ->
                                        "내장 텍스트 · ${subtitle.label}"
                                    !subtitle.isEmbedded && subtitle.isManualTextSubtitle() ->
                                        "외부 텍스트 · ${subtitle.label}"
                                    subtitle.isEmbedded ->
                                        "내장 원본 · ${subtitle.label} · 사용자 글꼴 제한"
                                    else ->
                                        "외부 이미지/원본 · ${subtitle.label} · 사용자 글꼴 제한"
                                },
                                selected = !subtitlesDisabled && selectedPlexSubtitleId == subtitle.stableId,
                                onClick = { onExternalSubtitle(subtitle) },
                            )
                        }
                        if (
                            styledSubtitleLoadFailed &&
                            selectedExternalSubtitleUrl != null &&
                            subtitleRendererLimited
                        ) {
                            Text(
                                if (plexSubtitleChoices.firstOrNull {
                                        it.stableId == selectedPlexSubtitleId
                                    }?.isEmbedded == false
                                ) {
                                    "외부 텍스트 자막을 읽지 못했습니다. 다른 자막을 선택해 주세요. 영상은 계속 재생됩니다."
                                } else {
                                    "텍스트 추출과 보조 자막 읽기에 실패해 VLC 원본 표시로 전환했습니다."
                                },
                                color = Color(0xFFFFB74D),
                            )
                        } else if (styledSubtitleLoading && subtitleRendererStatus == null) {
                            Text("선택한 텍스트 자막을 불러오는 중입니다…", color = Color(0xFFE5A00D))
                        }
                        VlcSelectionRow(
                            label = "자막 사용자 설정",
                            selected = false,
                            onClick = { onPageChanged(VlcSettingsPage.SUBTITLE_STYLE) },
                        )
                        Text(
                            "SRT·ASS·SSA·VTT·TTML·SMI 및 읽을 수 있는 내장 텍스트 자막은 기본 재생과 같은 " +
                                "글꼴·크기·색상·배경·외곽선·자유 위치·세로쓰기를 적용합니다. " +
                                "서버가 추출하지 못한 내장 ASS와 PGS/VobSub 이미지 자막은 원본 형식상 일부 모양을 " +
                                "바꿀 수 없습니다.",
                            color = Color.LightGray,
                        )
                    }

                    VlcSettingsPage.SUBTITLE_STYLE -> {
                        SettingsTitle("글꼴")
                        VlcSubtitleFont.entries.forEach { font ->
                            val label = if (font == VlcSubtitleFont.CUSTOM && !customFontName.isNullOrBlank()) {
                                "사용자 폰트 · $customFontName"
                            } else {
                                font.label
                            }
                            VlcSelectionRow(
                                label = label,
                                selected = draftStyle.font == font,
                                onClick = {
                                    if (font == VlcSubtitleFont.CUSTOM && customFontName.isNullOrBlank()) {
                                        onPickFont()
                                    } else {
                                        onDraftStyleChanged(draftStyle.copy(font = font))
                                    }
                                },
                            )
                        }
                        VlcActionButton(
                            label = "내 폰트 파일 선택",
                            onClick = onPickFont,
                        )

                        SettingsTitle("자막 크기")
                        VlcSubtitleSizes.chunked(3).forEach { sizes ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                sizes.forEach { size ->
                                    VlcChoiceChip(
                                        label = "$size%",
                                        selected = draftStyle.sizePercent == size,
                                        onClick = { onDraftStyleChanged(draftStyle.copy(sizePercent = size)) },
                                    )
                                }
                            }
                        }

                        SettingsTitle("글자 색")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VlcSubtitleColors.forEach { (label, color) ->
                                VlcChoiceChip(
                                    label = label,
                                    selected = draftStyle.color == color,
                                    onClick = { onDraftStyleChanged(draftStyle.copy(color = color)) },
                                )
                            }
                        }

                        SettingsTitle("배경")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VlcSubtitleBackgrounds.forEach { (label, color) ->
                                VlcChoiceChip(
                                    label = label,
                                    selected = draftStyle.background == color,
                                    onClick = { onDraftStyleChanged(draftStyle.copy(background = color)) },
                                )
                            }
                        }
                        SettingsTitle("외곽선")
                        VlcSubtitleEdge.entries.forEach { edge ->
                            VlcSelectionRow(
                                label = edge.label,
                                selected = draftStyle.edge == edge,
                                onClick = { onDraftStyleChanged(draftStyle.copy(edge = edge)) },
                            )
                        }
                        SettingsTitle("외곽선 색")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VlcSubtitleEdgeColors.forEach { (label, color) ->
                                VlcChoiceChip(
                                    label = label,
                                    selected = draftStyle.edgeColor == color,
                                    onClick = { onDraftStyleChanged(draftStyle.copy(edgeColor = color)) },
                                )
                            }
                        }
                        VlcSelectionRow(
                            label = "자막 위치 · X ${draftStyle.horizontalOffsetPercent}% / " +
                                "Y ${draftStyle.verticalOffsetPercent}% · " +
                                "세로쓰기 ${if (draftStyle.verticalWriting) "켬" else "끔"}",
                            selected = false,
                            onClick = { onPageChanged(VlcSettingsPage.SUBTITLE_POSITION) },
                        )
                        VlcActionButton(
                            label = "완료",
                            onClick = onApplyStyle,
                            primary = true,
                        )
                    }

                    VlcSettingsPage.SUBTITLE_POSITION -> {
                        SubtitlePositionSettings(
                            horizontalOffset = draftStyle.horizontalOffsetPercent,
                            verticalOffset = draftStyle.verticalOffsetPercent,
                            verticalWriting = draftStyle.verticalWriting,
                            onPositionChanged = { x, y ->
                                onDraftStyleChanged(
                                    draftStyle.copy(
                                        horizontalOffsetPercent = x,
                                        verticalOffsetPercent = y,
                                    ),
                                )
                            },
                            onVerticalWritingChanged = { enabled ->
                                onDraftStyleChanged(draftStyle.copy(verticalWriting = enabled))
                            },
                        )
                    }

                    VlcSettingsPage.SPEED -> {
                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { speed ->
                            VlcSelectionRow(
                                label = "${speed}배",
                                selected = playbackSpeed == speed,
                                onClick = { onPlaybackSpeedChanged(speed) },
                            )
                        }
                    }

                    VlcSettingsPage.DISPLAY -> {
                        SettingsTitle("화면 모드")
                        VlcPictureMode.entries.forEach { mode ->
                            VlcSelectionRow(
                                label = "${mode.label} · ${mode.description}",
                                selected = videoSettings.pictureMode == mode,
                                onClick = {
                                    onVideoSettingsChanged(videoSettings.applyPictureMode(mode))
                                },
                            )
                        }
                        SettingsTitle("화면 크기")
                        VlcVideoScale.entries.forEach { scale ->
                            VlcSelectionRow(
                                label = scale.label,
                                selected = videoScale == scale,
                                onClick = { onVideoScaleChanged(scale) },
                            )
                        }
                        VlcSelectionRow(
                            label = "고급 화면 설정",
                            selected = false,
                            onClick = { onPageChanged(VlcSettingsPage.DISPLAY_ADVANCED) },
                        )
                        SettingsTitle("화면 설정 저장·불러오기")
                        (1..3).forEach { slot ->
                            val available = isVideoPresetAvailable(slot)
                            VlcSelectionRow(
                                label = "설정 $slot 불러오기 · ${if (available) "저장됨" else "비어 있음"}",
                                selected = selectedVideoPreset == slot,
                                onClick = { if (available) onLoadVideoPreset(slot) },
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (1..3).forEach { slot ->
                                VlcActionButton(
                                    label = "$slot 저장",
                                    onClick = { onSaveVideoPreset(slot) },
                                )
                            }
                        }
                        VlcActionButton(
                            label = "화면 설정 기본값",
                            onClick = onResetVideoSettings,
                        )
                        Text("변화를 보면서 조절할 수 있으며 다음 재생에도 저장됩니다.", color = Color.LightGray)
                    }

                    VlcSettingsPage.DISPLAY_ADVANCED -> {
                        VlcValueSlider(
                            label = "화면 밝기",
                            value = videoSettings.screenBrightness,
                            range = 1f..100f,
                            focusRequester = advancedDisplayFocusRequesters[0],
                            down = advancedDisplayFocusRequesters[1],
                            onValueChange = {
                                onVideoSettingsChanged(videoSettings.copy(screenBrightness = it))
                            },
                        )
                        VlcValueSlider(
                            label = "명암",
                            value = videoSettings.pictureContrast,
                            range = -50f..50f,
                            focusRequester = advancedDisplayFocusRequesters[1],
                            up = advancedDisplayFocusRequesters[0],
                            down = advancedDisplayFocusRequesters[2],
                            onValueChange = {
                                onVideoSettingsChanged(
                                    videoSettings.copy(
                                        pictureMode = VlcPictureMode.CUSTOM,
                                        pictureContrast = it,
                                    ),
                                )
                            },
                        )
                        VlcValueSlider(
                            label = "밝기",
                            value = videoSettings.pictureBrightness,
                            range = -50f..50f,
                            focusRequester = advancedDisplayFocusRequesters[2],
                            up = advancedDisplayFocusRequesters[1],
                            down = advancedDisplayFocusRequesters[3],
                            onValueChange = {
                                onVideoSettingsChanged(
                                    videoSettings.copy(
                                        pictureMode = VlcPictureMode.CUSTOM,
                                        pictureBrightness = it,
                                    ),
                                )
                            },
                        )
                        VlcValueSlider(
                            label = "블랙 레벨",
                            value = videoSettings.pictureBlackLevel,
                            range = -50f..50f,
                            focusRequester = advancedDisplayFocusRequesters[3],
                            up = advancedDisplayFocusRequesters[2],
                            down = advancedDisplayFocusRequesters[4],
                            onValueChange = {
                                onVideoSettingsChanged(
                                    videoSettings.copy(
                                        pictureMode = VlcPictureMode.CUSTOM,
                                        pictureBlackLevel = it,
                                    ),
                                )
                            },
                        )
                        VlcValueSlider(
                            label = "색 농도",
                            value = videoSettings.pictureColorDepth,
                            range = -50f..50f,
                            focusRequester = advancedDisplayFocusRequesters[4],
                            up = advancedDisplayFocusRequesters[3],
                            down = advancedDisplayFocusRequesters[5],
                            onValueChange = {
                                onVideoSettingsChanged(
                                    videoSettings.copy(
                                        pictureMode = VlcPictureMode.CUSTOM,
                                        pictureColorDepth = it,
                                    ),
                                )
                            },
                        )
                        VlcValueSlider(
                            label = "색 온도",
                            value = videoSettings.pictureColorTemperature,
                            range = -50f..50f,
                            focusRequester = advancedDisplayFocusRequesters[5],
                            up = advancedDisplayFocusRequesters[4],
                            onValueChange = {
                                onVideoSettingsChanged(
                                    videoSettings.copy(
                                        pictureMode = VlcPictureMode.CUSTOM,
                                        pictureColorTemperature = it,
                                    ),
                                )
                            },
                        )
                        VlcActionButton(
                            label = "고급 설정 초기화",
                            onClick = {
                                onVideoSettingsChanged(
                                    videoSettings.applyPictureMode(VlcPictureMode.STANDARD),
                                )
                            },
                        )
                    }

                    VlcSettingsPage.AUDIO -> {
                        Text("오디오 출력", color = Color(0xFFE5A00D), fontWeight = FontWeight.Bold)
                        VlcAudioOutputMode.entries.forEach { mode ->
                            VlcSelectionRow(
                                label = mode.label,
                                selected = audioOutputMode == mode,
                                onClick = { onAudioOutputModeChanged(mode) },
                            )
                        }
                        Text(audioOutputStatus, color = Color.LightGray)
                        Text(
                            "설정은 자동 저장됩니다. PCM에서는 기기에 맞게 채널이 출력되며, Atmos 원음 전달은 지원 장비가 필요합니다.",
                            color = Color.LightGray,
                            fontSize = 12.sp,
                        )
                        Text("오디오 트랙", color = Color(0xFFE5A00D), fontWeight = FontWeight.Bold)
                        VlcSelectionRow(
                            label = "자동 · 원본 기본 오디오",
                            selected = automaticAudioSelection,
                            onClick = onAudioAuto,
                        )
                        if (audioTracks.isEmpty()) {
                            Text("오디오 트랙을 불러오는 중입니다.", color = Color.LightGray)
                        }
                        audioTracks.forEach { track ->
                            VlcSelectionRow(
                                label = track.name,
                                selected = !automaticAudioSelection && selectedAudioTrack == track.id,
                                onClick = { onAudioTrack(track.id) },
                            )
                        }
                    }

                    VlcSettingsPage.QUALITY -> {
                        PlaybackQuality.entries.forEach { quality ->
                            VlcSelectionRow(
                                label = quality.maxBitrateKbps?.let { bitrate ->
                                    "${quality.label} · 최대 ${bitrate / 1_000} Mbps"
                                } ?: "${quality.label} · 원본 직접 재생",
                                selected = playbackQuality == quality,
                                onClick = { onPlaybackQualityChanged(quality) },
                            )
                        }
                        Text("화질을 바꾸면 현재 위치부터 새 스트림으로 이어 재생합니다.", color = Color.LightGray)
                    }

                    VlcSettingsPage.OPTIMIZATION -> {
                        Text("비디오 디코더", color = Color.White)
                        VlcDecoderMode.entries.forEach { mode ->
                            VlcSelectionRow(
                                label = mode.label,
                                selected = decoderMode == mode,
                                onClick = { onDecoderModeChanged(mode) },
                            )
                        }
                        if (softwareFallbackUsed) {
                            Text("현재 영상은 오류 후 소프트웨어 디코딩으로 재시도했습니다.", color = Color.LightGray)
                        }
                        Text(
                            "소프트웨어 모드는 해상도를 낮추지 않지만 4K에서는 끊김·발열이 생길 수 있습니다. HDR·Dolby Vision 출력은 기기와 화면 지원이 필요합니다.",
                            color = Color.LightGray,
                        )
                        Text("버퍼·성능", color = Color.White)
                        VlcOptimizationMode.entries.forEach { mode ->
                            VlcSelectionRow(
                                label = "${mode.label} · ${mode.description}",
                                selected = optimizationMode == mode,
                                onClick = { onOptimizationModeChanged(mode) },
                            )
                        }
                        Text("선택하면 현재 위치를 유지하고 범용 엔진에 즉시 적용됩니다.", color = Color.LightGray)
                    }

                    VlcSettingsPage.STORAGE -> {
                        Text(
                            "재생 파일 경로: ${source.filePath ?: "파일 경로 정보 없음"}",
                            color = Color.LightGray,
                        )
                        Text("임시 재생 데이터와 네트워크 캐시를 삭제합니다.", color = Color.LightGray)
                        VlcActionButton(
                            label = "캐시 삭제",
                            onClick = onClearCache,
                            primary = true,
                        )
                    }
                }
            }
        },
        confirmButton = {
            VlcActionButton(
                label = if (page == VlcSettingsPage.MAIN) "닫기" else "뒤로",
                onClick = onNavigateBack,
            )
        },
    )
}

@Composable
private fun VlcPlayerSettingsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = if (focused) Color(0xFFFFD400) else Color.Black.copy(alpha = .62f),
        contentColor = if (focused) Color.Black else Color.White,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (focused) 4.dp else 1.dp,
            color = if (focused) Color.White else Color.White.copy(alpha = .45f),
        ),
        modifier = Modifier.size(64.dp),
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .fillMaxSize()
                .then(modifier)
                .onFocusChanged { focused = it.isFocused || it.hasFocus },
        ) {
            Icon(
                Icons.Rounded.Settings,
                contentDescription = "재생 설정",
                tint = if (focused) Color.Black else Color.White,
                modifier = Modifier.size(36.dp),
            )
        }
    }
}

@Composable
private fun VlcPlayerControlButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconSize: Int = 34,
) {
    var focused by remember { mutableStateOf(false) }
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (focused) Color(0xFFFFD400) else Color.Transparent,
            contentColor = if (focused) Color.Black else Color.White,
            disabledContentColor = Color.White.copy(alpha = .35f),
        ),
    ) {
        Icon(
            icon,
            contentDescription,
            modifier = Modifier.size(iconSize.dp),
        )
    }
}

@Composable
private fun VlcValueSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    up: FocusRequester? = null,
    down: FocusRequester? = null,
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var sliderModifier = modifier.fillMaxWidth()
    if (focusRequester != null) {
        sliderModifier = sliderModifier.focusRequester(focusRequester)
    }
    Surface(
        color = if (focused) Color(0xFF2D2500) else Color(0xFF111111),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            width = if (focused) 4.dp else 1.dp,
            color = if (focused) Color(0xFFFFF176) else Color(0xFF454545),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
            Text(
                "$label ${value.roundToInt()}",
                color = if (focused) Color(0xFFFFF176) else Color.White,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
            )
            Slider(
                value = value.coerceIn(range.start, range.endInclusive),
                onValueChange = onValueChange,
                valueRange = range,
                steps = ((range.endInclusive - range.start).roundToInt() - 1).coerceAtLeast(0),
                modifier = sliderModifier
                    .focusProperties {
                        if (up != null) this.up = up
                        if (down != null) this.down = down
                    }
                    .onPreviewKeyEvent { event ->
                        val nativeEvent = event.nativeKeyEvent
                        when (nativeEvent.keyCode) {
                            AndroidKeyEvent.KEYCODE_DPAD_LEFT,
                            AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
                            -> {
                                // Material Slider의 기본 DPAD 처리까지 전달되면 재구성 중
                                // 다른 Slider가 같은 키를 이어받을 수 있으므로 여기서 완전히 소비한다.
                                if (nativeEvent.action == AndroidKeyEvent.ACTION_DOWN) {
                                    val delta = if (
                                        nativeEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
                                    ) {
                                        1f
                                    } else {
                                        -1f
                                    }
                                    onValueChange(
                                        (value + delta).coerceIn(range.start, range.endInclusive),
                                    )
                                }
                                true
                            }

                            AndroidKeyEvent.KEYCODE_DPAD_UP,
                            AndroidKeyEvent.KEYCODE_DPAD_DOWN,
                            -> {
                                if (
                                    nativeEvent.action == AndroidKeyEvent.ACTION_DOWN &&
                                    nativeEvent.repeatCount == 0
                                ) {
                                    val direction = if (
                                        nativeEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP
                                    ) {
                                        FocusDirection.Up
                                    } else {
                                        FocusDirection.Down
                                    }
                                    val target = if (direction == FocusDirection.Up) up else down
                                    if (target != null) {
                                        runCatching { target.requestFocus() }
                                    } else {
                                        focusManager.moveFocus(direction)
                                    }
                                }
                                true
                            }

                            else -> false
                        }
                    }
                    .onFocusChanged { focused = it.isFocused || it.hasFocus },
                colors = SliderDefaults.colors(
                    thumbColor = if (focused) Color(0xFFFFD400) else Color.White.copy(alpha = .82f),
                    activeTrackColor = if (focused) Color(0xFFFFD400) else Color.White.copy(alpha = .52f),
                    inactiveTrackColor = Color.White.copy(alpha = .34f),
                ),
            )
        }
    }
}

@Composable
private fun VlcActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused || it.hasFocus },
        border = BorderStroke(
            width = if (focused) 4.dp else 1.dp,
            color = if (focused) Color.White else Color(0xFF5A5A5A),
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = when {
                focused -> Color(0xFFFFD400)
                primary -> Color(0xFFE5A00D)
                else -> Color.DarkGray
            },
            contentColor = if (focused || primary) Color.Black else Color.White,
        ),
    ) {
        Text(
            label,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
private fun VlcChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                label,
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Normal,
            )
        },
        modifier = Modifier.onFocusChanged { focused = it.isFocused || it.hasFocus },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color(0xFF171717),
            labelColor = Color.White,
            selectedContainerColor = Color(0xFF55420B),
            selectedLabelColor = Color.White,
        ),
        border = BorderStroke(
            width = if (focused) 4.dp else if (selected) 2.dp else 1.dp,
            color = when {
                focused -> Color(0xFFFFD400)
                selected -> Color(0xFFE5A00D)
                else -> Color(0xFF454545)
            },
        ),
    )
}

@Composable
private fun SettingsTitle(text: String) {
    Text(
        text,
        color = Color(0xFFE5A00D),
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 10.dp),
    )
}

@Composable
private fun VlcSelectionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        color = when {
            focused -> Color(0xFFE5A00D)
            selected -> Color(0xFF55420B)
            else -> Color(0xFF171717)
        },
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(
            width = when {
                focused -> 4.dp
                selected -> 2.dp
                else -> 1.dp
            },
            color = when {
                focused -> Color.White
                selected -> Color(0xFFE5A00D)
                else -> Color(0xFF454545)
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(onClick = onClick),
    ) {
        Text(
            text = if (selected) "✓  $label" else "    $label",
            color = if (focused) Color.Black else Color.White,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
}

private fun android.content.SharedPreferences.loadVlcSubtitleStyle(): VlcSubtitleStyle =
    VlcSubtitleStyle(
        font = VlcSubtitleFont.fromStorage(getString("subtitle_font", null)),
        sizePercent = getInt("subtitle_size", 100),
        color = getInt("subtitle_color", AndroidColor.WHITE),
        background = getInt("subtitle_background", AndroidColor.TRANSPARENT),
        edgeColor = getInt("subtitle_edge_color", AndroidColor.BLACK),
        edge = VlcSubtitleEdge.fromStoredValue(
            getInt("subtitle_edge_type", CaptionStyleCompat.EDGE_TYPE_OUTLINE),
        ),
        horizontalOffsetPercent = getInt("subtitle_horizontal_offset", 0).coerceIn(-100, 100),
        verticalOffsetPercent = getInt("subtitle_vertical_offset", 0).coerceIn(-100, 100),
        verticalWriting = getBoolean("subtitle_vertical_writing", false),
    )

private fun android.content.SharedPreferences.saveVlcSubtitleStyle(style: VlcSubtitleStyle) {
    edit()
        .putString("subtitle_font", style.font.storage)
        .putInt("subtitle_size", style.sizePercent)
        .putInt("subtitle_color", style.color)
        .putInt("subtitle_background", style.background)
        .putInt("subtitle_edge_color", style.edgeColor)
        .putInt("subtitle_edge_type", style.edge.storedValue)
        .putInt("subtitle_horizontal_offset", style.horizontalOffsetPercent)
        .putInt("subtitle_vertical_offset", style.verticalOffsetPercent)
        .putBoolean("subtitle_vertical_writing", style.verticalWriting)
        .apply()
}

private fun android.content.SharedPreferences.loadVlcVideoSettings(): VlcVideoSettings {
    val needsBrightnessMigration = getInt(VlcVideoSettingsSchemaKey, 0) < VlcVideoSettingsSchema
    val loaded = VlcVideoSettings(
        screenBrightness = getFloat("video_brightness_percent", 100f),
        pictureMode = VlcPictureMode.fromStorage(getString("video_picture_mode", null)),
        pictureBrightness = getFloat("video_picture_brightness", 0f),
        pictureContrast = getFloat("video_picture_contrast", 0f),
        pictureBlackLevel = getFloat("video_picture_black_level", 0f),
        pictureColorDepth = getFloat("video_picture_color_depth", 0f),
        pictureColorTemperature = getFloat("video_picture_color_temperature", 0f),
    )
    val normalized = loaded.normalizedForPlayback(
        resetLegacyWindowBrightness = needsBrightnessMigration,
    )
    if (needsBrightnessMigration || normalized != loaded) {
        saveVlcVideoSettings(normalized)
    }
    return normalized
}

private fun android.content.SharedPreferences.saveVlcVideoSettings(value: VlcVideoSettings) {
    val normalized = value.normalizedForPlayback()
    edit()
        .putInt(VlcVideoSettingsSchemaKey, VlcVideoSettingsSchema)
        .putBoolean("video_picture_controls_v1", true)
        .putFloat("video_brightness_percent", normalized.screenBrightness)
        .putString("video_picture_mode", normalized.pictureMode.storage)
        .putFloat("video_picture_brightness", normalized.pictureBrightness)
        .putFloat("video_picture_contrast", normalized.pictureContrast)
        .putFloat("video_picture_black_level", normalized.pictureBlackLevel)
        .putFloat("video_picture_color_depth", normalized.pictureColorDepth)
        .putFloat("video_picture_color_temperature", normalized.pictureColorTemperature)
        .remove("video_brightness")
        .remove("video_tone_brightness")
        .remove("video_contrast")
        .remove("video_saturation")
        .remove("video_color_temperature")
        .apply()
}

private fun android.content.SharedPreferences.isVlcVideoPresetAvailable(slot: Int): Boolean =
    getBoolean("video_screen_preset_${slot}_saved", false)

private fun android.content.SharedPreferences.saveVlcVideoPreset(
    slot: Int,
    settings: VlcVideoSettings,
    scale: VlcVideoScale,
): Boolean {
    val prefix = "video_screen_preset_${slot}_"
    val normalized = settings.normalizedForPlayback()
    return edit()
        .putBoolean("${prefix}saved", true)
        .putInt("$prefix$VlcVideoPresetSchemaSuffix", VlcVideoSettingsSchema)
        .putFloat("${prefix}brightness", normalized.screenBrightness)
        .putString("${prefix}scale_mode", scale.storage)
        .putString("${prefix}picture_mode", normalized.pictureMode.storage)
        .putFloat("${prefix}picture_brightness", normalized.pictureBrightness)
        .putFloat("${prefix}picture_contrast", normalized.pictureContrast)
        .putFloat("${prefix}picture_black_level", normalized.pictureBlackLevel)
        .putFloat("${prefix}picture_color_depth", normalized.pictureColorDepth)
        .putFloat("${prefix}picture_color_temperature", normalized.pictureColorTemperature)
        .commit()
}

private fun android.content.SharedPreferences.loadVlcVideoPreset(
    slot: Int,
): Pair<VlcVideoSettings, VlcVideoScale>? {
    val prefix = "video_screen_preset_${slot}_"
    if (!getBoolean("${prefix}saved", false)) return null
    val needsBrightnessMigration =
        getInt("$prefix$VlcVideoPresetSchemaSuffix", 0) < VlcVideoSettingsSchema
    val loaded = VlcVideoSettings(
        screenBrightness = getFloat("${prefix}brightness", 100f),
        pictureMode = VlcPictureMode.fromStorage(getString("${prefix}picture_mode", null)),
        pictureBrightness = getFloat("${prefix}picture_brightness", 0f),
        pictureContrast = getFloat("${prefix}picture_contrast", 0f),
        pictureBlackLevel = getFloat("${prefix}picture_black_level", 0f),
        pictureColorDepth = getFloat("${prefix}picture_color_depth", 0f),
        pictureColorTemperature = getFloat("${prefix}picture_color_temperature", 0f),
    )
    val normalized = loaded.normalizedForPlayback(
        resetLegacyWindowBrightness = needsBrightnessMigration,
    )
    val scale = VlcVideoScale.fromStorage(getString("${prefix}scale_mode", null))
    if (needsBrightnessMigration || normalized != loaded) {
        saveVlcVideoPreset(slot, normalized, scale)
    }
    return normalized to scale
}

private fun VlcSubtitleStyle.toSharedSubtitleAppearance(): SubtitleAppearance =
    SubtitleAppearance(
        sizePercent = sizePercent,
        horizontalOffsetPercent = horizontalOffsetPercent,
        verticalOffsetPercent = verticalOffsetPercent,
        verticalWriting = verticalWriting,
        foregroundColor = color,
        backgroundColor = background,
        edgeType = when (edge) {
            VlcSubtitleEdge.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
            VlcSubtitleEdge.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
            VlcSubtitleEdge.SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
        },
        edgeColor = edgeColor,
    )

private fun resolveVlcSubtitleTypeface(
    context: Context,
    font: VlcSubtitleFont,
    customFontFile: File,
): Typeface = when (font) {
    VlcSubtitleFont.SYSTEM -> Typeface.DEFAULT
    VlcSubtitleFont.ASIA_B ->
        ResourcesCompat.getFont(context, R.font.asia_cinema_b) ?: Typeface.DEFAULT
    VlcSubtitleFont.ASIA_M ->
        ResourcesCompat.getFont(context, R.font.asia_cinema_m) ?: Typeface.DEFAULT
    VlcSubtitleFont.ASIA_L ->
        ResourcesCompat.getFont(context, R.font.asia_cinema_l) ?: Typeface.DEFAULT
    VlcSubtitleFont.CUSTOM -> runCatching {
        require(customFontFile.isFile && customFontFile.length() > 0L)
        Typeface.createFromFile(customFontFile)
    }.getOrElse {
        ResourcesCompat.getFont(context, R.font.cinema) ?: Typeface.SERIF
    }
    VlcSubtitleFont.GOWUN ->
        ResourcesCompat.getFont(context, R.font.cinema) ?: Typeface.SERIF
    VlcSubtitleFont.GOTHIC -> Typeface.create("sans-serif", Typeface.NORMAL)
    VlcSubtitleFont.SERIF -> Typeface.create("serif", Typeface.NORMAL)
    VlcSubtitleFont.ROUNDED -> Typeface.create("sans-serif-rounded", Typeface.NORMAL)
}

private fun buildVlcArguments(
    context: Context,
    style: VlcSubtitleStyle,
    customFontFile: File,
    optimizationMode: VlcOptimizationMode,
    bufferProfile: VlcBufferProfile,
): ArrayList<String> = arrayListOf<String>().apply {
    add("--audio-time-stretch")
    add("--network-caching=${bufferProfile.networkMs}")
    add("--file-caching=${bufferProfile.fileMs}")
    if (optimizationMode == VlcOptimizationMode.STABILITY) {
        add("--drop-late-frames")
        add("--skip-frames")
    }
    // VLC's text scale also affects ASS/SSA, while the freetype size only
    // affects plain text subtitles. Keep one neutral freetype baseline and
    // apply the user's percentage once through sub-text-scale.
    add("--freetype-rel-fontsize=16")
    add("--sub-text-scale=${style.sizePercent.coerceIn(50, 200)}")
    add("--freetype-color=${style.color and 0x00FFFFFF}")
    add("--freetype-opacity=${AndroidColor.alpha(style.color)}")
    add("--freetype-background-color=${style.background and 0x00FFFFFF}")
    add("--freetype-background-opacity=${AndroidColor.alpha(style.background)}")
    add("--freetype-outline-color=${style.edgeColor and 0x00FFFFFF}")
    add("--freetype-outline-thickness=4")
    add(
        "--freetype-outline-opacity=" +
            if (style.edge == VlcSubtitleEdge.OUTLINE) AndroidColor.alpha(style.edgeColor) else 0,
    )
    add("--freetype-shadow-color=${style.edgeColor and 0x00FFFFFF}")
    add(
        "--freetype-shadow-opacity=" +
            if (style.edge == VlcSubtitleEdge.SHADOW) AndroidColor.alpha(style.edgeColor) else 0,
    )
    add("--sub-margin=${(80 - style.verticalOffsetPercent * 2).coerceIn(0, 200)}")
    // freetype-font expects a font family, not an absolute file path. Keep
    // copied app fonts discoverable for libass and pass their real family.
    resolveVlcFontFile(context, style.font, customFontFile)?.let {
        add("--ssa-fontsdir=${it.parentFile?.absolutePath ?: context.filesDir.absolutePath}")
    }
    add("--freetype-font=${style.font.vlcFontFamily()}")
}

private fun VlcSubtitleFont.vlcFontFamily(): String = when (this) {
    VlcSubtitleFont.ASIA_B -> "KoreanCNMB"
    VlcSubtitleFont.ASIA_M -> "KoreanCNMM"
    VlcSubtitleFont.ASIA_L -> "KoreanCNML"
    VlcSubtitleFont.GOWUN -> "Gowun Batang"
    VlcSubtitleFont.SERIF -> "serif"
    VlcSubtitleFont.ROUNDED -> "sans-serif-rounded"
    VlcSubtitleFont.SYSTEM,
    VlcSubtitleFont.CUSTOM,
    VlcSubtitleFont.GOTHIC,
    -> "sans-serif"
}

private fun applyVlcWindowBrightness(activity: Activity?, brightnessPercent: Float) {
    val safePercent = brightnessPercent.takeIf { it.isFinite() }
        ?.coerceIn(1f, 100f)
        ?: VlcVideoSettings().screenBrightness
    val brightness = (safePercent / 100f).coerceIn(.01f, 1f)
    activity?.window?.let { window ->
        window.attributes = window.attributes.apply {
            screenBrightness = brightness
        }
    }
}

private fun applyVlcVideoScale(layout: VLCVideoLayout, mode: VlcVideoScale) {
    val videoView = layout.findFirstTextureView()
    layout.updatePlaybackView(R.id.playback_scale_update_cache, videoView ?: layout, mode) {
        if (videoView != null) {
            layout.scaleX = 1f
            layout.scaleY = 1f
            videoView.scaleX = mode.scaleX
            videoView.scaleY = mode.scaleY
            videoView.requestLayout()
            videoView.invalidate()
        } else {
            // Do not reset and reapply a SurfaceView's transform on each
            // subtitle/time/settings recomposition. That can disrupt TV output.
            layout.scaleX = mode.scaleX
            layout.scaleY = mode.scaleY
        }
    }
}

private fun applyVlcVideoAppearance(layout: VLCVideoLayout, settings: VlcVideoSettings) {
    // LibVLC's compatibility output is a SurfaceView (attachViews(..., false)).
    // SurfaceView pixels are composed outside this hierarchy, so forcing a
    // ColorMatrix on the container cannot adjust the video and can make some TV
    // compositors dim the whole layer. Keep that path untouched. If LibVLC uses
    // a TextureView on a supported device, the same neutral-safe paint applies.
    val target = layout.findFirstTextureView() ?: return
    layout.updatePlaybackView(R.id.playback_color_update_cache, target, settings) {
        val paint = buildVlcVideoLayerPaint(settings.normalizedForPlayback())
        if (paint == null) {
            target.setLayerType(View.LAYER_TYPE_NONE, null)
        } else {
            target.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
        }
        target.invalidate()
    }
}

private fun View.findFirstTextureView(): TextureView? {
    if (this is TextureView) return this
    if (this !is ViewGroup) return null
    for (index in 0 until childCount) {
        getChildAt(index).findFirstTextureView()?.let { return it }
    }
    return null
}

private fun buildVlcVideoLayerPaint(settings: VlcVideoSettings): Paint? {
    val normalized = settings.normalizedForPlayback()
    val pictureBrightness = normalized.pictureBrightness
    val pictureContrast = normalized.pictureContrast
    val pictureBlackLevel = normalized.pictureBlackLevel
    val pictureColorDepth = normalized.pictureColorDepth
    val pictureColorTemperature = normalized.pictureColorTemperature
    if (
        pictureBrightness == 0f &&
        pictureContrast == 0f &&
        pictureBlackLevel == 0f &&
        pictureColorDepth == 0f &&
        pictureColorTemperature == 0f
    ) {
        return null
    }
    val brightnessScale = 1f + pictureBrightness / 100f
    val contrastScale = 1f + pictureContrast / 100f
    val saturationScale = 1f + pictureColorDepth / 100f
    val temperature = pictureColorTemperature / 50f
    val redScale = (1f - temperature * .12f).coerceIn(.72f, 1.28f)
    val greenScale = (1f - abs(temperature) * .025f).coerceIn(.9f, 1.1f)
    val blueScale = (1f + temperature * .16f).coerceIn(.7f, 1.34f)
    val translate = pictureBlackLevel * .4f
    val colorMatrix = ColorMatrix().apply { setSaturation(saturationScale) }
    colorMatrix.postConcat(
        ColorMatrix(
            floatArrayOf(
                contrastScale * brightnessScale * redScale, 0f, 0f, 0f, translate,
                0f, contrastScale * brightnessScale * greenScale, 0f, 0f, translate,
                0f, 0f, contrastScale * brightnessScale * blueScale, 0f, translate,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
    return Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(colorMatrix)
    }
}

private fun resolveVlcFontFile(
    context: Context,
    font: VlcSubtitleFont,
    customFontFile: File,
): File? {
    if (font == VlcSubtitleFont.SYSTEM) return null
    if (font == VlcSubtitleFont.CUSTOM) return customFontFile.takeIf(File::isFile)
    if (font == VlcSubtitleFont.GOTHIC || font == VlcSubtitleFont.ROUNDED) {
        return listOf(
            File("/system/fonts/NotoSansCJK-Regular.ttc"),
            File("/system/fonts/NotoSansKR-Regular.otf"),
            File("/system/fonts/Roboto-Regular.ttf"),
        ).firstOrNull(File::isFile)
    }
    if (font == VlcSubtitleFont.SERIF) {
        return listOf(
            File("/system/fonts/NotoSerifCJK-Regular.ttc"),
            File("/system/fonts/NotoSerifKR-Regular.otf"),
            File("/system/fonts/NotoSerif-Regular.ttf"),
        ).firstOrNull(File::isFile)
    }
    val resource = when (font) {
        VlcSubtitleFont.ASIA_B -> R.font.asia_cinema_b
        VlcSubtitleFont.ASIA_M -> R.font.asia_cinema_m
        VlcSubtitleFont.ASIA_L -> R.font.asia_cinema_l
        VlcSubtitleFont.GOWUN -> R.font.cinema
        else -> return null
    }
    val output = File(context.filesDir, "vlc-font-${font.storage}.ttf")
    if (!output.isFile || output.length() == 0L) {
        context.resources.openRawResource(resource).use { input ->
            output.outputStream().use(input::copyTo)
        }
    }
    return output
}

private fun PlaybackSubtitle.isPreferredKoreanTextSubtitle(): Boolean =
    isManualTextSubtitle() &&
        (language.orEmpty().isKoreanSubtitleName() || label.isKoreanSubtitleName())

private fun String.isKoreanSubtitleName(): Boolean =
    contains("한국", ignoreCase = true) ||
        contains("korean", ignoreCase = true) ||
        contains("kor", ignoreCase = true)

private fun List<VlcTrack>.bestNativeSubtitleMatch(
    subtitle: PlaybackSubtitle?,
): VlcTrack? {
    subtitle ?: return null
    val requestedName = subtitle.label.normalizedSubtitleTrackName()
    if (requestedName.isNotBlank()) {
        firstOrNull { it.name.normalizedSubtitleTrackName() == requestedName }?.let { return it }
        firstOrNull { track ->
            val candidate = track.name.normalizedSubtitleTrackName()
            candidate.isNotBlank() &&
                (candidate.contains(requestedName) || requestedName.contains(candidate))
        }?.let { return it }
    }
    return if (
        subtitle.language.orEmpty().isKoreanSubtitleName() ||
        subtitle.label.isKoreanSubtitleName()
    ) {
        firstOrNull { it.name.isKoreanSubtitleName() }
    } else {
        null
    }
}

private fun List<PlaybackSubtitle>.bestPlexTextSubtitleMatch(
    nativeTrackName: String?,
): PlaybackSubtitle? {
    val textChoices = filter { it.isManualTextSubtitle() }
    if (textChoices.isEmpty()) return null
    val normalizedNativeName = nativeTrackName.orEmpty().normalizedSubtitleTrackName()
    if (normalizedNativeName.isNotBlank()) {
        textChoices.firstOrNull {
            it.label.normalizedSubtitleTrackName() == normalizedNativeName
        }?.let { return it }
        textChoices.firstOrNull { subtitle ->
            val candidate = subtitle.label.normalizedSubtitleTrackName()
            candidate.isNotBlank() &&
                (candidate.contains(normalizedNativeName) || normalizedNativeName.contains(candidate))
        }?.let { return it }
    }
    val koreanChoices = textChoices.filter {
        it.language.orEmpty().isKoreanSubtitleName() || it.label.isKoreanSubtitleName()
    }
    return koreanChoices.singleOrNull()
        ?.takeIf { nativeTrackName.orEmpty().isKoreanSubtitleName() }
}

private fun String.normalizedSubtitleTrackName(): String =
    lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), "")

private fun String.withPlexToken(token: String): String {
    if (token.isBlank() || contains("X-Plex-Token=")) return this
    return Uri.parse(this).buildUpon()
        .appendQueryParameter("X-Plex-Token", token)
        .build()
        .toString()
}

private fun formatVlcTime(valueMs: Long): String {
    val totalSeconds = valueMs.coerceAtLeast(0L) / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
