package com.github.nothing3963.music.ui

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.palette.graphics.Palette
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.tatarka.google.material.dynamiccolor.DynamicColor
import me.tatarka.google.material.dynamiccolor.MaterialDynamicColors
import me.tatarka.google.material.hct.Hct
import me.tatarka.google.material.scheme.SchemeTonalSpot

/** Default seed used when dynamic theme is off or nothing is playing. */
val DEFAULT_SEED_COLOR = Color(0xFF4285F4)

/**
 * Build a full Material3 color scheme from a seed color using
 * SchemeTonalSpot(seed, dark) + MaterialDynamicColors roles.
 */
fun tonalSchemeFromSeed(seed: Color, dark: Boolean): ColorScheme {
    val scheme = SchemeTonalSpot(Hct.fromInt(seed.toArgb()), dark, 0.0)
    val dyn = MaterialDynamicColors()
    fun c(role: DynamicColor): Color = Color(role.getArgb(scheme))
    return if (dark) {
        darkColorScheme(
            primary = c(dyn.primary()), onPrimary = c(dyn.onPrimary()),
            primaryContainer = c(dyn.primaryContainer()), onPrimaryContainer = c(dyn.onPrimaryContainer()),
            inversePrimary = c(dyn.inversePrimary()),
            secondary = c(dyn.secondary()), onSecondary = c(dyn.onSecondary()),
            secondaryContainer = c(dyn.secondaryContainer()), onSecondaryContainer = c(dyn.onSecondaryContainer()),
            tertiary = c(dyn.tertiary()), onTertiary = c(dyn.onTertiary()),
            tertiaryContainer = c(dyn.tertiaryContainer()), onTertiaryContainer = c(dyn.onTertiaryContainer()),
            background = c(dyn.background()), onBackground = c(dyn.onBackground()),
            surface = c(dyn.surface()), onSurface = c(dyn.onSurface()),
            surfaceVariant = c(dyn.surfaceVariant()), onSurfaceVariant = c(dyn.onSurfaceVariant()),
            surfaceTint = c(dyn.surfaceTint()),
            inverseSurface = c(dyn.inverseSurface()), inverseOnSurface = c(dyn.inverseOnSurface()),
            error = c(dyn.error()), onError = c(dyn.onError()),
            errorContainer = c(dyn.errorContainer()), onErrorContainer = c(dyn.onErrorContainer()),
            outline = c(dyn.outline()), outlineVariant = c(dyn.outlineVariant()),
            scrim = c(dyn.scrim()),
            surfaceBright = c(dyn.surfaceBright()), surfaceDim = c(dyn.surfaceDim()),
            surfaceContainer = c(dyn.surfaceContainer()),
            surfaceContainerHigh = c(dyn.surfaceContainerHigh()),
            surfaceContainerHighest = c(dyn.surfaceContainerHighest()),
            surfaceContainerLow = c(dyn.surfaceContainerLow()),
            surfaceContainerLowest = c(dyn.surfaceContainerLowest()),
            primaryFixed = c(dyn.primaryFixed()), primaryFixedDim = c(dyn.primaryFixedDim()),
            onPrimaryFixed = c(dyn.onPrimaryFixed()), onPrimaryFixedVariant = c(dyn.onPrimaryFixedVariant()),
            secondaryFixed = c(dyn.secondaryFixed()), secondaryFixedDim = c(dyn.secondaryFixedDim()),
            onSecondaryFixed = c(dyn.onSecondaryFixed()), onSecondaryFixedVariant = c(dyn.onSecondaryFixedVariant()),
            tertiaryFixed = c(dyn.tertiaryFixed()), tertiaryFixedDim = c(dyn.tertiaryFixedDim()),
            onTertiaryFixed = c(dyn.onTertiaryFixed()), onTertiaryFixedVariant = c(dyn.onTertiaryFixedVariant())
        )
    } else {
        lightColorScheme(
            primary = c(dyn.primary()), onPrimary = c(dyn.onPrimary()),
            primaryContainer = c(dyn.primaryContainer()), onPrimaryContainer = c(dyn.onPrimaryContainer()),
            inversePrimary = c(dyn.inversePrimary()),
            secondary = c(dyn.secondary()), onSecondary = c(dyn.onSecondary()),
            secondaryContainer = c(dyn.secondaryContainer()), onSecondaryContainer = c(dyn.onSecondaryContainer()),
            tertiary = c(dyn.tertiary()), onTertiary = c(dyn.onTertiary()),
            tertiaryContainer = c(dyn.tertiaryContainer()), onTertiaryContainer = c(dyn.onTertiaryContainer()),
            background = c(dyn.background()), onBackground = c(dyn.onBackground()),
            surface = c(dyn.surface()), onSurface = c(dyn.onSurface()),
            surfaceVariant = c(dyn.surfaceVariant()), onSurfaceVariant = c(dyn.onSurfaceVariant()),
            surfaceTint = c(dyn.surfaceTint()),
            inverseSurface = c(dyn.inverseSurface()), inverseOnSurface = c(dyn.inverseOnSurface()),
            error = c(dyn.error()), onError = c(dyn.onError()),
            errorContainer = c(dyn.errorContainer()), onErrorContainer = c(dyn.onErrorContainer()),
            outline = c(dyn.outline()), outlineVariant = c(dyn.outlineVariant()),
            scrim = c(dyn.scrim()),
            surfaceBright = c(dyn.surfaceBright()), surfaceDim = c(dyn.surfaceDim()),
            surfaceContainer = c(dyn.surfaceContainer()),
            surfaceContainerHigh = c(dyn.surfaceContainerHigh()),
            surfaceContainerHighest = c(dyn.surfaceContainerHighest()),
            surfaceContainerLow = c(dyn.surfaceContainerLow()),
            surfaceContainerLowest = c(dyn.surfaceContainerLowest()),
            primaryFixed = c(dyn.primaryFixed()), primaryFixedDim = c(dyn.primaryFixedDim()),
            onPrimaryFixed = c(dyn.onPrimaryFixed()), onPrimaryFixedVariant = c(dyn.onPrimaryFixedVariant()),
            secondaryFixed = c(dyn.secondaryFixed()), secondaryFixedDim = c(dyn.secondaryFixedDim()),
            onSecondaryFixed = c(dyn.onSecondaryFixed()), onSecondaryFixedVariant = c(dyn.onSecondaryFixedVariant()),
            tertiaryFixed = c(dyn.tertiaryFixed()), tertiaryFixedDim = c(dyn.tertiaryFixedDim()),
            onTertiaryFixed = c(dyn.onTertiaryFixed()), onTertiaryFixedVariant = c(dyn.onTertiaryFixedVariant())
        )
    }
}

/** Extract the dominant color of an artwork image (downscaled, software bitmap for Palette). */
suspend fun dominantColorOf(ctx: Context, artworkUri: String): Color? = withContext(Dispatchers.IO) {
    try {
        val request = ImageRequest.Builder(ctx)
            .data(artworkUri)
            .size(200)
            .allowHardware(false)
            .build()
        val result = SingletonImageLoader.get(ctx).execute(request)
        val bitmap = (result.image as? BitmapImage)?.bitmap ?: return@withContext null
        val palette = Palette.from(bitmap).maximumColorCount(16).generate()
        val rgb = palette.dominantSwatch?.rgb ?: palette.vibrantSwatch?.rgb ?: return@withContext null
        Color(rgb)
    } catch (e: Exception) {
        null
    }
}
