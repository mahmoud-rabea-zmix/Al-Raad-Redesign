package com.alraad.core.designsystem.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object AlRaadShapes {
    val Card = RoundedCornerShape(20.dp)
    val Button = RoundedCornerShape(14.dp)
    val Pill = RoundedCornerShape(999.dp)
    val Sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val Dialog = RoundedCornerShape(24.dp)
    val Poster = RoundedCornerShape(16.dp)
    val Chip = RoundedCornerShape(999.dp)
}

val AlRaadMaterialShapes =
    Shapes(
        small = AlRaadShapes.Button,
        medium = AlRaadShapes.Card,
        large = AlRaadShapes.Dialog,
        extraLarge = AlRaadShapes.Sheet,
    )
