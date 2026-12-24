package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// =============================================================================
// Tahap 9A (Revisi Kontras WCAG) — Identitas Visual Resmi PosMawar (Biru & Putih)
// =============================================================================
val PosMawarPrimaryBlue = Color(0xFF0095D9)
val PosMawarPrimaryBlueDark = Color(0xFF0077B0)
/** Biru gelap khusus teks di atas putih / #EAF6FC (WCAG AA >= 5.68:1). */
val PosMawarPrimaryText = Color(0xFF006699)

val PosMawarWhite = Color(0xFFFFFFFF)
val PosMawarPureBlack = Color(0xFF000000)
val PosMawarLightBlue = Color(0xFFEAF6FC)
val PosMawarLightBlueStrong = Color(0xFFD5ECF8)
val PosMawarDarkText = Color(0xFF263746)
/** Teks sekunder di atas putih / #F7FAFC / #EAF6FC (WCAG AA >= 5.82:1). */
val PosMawarMutedText = Color(0xFF4E6172)
val PosMawarBorder = Color(0xFFE6EEF4)
val PosMawarBorderStrong = Color(0xFFCCDDE9)
val PosMawarSurfaceSubtle = Color(0xFFF7FAFC)

// Warna Semantik — Light Theme (seluruh pasangan teks/latar >= 4.91:1 WCAG AA)
val PosMawarSuccessGreen = Color(0xFF21A67A)
val PosMawarOnSuccessSolid = Color(0xFF0E2B20)
val PosMawarSuccessContainer = Color(0xFFE6F6F0)
val PosMawarOnSuccessContainer = Color(0xFF116146)

val PosMawarWarningOrange = Color(0xFFF3A847)
val PosMawarOnWarningSolid = PosMawarDarkText
val PosMawarWarningContainer = Color(0xFFFFF4E5)
val PosMawarOnWarningContainer = Color(0xFF7A4704)

val PosMawarErrorRed = Color(0xFFB82929)
val PosMawarErrorAccent = Color(0xFFD64545)
val PosMawarErrorContainer = Color(0xFFFCEBEB)
val PosMawarOnErrorContainer = Color(0xFF8B1E1E)

val PosMawarNeutralContainer = Color(0xFFEDF2F7)
val PosMawarNeutralText = Color(0xFF3E5163)

// Warna Semantik — Dark Theme (seluruh pasangan teks/latar >= 6.60:1 WCAG AA)
val PosMawarDarkSuccessContainer = Color(0xFF0F4030)
val PosMawarDarkOnSuccessContainer = Color(0xFF88E5C3)
val PosMawarDarkWarningContainer = Color(0xFF4A310B)
val PosMawarDarkOnWarningContainer = Color(0xFFFFD18A)
val PosMawarDarkErrorSolid = Color(0xFFFFB4AB)
val PosMawarDarkOnErrorSolid = Color(0xFF561E19)
val PosMawarDarkErrorContainer = Color(0xFF5C1D1D)
val PosMawarDarkOnErrorContainer = Color(0xFFFFB4AB)
val PosMawarDarkNeutralContainer = Color(0xFF233547)
val PosMawarDarkNeutralText = Color(0xFFCBD8E3)
val PosMawarDarkPrimaryText = Color(0xFF78CFF5)
val PosMawarDarkPrimaryContainer = Color(0xFF0E3D57)

// =============================================================================
// Alias Kompatibilitas untuk Seluruh Komponen Lama (Tahap 1–8E)
// =============================================================================
val SkyBluePrimary = PosMawarPrimaryBlue
val SkyBlueOnPrimary = PosMawarWhite
val SkyBlueContainer = PosMawarLightBlue
val SkyBlueOnContainer = PosMawarDarkText

val IceBlueSecondary = PosMawarPrimaryBlueDark
val IceBlueOnSecondary = PosMawarWhite
val IceBlueContainer = PosMawarLightBlue
val IceBlueOnContainer = PosMawarDarkText

val AzureMistTertiary = PosMawarPrimaryBlueDark
val AzureMistOnTertiary = PosMawarWhite
val AzureMistContainer = PosMawarLightBlue
val AzureMistOnTertiaryContainer = PosMawarPrimaryText

val SkyWhiteCanvas = PosMawarWhite
val SurfacePureWhite = PosMawarWhite
val SurfaceSkyTint = PosMawarLightBlue
val OnSkyInk = PosMawarDarkText
val OnSkyMuted = PosMawarMutedText
val SkyOutlineSubtle = PosMawarBorder

val StatusDemoAmber = PosMawarOnWarningContainer
val StatusDemoContainer = PosMawarWarningContainer
val StatusInfoBlue = PosMawarPrimaryText
val StatusInfoBlueContainer = PosMawarLightBlue
val StatusSuccessGreen = PosMawarSuccessGreen
val StatusSuccessContainer = PosMawarSuccessContainer
val StatusOfflineSlate = PosMawarNeutralText
val StatusOfflineContainer = PosMawarNeutralContainer

// Dark Theme Palette (Selaras dengan biru #0095D9)
val SkyBlueDarkPrimary = PosMawarDarkPrimaryText
val SkyBlueDarkOnPrimary = Color(0xFF00324A)
val SkyBlueDarkContainer = PosMawarDarkPrimaryContainer
val SkyBlueDarkOnContainer = Color(0xFFD8F0FC)

val IceBlueDarkSecondary = Color(0xFF84C9EC)
val IceBlueDarkOnSecondary = Color(0xFF00354D)
val IceBlueDarkContainer = Color(0xFF0E4360)
val IceBlueDarkOnContainer = Color(0xFFD6EEF9)

val AzureDarkTertiary = Color(0xFF5CE0B3)
val AzureDarkOnTertiary = Color(0xFF003828)
val AzureDarkContainer = PosMawarDarkSuccessContainer
val AzureDarkOnContainer = PosMawarDarkOnSuccessContainer

val DarkSkyCanvas = Color(0xFF0D1822)
val DarkSkySurface = Color(0xFF142433)
val DarkSkySurfaceVariant = Color(0xFF1C3144)
val DarkSkyOnSurface = Color(0xFFECF3F8)
val DarkSkyOnSurfaceMuted = Color(0xFFA7BCCD)
val DarkSkyOutline = Color(0xFF2B445B)

/**
 * Token pasangan warna semantik yang selalu sesuai dengan tema aktif (Light / Dark)
 * agar rasio kontras teks dan latar tetap konsisten di seluruh komponen PosMawar.
 */
data class PosMawarSemanticColors(
    val isDark: Boolean,
    val primaryText: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val primaryIcon: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val successSolid: Color,
    val onSuccessSolid: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val warningSolid: Color,
    val onWarningSolid: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val errorSolid: Color,
    val onErrorSolid: Color,
    val neutralContainer: Color,
    val onNeutralContainer: Color,
    val qrBackground: Color = PosMawarWhite,
    val qrForeground: Color = PosMawarPureBlack,
)

val LightPosMawarSemanticColors = PosMawarSemanticColors(
    isDark = false,
    primaryText = PosMawarPrimaryText,
    primaryContainer = PosMawarLightBlue,
    onPrimaryContainer = PosMawarDarkText,
    primaryIcon = PosMawarPrimaryBlue,
    successContainer = PosMawarSuccessContainer,
    onSuccessContainer = PosMawarOnSuccessContainer,
    successSolid = PosMawarSuccessGreen,
    onSuccessSolid = PosMawarOnSuccessSolid,
    warningContainer = PosMawarWarningContainer,
    onWarningContainer = PosMawarOnWarningContainer,
    warningSolid = PosMawarWarningOrange,
    onWarningSolid = PosMawarOnWarningSolid,
    errorContainer = PosMawarErrorContainer,
    onErrorContainer = PosMawarOnErrorContainer,
    errorSolid = PosMawarErrorRed,
    onErrorSolid = PosMawarWhite,
    neutralContainer = PosMawarNeutralContainer,
    onNeutralContainer = PosMawarNeutralText,
)

val DarkPosMawarSemanticColors = PosMawarSemanticColors(
    isDark = true,
    primaryText = PosMawarDarkPrimaryText,
    primaryContainer = PosMawarDarkPrimaryContainer,
    onPrimaryContainer = SkyBlueDarkOnContainer,
    primaryIcon = PosMawarDarkPrimaryText,
    successContainer = PosMawarDarkSuccessContainer,
    onSuccessContainer = PosMawarDarkOnSuccessContainer,
    successSolid = AzureDarkTertiary,
    onSuccessSolid = AzureDarkOnTertiary,
    warningContainer = PosMawarDarkWarningContainer,
    onWarningContainer = PosMawarDarkOnWarningContainer,
    warningSolid = PosMawarWarningOrange,
    onWarningSolid = PosMawarDarkText,
    errorContainer = PosMawarDarkErrorContainer,
    onErrorContainer = PosMawarDarkOnErrorContainer,
    errorSolid = PosMawarDarkErrorSolid,
    onErrorSolid = PosMawarDarkOnErrorSolid,
    neutralContainer = PosMawarDarkNeutralContainer,
    onNeutralContainer = PosMawarDarkNeutralText,
)

/**
 * Perhitungan rasio kontras WCAG 2.1 untuk verifikasi otomatis dan pengujian.
 */
object PosMawarContrast {
    fun relativeLuminance(color: Color): Double {
        fun channel(v: Float): Double {
            val d = v.toDouble()
            return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) +
            0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)
    }

    fun ratio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }
}
