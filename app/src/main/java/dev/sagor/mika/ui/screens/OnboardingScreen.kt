package dev.sagor.mika.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import dev.sagor.mika.cache.CacheStorage
import dev.sagor.mika.media.MediaScanner
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.theme.LocalMikaColors
import dev.sagor.mika.ui.theme.LocalMikaHeadingFontFamily
import dev.sagor.mika.util.AppStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class OnboardingPermissionKind {
    MEDIA_STORAGE,
    AUDIO,
    VIDEO,
    NOTIFICATIONS,
    BATTERY_OPTIMIZATION,
    ALL_FILES_ACCESS
}

@Immutable
data class OnboardingPermissionItemState(
    val kind: OnboardingPermissionKind,
    val title: String,
    val subtitle: String,
    val isRequired: Boolean,
    val isGranted: Boolean,
    val isPermanentlyDenied: Boolean = false
)

@Immutable
data class OnboardingProgressSummary(
    val requiredGranted: Int,
    val requiredTotal: Int,
    val optionalGranted: Int,
    val optionalTotal: Int,
    val allRequiredGranted: Boolean
) {
    val totalGranted: Int get() = requiredGranted + optionalGranted
    val totalCount: Int get() = requiredTotal + optionalTotal
    val progressFraction: Float
        get() = if (totalCount == 0) 1f else totalGranted.toFloat() / totalCount.toFloat()
}

fun formatPermissionProgressLabel(granted: Int, total: Int): String = "$granted/$total granted"

fun shouldMarkPermanentlyDenied(
    hasBeenRequested: Boolean,
    isGranted: Boolean,
    shouldShowRationale: Boolean
): Boolean = hasBeenRequested && !isGranted && !shouldShowRationale

fun buildOnboardingPermissionItems(
    isTiramisuOrAbove: Boolean,
    audioGranted: Boolean,
    videoGranted: Boolean,
    notificationsGranted: Boolean,
    batteryOptimizationExempt: Boolean,
    audioPermanentlyDenied: Boolean = false,
    videoPermanentlyDenied: Boolean = false,
    notificationsPermanentlyDenied: Boolean = false,
    showAllFilesAccess: Boolean = false,
    allFilesAccessGranted: Boolean = false
): List<OnboardingPermissionItemState> = buildList {
    if (isTiramisuOrAbove) {
        add(
            OnboardingPermissionItemState(
                kind = OnboardingPermissionKind.AUDIO,
                title = "Audio Library",
                subtitle = "Scan and play local songs, albums, and playlists.",
                isRequired = true,
                isGranted = audioGranted,
                isPermanentlyDenied = audioPermanentlyDenied && !audioGranted
            )
        )
        add(
            OnboardingPermissionItemState(
                kind = OnboardingPermissionKind.VIDEO,
                title = "Video Library",
                subtitle = "Discover and play your local videos seamlessly.",
                isRequired = true,
                isGranted = videoGranted,
                isPermanentlyDenied = videoPermanentlyDenied && !videoGranted
            )
        )
    } else {
        val storageGranted = audioGranted && videoGranted
        add(
            OnboardingPermissionItemState(
                kind = OnboardingPermissionKind.MEDIA_STORAGE,
                title = "Media Access",
                subtitle = "Required to scan your local audio and video files.",
                isRequired = true,
                isGranted = storageGranted,
                isPermanentlyDenied = (audioPermanentlyDenied || videoPermanentlyDenied) && !storageGranted
            )
        )
    }

    add(
        OnboardingPermissionItemState(
            kind = OnboardingPermissionKind.NOTIFICATIONS,
            title = "Notifications",
            subtitle = "Playback controls in the shade and lock screen.",
            isRequired = false,
            isGranted = notificationsGranted,
            isPermanentlyDenied = notificationsPermanentlyDenied && !notificationsGranted
        )
    )
    if (showAllFilesAccess) {
        add(
            OnboardingPermissionItemState(
                kind = OnboardingPermissionKind.ALL_FILES_ACCESS,
                title = "All Files Access",
                subtitle = "Required for tag editing, copying, moving, deleting songs, backups, and file operations.",
                isRequired = true,
                isGranted = allFilesAccessGranted,
                isPermanentlyDenied = false
            )
        )
    }
}

fun computeOnboardingProgress(items: List<OnboardingPermissionItemState>): OnboardingProgressSummary {
    val required = items.filter { it.isRequired }
    val optional = items.filterNot { it.isRequired }
    val reqGranted = required.count { it.isGranted }
    val optGranted = optional.count { it.isGranted }
    return OnboardingProgressSummary(
        requiredGranted = reqGranted,
        requiredTotal = required.size,
        optionalGranted = optGranted,
        optionalTotal = optional.size,
        allRequiredGranted = required.isEmpty() || reqGranted == required.size
    )
}

fun computeOnboardingProgress(
    isTiramisuOrAbove: Boolean,
    audioGranted: Boolean,
    videoGranted: Boolean,
    notificationsGranted: Boolean,
    batteryOptimizationExempt: Boolean,
    showAllFilesAccess: Boolean = false,
    allFilesAccessGranted: Boolean = false
): OnboardingProgressSummary = computeOnboardingProgress(
    buildOnboardingPermissionItems(
        isTiramisuOrAbove = isTiramisuOrAbove,
        audioGranted = audioGranted,
        videoGranted = videoGranted,
        notificationsGranted = notificationsGranted,
        batteryOptimizationExempt = batteryOptimizationExempt,
        showAllFilesAccess = showAllFilesAccess,
        allFilesAccessGranted = allFilesAccessGranted
    )
)

@Composable
fun OnboardingScreen(
    onAudioPermissionChanged: (Boolean) -> Unit,
    onVideoPermissionChanged: (Boolean) -> Unit,
    onLaunch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val mikaColors = LocalMikaColors.current
    val headingFont = LocalMikaHeadingFontFamily.current
    val isTiramisuOrAbove = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val showAllFilesAccess = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    val scope = rememberCoroutineScope()

    var audioGranted by remember { mutableStateOf(MediaScanner.hasAudioPermission(context)) }
    var videoGranted by remember { mutableStateOf(MediaScanner.hasVideoPermission(context)) }
    var notificationsGranted by remember { mutableStateOf(isOnboardingNotificationsGranted(context)) }
    var batteryExempt by remember { mutableStateOf(isBatteryOptimizationExempt(context)) }
    var allFilesAccessGranted by remember {
        mutableStateOf(showAllFilesAccess && AppStorageManager.hasAllFilesAccess())
    }

    var requestedAudio by rememberSaveable { mutableStateOf(false) }
    var requestedVideo by rememberSaveable { mutableStateOf(false) }
    var requestedNotifications by rememberSaveable { mutableStateOf(false) }

    var audioPermanentlyDenied by rememberSaveable { mutableStateOf(false) }
    var videoPermanentlyDenied by rememberSaveable { mutableStateOf(false) }
    var notificationsPermanentlyDenied by rememberSaveable { mutableStateOf(false) }

    fun refreshAllPermissions() {
        val prevAudio = audioGranted
        val prevVideo = videoGranted
        val prevAllFiles = allFilesAccessGranted

        audioGranted = MediaScanner.hasAudioPermission(context)
        videoGranted = MediaScanner.hasVideoPermission(context)
        notificationsGranted = isOnboardingNotificationsGranted(context)
        batteryExempt = isBatteryOptimizationExempt(context)
        val nowAllFiles = showAllFilesAccess && AppStorageManager.hasAllFilesAccess()
        allFilesAccessGranted = nowAllFiles

        if (audioGranted) {
            audioPermanentlyDenied = false
            if (!prevAudio) onAudioPermissionChanged(true)
        }
        if (videoGranted) {
            videoPermanentlyDenied = false
            if (!prevVideo) onVideoPermissionChanged(true)
        }
        if (notificationsGranted) {
            notificationsPermanentlyDenied = false
        }
        if (nowAllFiles && !prevAllFiles) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    AppStorageManager.ensureDefaultSubfolders()
                    CacheStorage.migrateFallbackToAppRootIfGrantedSync(context)
                }
            }
        }
    }

    // Notify caller if required media permissions were already granted before entering onboarding.
    LaunchedEffect(Unit) {
        if (audioGranted) onAudioPermissionChanged(true)
        if (videoGranted) onVideoPermissionChanged(true)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAllPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioPerm = MediaScanner.requiredAudioPermission()
        val videoPerm = MediaScanner.requiredVideoPermission()

        val nowAudio = grants[audioPerm] == true || MediaScanner.hasAudioPermission(context)
        val nowVideo = grants[videoPerm] == true || MediaScanner.hasVideoPermission(context)

        if (grants.containsKey(audioPerm)) {
            audioPermanentlyDenied = shouldMarkPermanentlyDenied(
                hasBeenRequested = requestedAudio,
                isGranted = nowAudio,
                shouldShowRationale = activity?.let {
                    ActivityCompat.shouldShowRequestPermissionRationale(it, audioPerm)
                } ?: false
            )
        }
        if (grants.containsKey(videoPerm)) {
            videoPermanentlyDenied = shouldMarkPermanentlyDenied(
                hasBeenRequested = requestedVideo,
                isGranted = nowVideo,
                shouldShowRationale = activity?.let {
                    ActivityCompat.shouldShowRequestPermissionRationale(it, videoPerm)
                } ?: false
            )
        }

        audioGranted = nowAudio
        videoGranted = nowVideo
        onAudioPermissionChanged(nowAudio)
        onVideoPermissionChanged(nowVideo)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val nowGranted = granted || isOnboardingNotificationsGranted(context)
        notificationsGranted = nowGranted
        if (isTiramisuOrAbove) {
            notificationsPermanentlyDenied = shouldMarkPermanentlyDenied(
                hasBeenRequested = requestedNotifications,
                isGranted = nowGranted,
                shouldShowRationale = activity?.let {
                    ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.POST_NOTIFICATIONS)
                } ?: false
            )
        }
    }

    val permissionItems = remember(
        isTiramisuOrAbove,
        audioGranted,
        videoGranted,
        notificationsGranted,
        batteryExempt,
        audioPermanentlyDenied,
        videoPermanentlyDenied,
        notificationsPermanentlyDenied,
        showAllFilesAccess,
        allFilesAccessGranted
    ) {
        buildOnboardingPermissionItems(
            isTiramisuOrAbove = isTiramisuOrAbove,
            audioGranted = audioGranted,
            videoGranted = videoGranted,
            notificationsGranted = notificationsGranted,
            batteryOptimizationExempt = batteryExempt,
            audioPermanentlyDenied = audioPermanentlyDenied,
            videoPermanentlyDenied = videoPermanentlyDenied,
            notificationsPermanentlyDenied = notificationsPermanentlyDenied,
            showAllFilesAccess = showAllFilesAccess,
            allFilesAccessGranted = allFilesAccessGranted
        )
    }
    val requiredItems = remember(permissionItems) { permissionItems.filter { it.isRequired } }
    val optionalItems = remember(permissionItems) { permissionItems.filterNot { it.isRequired } }
    val progress = remember(permissionItems) { computeOnboardingProgress(permissionItems) }

    val animatedProgress by animateFloatAsState(
        targetValue = progress.progressFraction,
        animationSpec = spring(stiffness = 280f, dampingRatio = 0.85f),
        label = "onboarding_progress"
    )

    val requestSinglePermission: (OnboardingPermissionKind) -> Unit = { kind ->
        when (kind) {
            OnboardingPermissionKind.MEDIA_STORAGE -> {
                requestedAudio = true
                requestedVideo = true
                mediaPermissionLauncher.launch(MediaScanner.requiredMediaPermissions().toTypedArray())
            }
            OnboardingPermissionKind.AUDIO -> {
                requestedAudio = true
                mediaPermissionLauncher.launch(arrayOf(MediaScanner.requiredAudioPermission()))
            }
            OnboardingPermissionKind.VIDEO -> {
                requestedVideo = true
                mediaPermissionLauncher.launch(arrayOf(MediaScanner.requiredVideoPermission()))
            }
            OnboardingPermissionKind.NOTIFICATIONS -> {
                if (isTiramisuOrAbove) {
                    requestedNotifications = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    openAppDetailsSettings(context)
                }
            }
            OnboardingPermissionKind.BATTERY_OPTIMIZATION -> {
                openBatteryOptimizationSettings(context)
            }
            OnboardingPermissionKind.ALL_FILES_ACCESS -> {
                if (activity != null) {
                    AppStorageManager.requestAllFilesAccess(activity)
                } else {
                    runCatching {
                        context.startActivity(AppStorageManager.createManageAllFilesIntent(context))
                    }
                }
            }
        }
    }

    val requestMissingRequired: () -> Unit = {
        val missing = buildList {
            if (!audioGranted) {
                requestedAudio = true
                add(MediaScanner.requiredAudioPermission())
            }
            if (!videoGranted) {
                requestedVideo = true
                add(MediaScanner.requiredVideoPermission())
            }
        }.distinct()
        if (missing.isNotEmpty()) {
            mediaPermissionLauncher.launch(missing.toTypedArray())
        } else if (showAllFilesAccess && !allFilesAccessGranted) {
            if (activity != null) {
                AppStorageManager.requestAllFilesAccess(activity)
            } else {
                runCatching {
                    context.startActivity(AppStorageManager.createManageAllFilesIntent(context))
                }
            }
        }
    }

    val allMissingRequiredPermanentlyDenied = !progress.allRequiredGranted &&
        requiredItems.filterNot { it.isGranted }.all { it.isPermanentlyDenied }

    val bgBrush = remember(mikaColors.isDark, mikaColors.accent, mikaColors.accentSecondary, mikaColors.surfaceDeep) {
        Brush.verticalGradient(
            colors = if (mikaColors.isDark) {
                listOf(
                    mikaColors.accent.copy(alpha = 0.18f),
                    mikaColors.surfaceDeep,
                    mikaColors.surfaceDeep
                )
            } else {
                listOf(
                    mikaColors.accent.copy(alpha = 0.10f),
                    mikaColors.surfaceDeep,
                    mikaColors.surfaceDeep
                )
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .background(bgBrush)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("onboarding_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Welcome Hero Header
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = mikaColors.surfaceCard,
                        border = BorderStroke(1.dp, mikaColors.accent.copy(alpha = 0.35f)),
                        tonalElevation = 2.dp
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_default_img),
                            contentDescription = "Mika Player app icon",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(20.dp))
                        )
                    }

                    Text(
                        text = "Welcome to Mika Player",
                        fontFamily = headingFont,
                        fontSize = 28.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.testTag("onboarding_welcome_title")
                    )

                    Text(
                        text = "Your private local audio and video player with lossless playback, synced lyrics, smart playlists, and full theme customization. Grant the permissions below to get started.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 20.sp
                    )
                }

                // Overall progress card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = mikaColors.surfaceCard,
                    border = BorderStroke(1.dp, mikaColors.glassBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_progress_card")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = MikaIcons.Shield,
                                    contentDescription = "Permissions progress",
                                    tint = mikaColors.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Setup Progress",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = formatPermissionProgressLabel(progress.totalGranted, progress.totalCount),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = mikaColors.accent,
                                modifier = Modifier.testTag("onboarding_progress_label")
                            )
                        }

                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            color = mikaColors.accent,
                            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                        )
                    }
                }

                // Required Permissions Section
                OnboardingSectionHeader(
                    title = "Required",
                    badgeText = formatPermissionProgressLabel(progress.requiredGranted, progress.requiredTotal),
                    accentColor = mikaColors.accent,
                    modifier = Modifier.testTag("onboarding_required_header")
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    requiredItems.forEach { item ->
                        OnboardingPermissionRow(
                            item = item,
                            accentColor = mikaColors.accent,
                            cardColor = mikaColors.surfaceCard,
                            borderColor = if (item.isGranted) {
                                mikaColors.accent.copy(alpha = 0.45f)
                            } else {
                                mikaColors.glassBorder
                            },
                            onAllowClick = { requestSinglePermission(item.kind) },
                            onOpenSettingsClick = { openAppDetailsSettings(context) }
                        )
                    }
                }

                // Optional Permissions Section
                Spacer(modifier = Modifier.height(4.dp))
                OnboardingSectionHeader(
                    title = "Optional",
                    badgeText = "Skippable · ${formatPermissionProgressLabel(progress.optionalGranted, progress.optionalTotal)}",
                    accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("onboarding_optional_header")
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    optionalItems.forEach { item ->
                        OnboardingPermissionRow(
                            item = item,
                            accentColor = mikaColors.accent,
                            cardColor = mikaColors.surfaceCard.copy(alpha = 0.90f),
                            borderColor = if (item.isGranted) {
                                mikaColors.accent.copy(alpha = 0.35f)
                            } else {
                                mikaColors.glassBorder
                            },
                            onAllowClick = { requestSinglePermission(item.kind) },
                            onOpenSettingsClick = { openAppDetailsSettings(context) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }

            // Bottom Action Bar
            Surface(
                color = mikaColors.surfaceDeep.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, mikaColors.glassBorder.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedVisibility(
                        visible = progress.allRequiredGranted,
                        enter = fadeIn() + scaleIn(initialScale = 0.94f) + slideInVertically { it / 3 },
                        exit = fadeOut()
                    ) {
                        Button(
                            onClick = onLaunch,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = mikaColors.accent,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("onboarding_launch_button")
                        ) {
                            Text(
                                text = "Launch",
                                fontFamily = headingFont,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = MikaIcons.ArrowRight,
                                contentDescription = "Launch Mika Player",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (!progress.allRequiredGranted) {
                        if (allMissingRequiredPermanentlyDenied) {
                            Button(
                                onClick = { openAppDetailsSettings(context) },
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = mikaColors.accent,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .testTag("onboarding_open_settings_cta")
                            ) {
                                Icon(
                                    imageVector = MikaIcons.Settings,
                                    contentDescription = "Open App Settings",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Open App Settings",
                                    fontFamily = headingFont,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else {
                            Button(
                                onClick = requestMissingRequired,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = mikaColors.accent,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .testTag("onboarding_grant_required_button")
                            ) {
                                Text(
                                    text = "Grant Required Access",
                                    fontFamily = headingFont,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Text(
                            text = "Grant all required permissions (including All Files Access) to unlock Launch.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingSectionHeader(
    title: String,
    badgeText: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = badgeText,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = accentColor
        )
    }
}

@Composable
private fun OnboardingPermissionRow(
    item: OnboardingPermissionItemState,
    accentColor: Color,
    cardColor: Color,
    borderColor: Color,
    onAllowClick: () -> Unit,
    onOpenSettingsClick: () -> Unit
) {
    val icon: ImageVector = when (item.kind) {
        OnboardingPermissionKind.MEDIA_STORAGE -> MikaIcons.MusicNote
        OnboardingPermissionKind.AUDIO -> MikaIcons.MusicNote
        OnboardingPermissionKind.VIDEO -> MikaIcons.VideoLinear
        OnboardingPermissionKind.NOTIFICATIONS -> MikaIcons.NotificationBell
        OnboardingPermissionKind.BATTERY_OPTIMIZATION -> MikaIcons.Clock
        OnboardingPermissionKind.ALL_FILES_ACCESS -> MikaIcons.Folder
    }
    val tagKey = item.kind.name.lowercase()

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cardColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("onboarding_item_$tagKey")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (item.isGranted) accentColor.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (item.isGranted) MikaIcons.TickCircle else icon,
                        contentDescription = if (item.isGranted) "${item.title} granted" else item.title,
                        tint = if (item.isGranted) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                }

                when {
                    item.isGranted -> {
                        Surface(
                            shape = CircleShape,
                            color = accentColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "Done",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = accentColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                    item.isPermanentlyDenied -> {
                        TextButton(
                            onClick = onOpenSettingsClick,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("onboarding_open_settings_$tagKey")
                        ) {
                            Text(
                                text = "Settings",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = accentColor
                            )
                        }
                    }
                    else -> {
                        OutlinedButton(
                            onClick = onAllowClick,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (item.isRequired) accentColor else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("onboarding_allow_$tagKey")
                        ) {
                            Text(
                                text = if (item.kind == OnboardingPermissionKind.BATTERY_OPTIMIZATION) "Set" else "Allow",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (item.isRequired) accentColor else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (item.isPermanentlyDenied && !item.isGranted) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Permission denied permanently. Enable it in App Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private fun isOnboardingNotificationsGranted(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}

private fun isBatteryOptimizationExempt(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun openBatteryOptimizationSettings(context: Context) {
    val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val launched = runCatching { context.startActivity(listIntent) }.isSuccess
    if (!launched) {
        openAppDetailsSettings(context)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
