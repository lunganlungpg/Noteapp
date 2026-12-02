package com.lungan.noteapp.core

import android.content.Context
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.res.ResourcesCompat

/**
 * Catalog of handwritten fonts. Entries with a `resourceFileName` are looked
 * up at runtime via `Resources.getIdentifier` so the app compiles whether or
 * not the user has run `tools/setup_assets.sh` to fetch the TTFs.
 *
 * If a font file is present in `res/font/`, it's loaded via ResourcesCompat.
 * Otherwise we fall back to the platform `Cursive` family.
 */
object FontCatalog {

    data class FontEntry(
        val key: String,
        val displayName: String,
        /** null = use the platform Cursive family; otherwise the res/font/ file name (no .ttf). */
        val resourceFileName: String?
    )

    val ALL: List<FontEntry> = listOf(
        FontEntry("cursive", "Cursive (system)", null),
        FontEntry("caveat", "Caveat", "caveat_regular"),
        FontEntry("kalam", "Kalam", "kalam_regular"),
        FontEntry("patrick_hand", "Patrick Hand", "patrickhand_regular"),
        FontEntry("serif", "Serif", null),  // built-in serif for contrast
        FontEntry("sans_serif", "Sans Serif", null)
    )

    /** Returns the display names of fonts that are actually available on this device. */
    fun availableEntries(context: Context): List<FontEntry> =
        ALL.filter { entry ->
            entry.resourceFileName == null ||
                context.resources.getIdentifier(entry.resourceFileName, "font", context.packageName) != 0
        }

    /**
     * Resolve a font key to a Compose FontFamily. Falls back to Cursive if the
     * requested font isn't installed.
     */
    fun resolve(context: Context, key: String): FontFamily {
        val entry = ALL.firstOrNull { it.key == key } ?: return FontFamily.Cursive
        val fileName = entry.resourceFileName ?: return when (entry.key) {
            "serif" -> FontFamily.Serif
            "sans_serif" -> FontFamily.SansSerif
            else -> FontFamily.Cursive
        }
        val id = context.resources.getIdentifier(fileName, "font", context.packageName)
        if (id == 0) return FontFamily.Cursive
        return runCatching {
            val typeface = ResourcesCompat.getFont(context, id)
                ?: return FontFamily.Cursive
            FontFamily(Font(typeface))
        }.getOrDefault(FontFamily.Cursive)
    }
}
