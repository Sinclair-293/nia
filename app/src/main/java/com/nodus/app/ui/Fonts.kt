package com.nodus.app.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.FontStyle as PlatformFontStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.nodus.app.R

/** 화면의 글과 한글 */
val Pretendard = FontFamily(
    Font(R.font.pretendard_regular),
    Font(R.font.pretendard_medium, FontWeight.Medium),
    Font(R.font.pretendard_semibold, FontWeight.SemiBold),
)

/**
 * 코드와 숫자. != 나 -> 를 한 글자로 합쳐 그리지 않는 JetBrains Mono NL이다.
 * 이 글꼴에 없는 한글은 시스템 글꼴 대신 Pretendard로 그린다.
 */
val JetBrainsMono = FontFamily(
    MonoFont(R.font.jetbrains_mono_regular, R.font.pretendard_regular, FontWeight.Normal),
    MonoFont(R.font.jetbrains_mono_medium, R.font.pretendard_medium, FontWeight.Medium),
    MonoFont(R.font.jetbrains_mono_bold, R.font.pretendard_semibold, FontWeight.Bold),
    MonoFont(R.font.jetbrains_mono_italic, R.font.pretendard_regular, FontWeight.Normal, FontStyle.Italic),
)

private class MonoFont(
    val mono: Int,
    val hangul: Int,
    override val weight: FontWeight,
    override val style: FontStyle = FontStyle.Normal,
) : AndroidFont(FontLoadingStrategy.Blocking, MonoLoader, FontVariation.Settings())

private object MonoLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface? {
        if (font !is MonoFont) return null
        fun family(id: Int) = android.graphics.fonts.FontFamily.Builder(
            android.graphics.fonts.Font.Builder(context.resources, id).build(),
        ).build()
        val slant = if (font.style == FontStyle.Italic) PlatformFontStyle.FONT_SLANT_ITALIC else PlatformFontStyle.FONT_SLANT_UPRIGHT
        return Typeface.CustomFallbackBuilder(family(font.mono))
            .addCustomFallback(family(font.hangul))
            .setSystemFallback("sans-serif")
            .setStyle(PlatformFontStyle(font.weight.weight, slant))
            .build()
    }

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface? = loadBlocking(context, font)
}
