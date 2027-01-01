package dev.sagor.mika.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.sagor.mika.media.MediaScanner
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.theme.LocalMikaColors

private data class OnboardingPermissionItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val granted: Boolean,
    val permanentlyDenied: Boolean,
    val actionLabel: String,
    val onRequest: () -> Unit
)

/**
 * First-launch welcome & permission setup screen shown before any OS permission dialog.
 * Groups permissions into Required (core audio/video media access to start background scanning early)
 * and Optional (notifications & battery optimization exemption).
 */
@Composable
fun OnboardingScreen(
    onAudioPermissionChanged: (Boolean) -> Unit,
    onVideoPermissionChanged: (Boolean) -> Unit,
    onLaunch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val accent = MaterialTheme.colorScheme.primary
    val secondary = LocalMikaColors.current.accentSecondary

    var audioGranted by remember { mutableStateOf(MediaScanner.hasAudioPermission(context)) }
    var videoGranted by remember { mutableStateOf(MediaScanner.hasVideoPermission(context)) }
    var notificationsGranted by remember {
        mutableStateOf(isNotificationsGranted(context))
    }
    var batteryOptIgnored by remember {
        mutableStateOf(isIgnoringBatteryOptimizations(context))
    }

    var audioDeniedOnce by remember { mutableStateOf(false) }
    var videoDeniedOnce by remember { mutableStateOf(false) }
    var notifDeniedOnce by remember { mutableStateOf(false) }

    fun refreshStates() {
        val nextAudio = MediaScanner.hasAudioPermission(context)
        val nextVideo = MediaScanner.hasVideoPermission(context)
        if (nextAudio != audioGranted) {
            audioGranted = nextAudio
            onAudioPermissionChanged(nextAudio)
        }
        if (nextVideo != videoGranted) {
            videoGranted = nextVideo
            onVideoPermissionChanged(nextVideo)
        }
        notificationsGranted = isNotificationsGranted(context)
        batteryOptIgnored = isIgnoringBatteryOptimizations(context)
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshStates()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val nextAudio = grants[MediaScanner.requiredAudioPermission()] == true ||
            MediaScanner.hasAudioPermission(context)
        val nextVideo = grants[MediaScanner.requiredVideoPermission()] == true ||
            MediaScanner.hasVideoPermission(context)
        if (!nextAudio) audioDeniedOnce = true
        if (!nextVideo) videoDeniedOnce = true
        audioGranted = nextAudio
        videoGranted = nextVideo
        onAudioPermissionChanged(nextAudio)
        onVideoPermissionChanged(nextVideo)
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) notifDeniedOnce = true
        notificationsGranted = granted || isNotificationsGranted(context)
    }

    fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun requestBatteryExemption() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }
    }

    val requiredItems = buildList {
        val audioPerm = MediaScanner.requiredAudioPermission()
        val videoPerm = MediaScanner.requiredVideoPermission()
        if (audioPerm == videoPerm) {
            add(
                OnboardingPermissionItem(
                    id = "media_all",
                    title = "Media Library Access",
                    subtitle = "Scan your audio & video files so playback starts instantly",
                    icon = MikaIcons.MusicNote,
                    granted = audioGranted && videoGranted,
                    permanentlyDenied = audioDeniedOnce && !audioGranted,
                    actionLabel = "Allow",
                    onRequest = {
                        mediaPermLauncher.launch(MediaScanner.requiredMediaPermissions().toTypedArray())
                    }
                )
            )
        } else {
            add(
                OnboardingPermissionItem(
                    id = "media_audio",
                    title = "Music & Audio Access",
                    subtitle = "Find your songs, albums, lyrics & folders in the background",
                    icon = MikaIcons.MusicNote,
                    granted = audioGranted,
                    permanentlyDenied = audioDeniedOnce && !audioGranted,
                    actionLabel = "Allow",
                    onRequest = { mediaPermLauncher.launch(arrayOf(audioPerm)) }
                )
            )
            add(
                OnboardingPermissionItem(
                    id = "media_video",
                    title = "Video Access",
                    subtitle = "Index device videos with crisp thumbnails and resume points",
                    icon = MikaIcons.VideoLinear,
                    granted = videoGranted,
                    permanentlyDenied = videoDeniedOnce && !videoGranted,
                    actionLabel = "Allow",
                    onRequest = { mediaPermLauncher.launch(arrayOf(videoPerm)) }
                )
            )
        }
    }

    val optionalItems = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(
                OnboardingPermissionItem(
                    id = "notifications",
                    title = "Playback Notifications",
                    subtitle = "Show lock screen and shade media controls while listening",
                    icon = MikaIcons.NotificationBell,
                    granted = notificationsGranted,
                    permanentlyDenied = notifDeniedOnce && !notificationsGranted,
                    actionLabel = "Allow",
                    onRequest = { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                )
            )
        }
        add(
            OnboardingPermissionItem(
                id = "battery",
                title = "Unrestricted Playback",
                subtitle = "Exempt Mika from battery optimization to stop background cutouts",
                icon = MikaIcons.Speedometer,
                granted = batteryOptIgnored,
                permanentlyDenied = false,
                actionLabel = "Allow",
                onRequest = { requestBatteryExemption() }
            )
        )
    }

    val allItems = requiredItems + optionalItems
    val grantedCount = allItems.count { it.granted }
    val totalCount = allItems.size.coerceAtLeast(1)
    val allRequiredGranted = requiredItems.all { it.granted }
    val anyDenied = allItems.any { it.permanentlyDenied }
    val progressAnim by animateFloatAsState(
        targetValue = grantedCount.toFloat() / totalCount.toFloat(),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "onboarding_progress"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        accent.copy(alpha = 0.06f),
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .testTag("onboarding_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    Brush.linearGradient(listOf(accent, secondary))
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = MikaIcons.MusicNote,
                                contentDescription = "Mika Player",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Welcome to Mika Player",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.5).sp
                                ),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "Your offline music & video studio with 10-band EQ, synchronized lyrics, radio, and smart playlists.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Progress card
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.22f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Setup Progress",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "$grantedCount/$totalCount granted",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = accent,
                                        modifier = Modifier.testTag("onboarding_progress_text")
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { progressAnim },
                                    color = accent,
                                    trackColor = accent.copy(alpha = 0.16f),
                                    strokeCap = StrokeCap.Round,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape)
                                )
                            }
                        }
                    }
                }

                // Required section
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "REQUIRED",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp
                            ),
                            color = accent
                        )
                        if (!allRequiredGranted && requiredItems.size > 1) {
                            TextButton(
                                onClick = {
                                    mediaPermLauncher.launch(MediaScanner.requiredMediaPermissions().toTypedArray())
                                },
                                modifier = Modifier.testTag("onboarding_allow_all_required")
                            ) {
                                Text("Allow All", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                items(requiredItems.size, key = { requiredItems[it].id }) { index ->
                    val item = requiredItems[index]
                    OnboardingPermissionRow(
                        item = item,
                        isRequired = true,
                        accent = accent,
                        onOpenSettings = ::openAppSettings
                    )
                }

                // Optional section
                item {
                    Text(
                        text = "OPTIONAL · SKIPPABLE",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }

                items(optionalItems.size, key = { optionalItems[it].id }) { index ->
                    val item = optionalItems[index]
                    OnboardingPermissionRow(
                        item = item,
                        isRequired = false,
                        accent = accent,
                        onOpenSettings = ::openAppSettings
                    )
                }

                if (anyDenied) {
                    item {
                        Surface(
                            onClick = ::openAppSettings,
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_open_settings_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = MikaIcons.Settings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Permission denied? Tap to Open App Settings",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(
                                    imageVector = MikaIcons.ArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Launch CTA
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedVisibility(
                        visible = allRequiredGranted,
                        enter = fadeIn() + scaleIn(initialScale = 0.95f)
                    ) {
                        Button(
                            onClick = onLaunch,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("onboarding_launch_button")
                        ) {
                            Text(
                                text = "Launch",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold)
                            )
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = MikaIcons.ArrowRight,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (!allRequiredGranted) {
                        Button(
                            onClick = {
                                mediaPermLauncher.launch(MediaScanner.requiredMediaPermissions().toTypedArray())
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("onboarding_grant_required_button")
                        ) {
                            Text(
                                text = "Grant Required Access",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingPermissionRow(
    item: OnboardingPermissionItem,
    isRequired: Boolean,
    accent: Color,
    onOpenSettings: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (item.granted) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLow,
        label = "perm_row_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            item.granted -> accent.copy(alpha = 0.45f)
            item.permanentlyDenied -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        },
        label = "perm_row_border"
    )
    val checkScale by animateFloatAsState(
        targetValue = if (item.granted) 1f else 0.88f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "perm_check_scale"
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("onboarding_perm_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .scale(checkScale)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        when {
                            item.granted -> accent
                            item.permanentlyDenied -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHighest
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (item.granted) MikaIcons.Check else item.icon,
                    contentDescription = if (item.granted) "Granted" else item.title,
                    tint = when {
                        item.granted -> MaterialTheme.colorScheme.onPrimary
                        item.permanentlyDenied -> MaterialTheme.colorScheme.error
                        else -> if (isRequired) accent else MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.granted) {
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "Granted",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = accent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            } else {
                Surface(
                    onClick = {
                        if (item.permanentlyDenied) onOpenSettings() else item.onRequest()
                    },
                    shape = RoundedCornerShape(50),
                    color = if (item.permanentlyDenied) MaterialTheme.colorScheme.error else accent,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("onboarding_perm_action_${item.id}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 14.dp)
                    ) {
                        Text(
                            text = if (item.permanentlyDenied) "Settings" else item.actionLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (item.permanentlyDenied) {
                                MaterialTheme.colorScheme.onError
                            } else {
                                MaterialTheme.colorScheme.onPrimary
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun isNotificationsGranted(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}
