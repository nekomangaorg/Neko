package org.nekomanga.presentation.screens.onboarding

enum class OnboardingStep {
    Welcome,
    Theme,
    Storage,
    Permissions;

    val isFirst: Boolean
        get() = ordinal == 0

    val isLast: Boolean
        get() = ordinal == entries.lastIndex

    fun next(): OnboardingStep = entries.getOrElse(ordinal + 1) { this }

    fun previous(): OnboardingStep = entries.getOrElse(ordinal - 1) { this }
}
