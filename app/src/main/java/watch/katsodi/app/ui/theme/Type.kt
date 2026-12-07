package watch.katsodi.app.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Manrope (text) and Oswald (display), OFL, from desktop/resources/fonts.
 * Manrope ships as script subsets (as on the website); Android 10+ chains them
 * as custom fallbacks so Latin and Cyrillic both use Manrope. Below 10 the
 * Latin subset is used and other scripts fall back to the system font.
 */
class KatsodiFonts(private val context: Context) {
    private val cache = HashMap<Int, FontFamily>()

    fun manrope(weight: FontWeight): FontFamily = cache.getOrPut(weight.weight) {
        if (Build.VERSION.SDK_INT >= 29) FontFamily(chained(weight.weight)) else latinOnly(weight)
    }

    val oswald: FontFamily by lazy {
        FontFamily(
            listOf(FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { w ->
                Font(
                    path = "fonts/Oswald.ttf",
                    assetManager = context.assets,
                    weight = w,
                    variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)),
                )
            },
        )
    }

    private fun latinOnly(weight: FontWeight) = FontFamily(
        Font(
            path = "fonts/manrope-latin.ttf",
            assetManager = context.assets,
            weight = weight,
            variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
        ),
    )

    @RequiresApi(29)
    private fun chained(weight: Int): Typeface {
        fun family(file: String): android.graphics.fonts.FontFamily {
            val font = android.graphics.fonts.Font.Builder(context.assets, "fonts/$file")
                .setWeight(weight)
                .setFontVariationSettings("'wght' $weight")
                .build()
            return android.graphics.fonts.FontFamily.Builder(font).build()
        }
        return Typeface.CustomFallbackBuilder(family("manrope-latin.ttf"))
            .addCustomFallback(family("manrope-latin-ext.ttf"))
            .addCustomFallback(family("manrope-cyrillic.ttf"))
            .addCustomFallback(family("manrope-cyrillic-ext.ttf"))
            .setStyle(android.graphics.fonts.FontStyle(weight, android.graphics.fonts.FontStyle.FONT_SLANT_UPRIGHT))
            .setSystemFallback("sans-serif")
            .build()
    }
}

@Composable
fun rememberFonts(): KatsodiFonts {
    val context = LocalContext.current.applicationContext
    return remember(context) { KatsodiFonts(context) }
}

/** Display style for page heroes: Oswald, uppercase in the composable. */
@Composable
fun displayStyle(phone: Boolean): TextStyle {
    val fonts = rememberFonts()
    return TextStyle(
        fontFamily = fonts.oswald,
        fontWeight = FontWeight.SemiBold,
        fontSize = if (phone) 34.sp else 48.sp,
        lineHeight = 1.05.em,
        letterSpacing = 0.01.em,
    )
}

@Composable
fun katsodiTypography(): Typography {
    val fonts = rememberFonts()
    fun style(weight: FontWeight, size: Int, line: Double = 1.4) = TextStyle(
        fontFamily = fonts.manrope(weight),
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.em,
    )
    return remember(fonts) {
        Typography(
            displayLarge = style(FontWeight.ExtraBold, 44, 1.1),
            displayMedium = style(FontWeight.ExtraBold, 30, 1.15),
            headlineSmall = style(FontWeight.Bold, 22, 1.2),
            titleLarge = style(FontWeight.Bold, 20, 1.25),
            titleMedium = style(FontWeight.SemiBold, 16, 1.3),
            titleSmall = style(FontWeight.SemiBold, 14, 1.3),
            bodyLarge = style(FontWeight.Normal, 15),
            bodyMedium = style(FontWeight.Normal, 14),
            bodySmall = style(FontWeight.Normal, 12),
            labelLarge = style(FontWeight.SemiBold, 14, 1.2),
            labelMedium = style(FontWeight.Medium, 12, 1.2),
            labelSmall = style(FontWeight.Medium, 11, 1.2),
        )
    }
}
