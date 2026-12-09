package com.upitracker.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.upitracker.app.R

// Both fonts are variable (SIL Open Font Licence, see /licenses); one file serves every weight.
@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int) =
    Font(res, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/** Space Grotesk: numbers and headlines. */
val Display = FontFamily(
    variable(R.font.space_grotesk, 400),
    variable(R.font.space_grotesk, 500),
    variable(R.font.space_grotesk, 600),
    variable(R.font.space_grotesk, 700),
)

/** Inter: body text. */
val Body = FontFamily(
    variable(R.font.inter, 400),
    variable(R.font.inter, 500),
    variable(R.font.inter, 600),
    variable(R.font.inter, 700),
)

private fun display(size: Int, weight: Int, tracking: Double = -0.02) =
    TextStyle(fontFamily = Display, fontWeight = FontWeight(weight), fontSize = size.sp, letterSpacing = tracking.em, lineHeight = (size * 1.1).sp)

private fun body(size: Int, weight: Int, line: Double = 1.4) =
    TextStyle(fontFamily = Body, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = (size * line).sp)

val AppTypography = Typography(
    displayLarge = display(56, 700, -0.04),
    displayMedium = display(44, 700, -0.035),
    displaySmall = display(36, 700, -0.03),
    headlineLarge = display(32, 700),
    headlineMedium = display(28, 700),
    headlineSmall = display(24, 600),
    titleLarge = display(20, 600, -0.01),
    titleMedium = body(16, 600),
    titleSmall = body(14, 600),
    bodyLarge = body(16, 400),
    bodyMedium = body(14, 400),
    bodySmall = body(12, 400),
    labelLarge = body(14, 600),
    labelMedium = body(12, 600),
    labelSmall = body(11, 600),
)

/** The giant spend number on Home. */
val HeroNumber = display(60, 700, -0.05)

/** Small caps-style eyebrow label above sections. */
val Eyebrow = TextStyle(fontFamily = Body, fontWeight = FontWeight(600), fontSize = 11.sp, letterSpacing = 0.12.em)
