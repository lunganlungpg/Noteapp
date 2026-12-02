package com.lungan.noteapp.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Handwritten feel using the platform Cursive family.
 *
 * To upgrade to a real handwritten font (Caveat / Kalam / Patrick Hand):
 *   1. Download the .ttf from Google Fonts.
 *   2. Drop it into app/src/main/res/font/ (e.g. caveat_regular.ttf).
 *   3. Replace Handwritten below with:
 *      FontFamily(Font(R.font.caveat_regular))
 */
val Handwritten: FontFamily = FontFamily.Cursive

val HandwrittenBody = TextStyle(
    fontFamily = Handwritten,
    fontWeight = FontWeight.Normal,
    fontSize = 22.sp,
    lineHeight = 30.sp,
    letterSpacing = 0.2.sp
)

val HandwrittenTitle = TextStyle(
    fontFamily = Handwritten,
    fontWeight = FontWeight.Medium,
    fontSize = 30.sp,
    lineHeight = 38.sp
)

val NoteappTypography = Typography(
    bodyLarge = HandwrittenBody,
    titleLarge = HandwrittenTitle,
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp
    )
)
