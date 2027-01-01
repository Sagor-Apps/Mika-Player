package dev.sagor.mika

import dev.sagor.mika.ui.screens.OnboardingPermissionKind
import dev.sagor.mika.ui.screens.buildOnboardingPermissionItems
import dev.sagor.mika.ui.screens.computeOnboardingProgress
import dev.sagor.mika.ui.screens.formatPermissionProgressLabel
import dev.sagor.mika.ui.screens.shouldMarkPermanentlyDenied
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingPermissionsUnitTest {

    @Test
    fun onboardingItems_api33_placesRequiredBeforeOptional() {
        val items = buildOnboardingPermissionItems(
            isTiramisuOrAbove = true,
            audioGranted = false,
            videoGranted = false,
            notificationsGranted = false,
            batteryOptimizationExempt = false
        )

        assertEquals(4, items.size)
        assertTrue(items[0].isRequired)
        assertTrue(items[1].isRequired)
        assertFalse(items[2].isRequired)
        assertFalse(items[3].isRequired)
        assertEquals(OnboardingPermissionKind.AUDIO, items[0].kind)
        assertEquals(OnboardingPermissionKind.VIDEO, items[1].kind)
        assertEquals(OnboardingPermissionKind.NOTIFICATIONS, items[2].kind)
        assertEquals(OnboardingPermissionKind.BATTERY_OPTIMIZATION, items[3].kind)
    }

    @Test
    fun onboardingProgress_api33_unlocksLaunchOnlyWhenAllRequiredGranted() {
        val none = computeOnboardingProgress(
            isTiramisuOrAbove = true,
            audioGranted = false,
            videoGranted = false,
            notificationsGranted = true,
            batteryOptimizationExempt = true
        )
        assertEquals(0, none.requiredGranted)
        assertEquals(2, none.requiredTotal)
        assertEquals(2, none.optionalGranted)
        assertEquals(2, none.optionalTotal)
        assertFalse(none.allRequiredGranted)

        val partial = computeOnboardingProgress(
            isTiramisuOrAbove = true,
            audioGranted = true,
            videoGranted = false,
            notificationsGranted = true,
            batteryOptimizationExempt = true
        )
        assertEquals(1, partial.requiredGranted)
        assertFalse(partial.allRequiredGranted)

        val requiredOnly = computeOnboardingProgress(
            isTiramisuOrAbove = true,
            audioGranted = true,
            videoGranted = true,
            notificationsGranted = false,
            batteryOptimizationExempt = false
        )
        assertEquals(2, requiredOnly.requiredGranted)
        assertEquals(0, requiredOnly.optionalGranted)
        assertTrue(requiredOnly.allRequiredGranted)
        assertEquals(0.5f, requiredOnly.progressFraction, 0.001f)
    }

    @Test
    fun onboardingItems_legacyApi_usesSingleRequiredMediaStorageEntry() {
        val items = buildOnboardingPermissionItems(
            isTiramisuOrAbove = false,
            audioGranted = true,
            videoGranted = false,
            notificationsGranted = true,
            batteryOptimizationExempt = false
        )

        assertEquals(3, items.size)
        assertEquals(OnboardingPermissionKind.MEDIA_STORAGE, items[0].kind)
        assertTrue(items[0].isRequired)
        assertFalse(items[0].isGranted)

        val progress = computeOnboardingProgress(items)
        assertEquals(0, progress.requiredGranted)
        assertEquals(1, progress.requiredTotal)
        assertFalse(progress.allRequiredGranted)
    }

    @Test
    fun shouldMarkPermanentlyDenied_onlyWhenRequestedDeniedAndNoRationale() {
        assertFalse(shouldMarkPermanentlyDenied(hasBeenRequested = false, isGranted = false, shouldShowRationale = false))
        assertFalse(shouldMarkPermanentlyDenied(hasBeenRequested = true, isGranted = true, shouldShowRationale = false))
        assertFalse(shouldMarkPermanentlyDenied(hasBeenRequested = true, isGranted = false, shouldShowRationale = true))
        assertTrue(shouldMarkPermanentlyDenied(hasBeenRequested = true, isGranted = false, shouldShowRationale = false))
    }

    @Test
    fun onboardingItems_clearsPermanentDenialOnceGranted() {
        val items = buildOnboardingPermissionItems(
            isTiramisuOrAbove = true,
            audioGranted = true,
            videoGranted = false,
            notificationsGranted = false,
            batteryOptimizationExempt = false,
            audioPermanentlyDenied = true,
            videoPermanentlyDenied = true
        )

        assertFalse(items[0].isPermanentlyDenied)
        assertTrue(items[1].isPermanentlyDenied)
    }

    @Test
    fun formatPermissionProgressLabel_matchesExpectedDisplayFormat() {
        assertEquals("2/4 granted", formatPermissionProgressLabel(2, 4))
        assertEquals("0/2 granted", formatPermissionProgressLabel(0, 2))
    }

    @Test
    fun onboardingItems_api30Plus_includesOptionalAllFilesAccessWithoutBlockingLaunch() {
        val items = buildOnboardingPermissionItems(
            isTiramisuOrAbove = true,
            audioGranted = true,
            videoGranted = true,
            notificationsGranted = false,
            batteryOptimizationExempt = false,
            showAllFilesAccess = true,
            allFilesAccessGranted = false
        )

        assertEquals(5, items.size)
        val allFiles = items.last()
        assertEquals(OnboardingPermissionKind.ALL_FILES_ACCESS, allFiles.kind)
        assertFalse(allFiles.isRequired)
        assertFalse(allFiles.isGranted)
        assertFalse(allFiles.isPermanentlyDenied)

        val progress = computeOnboardingProgress(items)
        assertEquals(2, progress.requiredGranted)
        assertEquals(2, progress.requiredTotal)
        assertEquals(0, progress.optionalGranted)
        assertEquals(3, progress.optionalTotal)
        assertTrue(progress.allRequiredGranted)
    }

    @Test
    fun onboardingItems_belowApi30_omitsAllFilesAccess() {
        val items = buildOnboardingPermissionItems(
            isTiramisuOrAbove = false,
            audioGranted = true,
            videoGranted = true,
            notificationsGranted = true,
            batteryOptimizationExempt = true,
            showAllFilesAccess = false,
            allFilesAccessGranted = false
        )

        assertEquals(3, items.size)
        assertFalse(items.any { it.kind == OnboardingPermissionKind.ALL_FILES_ACCESS })
    }
}

