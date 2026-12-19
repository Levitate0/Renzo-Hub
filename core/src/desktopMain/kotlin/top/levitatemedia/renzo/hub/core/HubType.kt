package top.levitatemedia.renzo.hub.core

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

/**
 * Desktop side of [GeistFamily]: the same .ttf files, loaded from the module's
 * classpath resources (desktopMain/resources/font/).
 */
actual val GeistFamily: FontFamily = FontFamily(
    Font("font/geist_regular.ttf", FontWeight.Normal, FontStyle.Normal),
    Font("font/geist_medium.ttf", FontWeight.Medium, FontStyle.Normal),
    Font("font/geist_semibold.ttf", FontWeight.SemiBold, FontStyle.Normal),
    Font("font/geist_bold.ttf", FontWeight.Bold, FontStyle.Normal),
)

actual val FrauncesFamily: FontFamily = FontFamily(
    Font("font/fraunces_regular.ttf", FontWeight.Normal, FontStyle.Normal),
    Font("font/fraunces_medium.ttf", FontWeight.Medium, FontStyle.Normal),
    Font("font/fraunces_semibold.ttf", FontWeight.SemiBold, FontStyle.Normal),
)

actual val MonoFamily: FontFamily = FontFamily(
    Font("font/jetbrainsmono_regular.ttf", FontWeight.Normal, FontStyle.Normal),
    Font("font/jetbrainsmono_medium.ttf", FontWeight.Medium, FontStyle.Normal),
    Font("font/jetbrainsmono_semibold.ttf", FontWeight.SemiBold, FontStyle.Normal),
)
