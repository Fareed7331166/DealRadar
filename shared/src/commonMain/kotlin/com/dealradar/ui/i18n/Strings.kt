package com.dealradar.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import com.dealradar.domain.model.AppLanguage

/**
 * Gettext-style localisation: the English text IS the key, so screens read naturally and a missing translation falls
 * back to English instead of showing a blank or a key. `{name}` placeholders are filled by [tr].
 *
 * The Urdu table ([UrduStrings]) is a first pass written to make the RTL layout and the language switch real. It has
 * NOT been reviewed by a native speaker: have it reviewed (and extended) before launch.
 */
val LocalLang = staticCompositionLocalOf { AppLanguage.English }

fun translate(lang: AppLanguage, text: String, args: Array<out Pair<String, Any?>>): String {
    var out = if (lang == AppLanguage.Urdu) UrduStrings[text] ?: text else text
    for ((k, v) in args) out = out.replace("{$k}", v.toString())
    return out
}

@Composable
fun tr(text: String, vararg args: Pair<String, Any?>): String = translate(LocalLang.current, text, args)

/** Applies the app language: the layout direction flips for Urdu. */
@Composable
fun LanguageProvider(lang: AppLanguage, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalLang provides lang,
        LocalLayoutDirection provides if (lang.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content,
    )
}
