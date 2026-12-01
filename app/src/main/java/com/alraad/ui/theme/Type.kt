package com.alraad.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.unit.sp
import com.alraad.app.R

// Downloadable Fonts (Google Fonts provider): Cairo (headings), Tajawal (body)
// and Inter (labels) are downloaded on demand instead of being bundled as TTFs,
// so no binary font files need to be committed. The provider certificates live
// in res/values/font_certs.xml. All three families have been on Google Fonts
// for years, so they are available through the provider. On first launch (or
// offline / without Play Services) text falls back to the system font until
// the download completes; no local TTF fallback exists yet.

private val googleFontProvider =
    GoogleFont.Provider(
        providerAuthority = "com.google.android.gms.fonts",
        providerPackage = "com.google.android.gms",
        certificates = R.array.com_google_android_gms_fonts_certs,
    )

val CairoFamily =
    FontFamily(
        Font(googleFont = GoogleFont("Cairo"), fontProvider = googleFontProvider, weight = FontWeight.Bold),
        Font(googleFont = GoogleFont("Cairo"), fontProvider = googleFontProvider, weight = FontWeight.SemiBold),
    )

val TajawalFamily =
    FontFamily(
        Font(googleFont = GoogleFont("Tajawal"), fontProvider = googleFontProvider, weight = FontWeight.Normal),
        Font(googleFont = GoogleFont("Tajawal"), fontProvider = googleFontProvider, weight = FontWeight.Medium),
        Font(googleFont = GoogleFont("Tajawal"), fontProvider = googleFontProvider, weight = FontWeight.Bold),
    )

val InterFamily =
    FontFamily(
        Font(googleFont = GoogleFont("Inter"), fontProvider = googleFontProvider, weight = FontWeight.Medium),
    )

val AlRaadTypography =
    Typography(
        displayLarge =
            TextStyle(
                fontFamily = CairoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                lineHeight = 36.sp,
                letterSpacing = (-0.2).sp,
            ),
        titleLarge =
            TextStyle(
                fontFamily = CairoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                letterSpacing = (-0.2).sp,
            ),
        headlineSmall = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
        bodyLarge = TextStyle(fontFamily = TajawalFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
        bodyMedium = TextStyle(fontFamily = TajawalFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 22.sp),
        labelLarge = TextStyle(fontFamily = TajawalFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
        labelSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    )
