package dev.safekin.designsystem

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

@OptIn(ExperimentalTextApi::class)
private fun variable(file: Int, vararg weights: Int) = FontFamily(
    weights.map {
        Font(
            file,
            FontWeight(it),
            variationSettings = FontVariation.Settings(FontVariation.weight(it))
        )
    }
)

/** Text and measurements. */
val SafeKinSans = variable(R.font.radio_canada, 400, 500, 600, 700)

/** Pairing codes and file rows, where every character must be told apart. */
val SafeKinMono = variable(R.font.atkinson_mono, 400, 600)
