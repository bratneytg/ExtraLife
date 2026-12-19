package com.extralife.app.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalNavScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Espacio inferior que ocupan la barra flotante y la píldora de transferencia. */
val LocalBottomInset = staticCompositionLocalOf<Dp> { 0.dp }

@OptIn(ExperimentalSharedTransitionApi::class)
private val PhotoBounds = BoundsTransform { _, _ -> spring(dampingRatio = 0.85f, stiffness = 380f) }

/** La misma foto en la galería y en el visor: al abrirla «vuela» desde su miniatura y vuelve al cerrar. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedPhoto(id: Long): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val nav = LocalNavScope.current ?: return this
    return with(shared) {
        this@sharedPhoto.sharedElement(rememberSharedContentState("photo-$id"), nav, boundsTransform = PhotoBounds)
    }
}
