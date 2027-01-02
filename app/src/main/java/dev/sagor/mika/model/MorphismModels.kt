package dev.sagor.mika.model

import androidx.compose.runtime.Immutable

/**
 * Global surface visual style applied across Mika Player via [dev.sagor.mika.ui.components.morphism].
 * Soft Frosted Glass is the default for both new and existing installs.
 */
@Immutable
enum class MorphismStyle(
    val label: String,
    val subtitle: String,
    val isBlurBased: Boolean
) {
    SOFT_FROSTED_GLASS(
        label = "Soft Frosted",
        subtitle = "Translucent glass & highlight",
        isBlurBased = true
    ),
    ACRYLIC_FROSTED(
        label = "Acrylic Glass",
        subtitle = "Heavy frosted density & blur",
        isBlurBased = true
    ),
    NEUMORPHISM(
        label = "Neumorphism",
        subtitle = "Embossed dual opposite shadows",
        isBlurBased = false
    ),
    SOFT_CLAY(
        label = "Soft Clay",
        subtitle = "Vivid puffy 3D clay depth",
        isBlurBased = false
    ),
    FLAT_MINIMAL(
        label = "Flat Minimal",
        subtitle = "Clean solid surface, no shadow",
        isBlurBased = false
    ),
    MATERIAL_SOFT_SHADOW(
        label = "Soft Shadow",
        subtitle = "Classic subtle drop elevation",
        isBlurBased = false
    ),
    GRADIENT_GLASS(
        label = "Gradient Glass",
        subtitle = "Frosted two-color gradient tint",
        isBlurBased = true
    ),
    OUTLINE_BORDERED(
        label = "Outline",
        subtitle = "Lightweight crisp border line",
        isBlurBased = false
    ),
    PRESSED_INSET(
        label = "Pressed Inset",
        subtitle = "Concave shadows pressed inward",
        isBlurBased = false
    ),
    DUAL_TONE_CLAY(
        label = "Dual-Tone Clay",
        subtitle = "Clay with two-color shadow",
        isBlurBased = false
    );

    companion object {
        val DEFAULT: MorphismStyle = SOFT_FROSTED_GLASS
    }
}

/**
 * Distinguishes surface scale/repetition context so blur-based styles stay smooth in long lists.
 */
enum class MorphismRole {
    /** Dialogs, bottom sheets, section headers, top-level cards, hub cards. */
    LargeSurface,

    /** Repeated rows inside scrollable lists (Track list, Queue, Folders, settings rows). */
    ListItem
}
