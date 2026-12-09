package dev.expenselogger.email.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset

/**
 * Screen transitions, short and calm (Linear-like, no springs):
 *  - [sharedAxisX]: going deeper (Review, a Settings sub-page) slides in from the right; back
 *    slides the other way. Only a third of the width moves, with a fade.
 *  - [fadeThrough]: switching between unrelated destinations (bottom-bar tabs).
 */
private val Ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)

fun sharedAxisX(): (forward: Boolean) -> ContentTransform = { forward ->
    val slide = tween<IntOffset>(280, easing = Ease)
    (slideInHorizontally(slide) { w -> if (forward) w / 3 else -w / 3 } + fadeIn(tween(220, 60))) togetherWith
        (slideOutHorizontally(slide) { w -> if (forward) -w / 3 else w / 3 } + fadeOut(tween(120)))
}

fun fadeThrough(): ContentTransform =
    (fadeIn(tween(220, 60)) + scaleIn(tween(220, 60, Ease), initialScale = 0.98f)) togetherWith fadeOut(tween(100))
