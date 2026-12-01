package com.alraad.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
// Add fonts to res/font/: cairo_bold, cairo_semibold, tajawal_regular, tajawal_bold, tajawal_medium, inter_medium

val CairoFamily = FontFamily(
    Font(resId = R.font.cairo_bold, weight = FontWeight.Bold),
    Font(resId = R.font.cairo_semibold, weight = FontWeight.SemiBold)
)
val TajawalFamily = FontFamily(
    Font(resId = R.font.tajawal_regular, weight = FontWeight.Normal),
    Font(resId = R.font.tajawal_medium, weight = FontWeight.Medium),
    Font(resId = R.font.tajawal_bold, weight = FontWeight.Bold)
)
val InterFamily = FontFamily(
    Font(resId = R.font.inter_medium, weight = FontWeight.Medium)
)

val AlRaadTypography = Typography(
    displayLarge = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 36.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp),
    headlineSmall = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = TajawalFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = TajawalFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontFamily = TajawalFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
)
