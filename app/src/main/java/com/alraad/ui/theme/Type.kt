package com.alraad.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// TODO(fonts): the redesigned typography wants Cairo (headings), Tajawal (body) and
// Inter (labels). The six TTFs are ready but could not be uploaded through the
// GitHub connector (it corrupts binary files: a 74-byte test came back as 116 bytes),
// so res/font/ is still empty and this file temporarily falls back to system fonts
// to keep the build green. To restore the intended fonts:
//   1. Copy these files into app/src/main/res/font/ (names matter):
//        cairo_bold.ttf        (Cairo Bold 700)
//        cairo_semibold.ttf    (Cairo SemiBold 600)
//        tajawal_regular.ttf   (Tajawal Regular 400)
//        tajawal_medium.ttf    (Tajawal Medium 500)
//        tajawal_bold.ttf      (Tajawal Bold 700)
//        inter_medium.ttf      (Inter Medium 500)
//      (Cairo/Inter: static instances from Google Fonts; Tajawal: google/fonts repo.)
//   2. Replace the three FontFamily.Default values below with:
//        CairoFamily   = FontFamily(Font(R.font.cairo_bold, Bold), Font(R.font.cairo_semibold, SemiBold))
//        TajawalFamily = FontFamily(Font(R.font.tajawal_regular, Normal), Font(R.font.tajawal_medium, Medium),
//                                   Font(R.font.tajawal_bold, Bold))
//        InterFamily   = FontFamily(Font(R.font.inter_medium, Medium))
//   3. Re-run ./gradlew assembleDebug.

val CairoFamily = FontFamily.Default
val TajawalFamily = FontFamily.Default
val InterFamily = FontFamily.Default

val AlRaadTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = CairoFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp,
        lineHeight = 36.sp, letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = CairoFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp,
        lineHeight = 28.sp, letterSpacing = (-0.2).sp,
    ),
    headlineSmall = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = TajawalFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = TajawalFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontFamily = TajawalFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
)
