package com.aim.core.design.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object AimSpacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val screen = 16.dp
    val listItemHeight = 68.dp
}

object AimShapes {
    val xs = RoundedCornerShape(6.dp)
    val sm = RoundedCornerShape(10.dp)
    val md = RoundedCornerShape(14.dp)
    val lg = RoundedCornerShape(18.dp)
    val xl = RoundedCornerShape(24.dp)
    val bubbleMine = RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)
    val bubbleOther = RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp)

    val Material = Shapes(
        extraSmall = xs, small = sm, medium = md, large = lg, extraLarge = xl,
    )
}