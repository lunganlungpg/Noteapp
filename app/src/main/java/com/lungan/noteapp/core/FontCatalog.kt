package com.lungan.noteapp.core

import android.content.Context
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily

/**
 * Catalog of handwritten and calligraphy fonts used to display recognised
 * handwriting. Entries with a `resourceFileName` are looked up at runtime via
 * `Resources.getIdentifier`, so the app still compiles if a TTF is missing
 * from `res/font/`; missing fonts fall back to the platform `Cursive` family.
 *
 * Calligraphy fonts are SIL OFL 1.1 licensed (see `third_party/fonts/`).
 * Glyphs a font lacks (e.g. √ or π in Dancing Script) fall back to the system
 * font automatically, so maths never renders as tofu boxes.
 */
object FontCatalog {

    enum class Category(val label: String) {
        CALLIGRAPHY("Calligraphy"),
        HANDWRITTEN("Handwritten"),
        PLAIN("Plain")
    }

    data class FontEntry(
        val key: String,
        val displayName: String,
        /** null = a platform family; otherwise the res/font/ file name (no .ttf). */
        val resourceFileName: String?,
        val category: Category
    )

    /** Default for new installs: a calligraphy script that stays readable for digits and operators. */
    const val DEFAULT_KEY = "dancing_script"

    val ALL: List<FontEntry> = listOf(
        // Calligraphy (formal scripts)
        FontEntry("dancing_script", "Dancing Script", "dancingscript_regular", Category.CALLIGRAPHY),
        FontEntry("great_vibes", "Great Vibes", "greatvibes_regular", Category.CALLIGRAPHY),
        FontEntry("alex_brush", "Alex Brush", "alexbrush_regular", Category.CALLIGRAPHY),
        FontEntry("allura", "Allura", "allura_regular", Category.CALLIGRAPHY),
        FontEntry("parisienne", "Parisienne", "parisienne_regular", Category.CALLIGRAPHY),
        FontEntry("pinyon_script", "Pinyon Script", "pinyonscript_regular", Category.CALLIGRAPHY),
        // Casual handwriting
        FontEntry("caveat", "Caveat", "caveat_regular", Category.HANDWRITTEN),
        FontEntry("kalam", "Kalam", "kalam_regular", Category.HANDWRITTEN),
        FontEntry("patrick_hand", "Patrick Hand", "patrickhand_regular", Category.HANDWRITTEN),
        FontEntry("cursive", "Cursive (system)", null, Category.HANDWRITTEN),
        // Plain, for maximum legibility
        FontEntry("serif", "Serif", null, Category.PLAIN),
        FontEntry("sans_serif", "Sans Serif", null, Category.PLAIN)
    )

    private fun resId(context: Context, fileName: String): Int =
        context.resources.getIdentifier(fileName, "font", context.packageName)

    /** Fonts that are actually available in this build. */
    fun availableEntries(context: Context): List<FontEntry> =
        ALL.filter { it.resourceFileName == null || resId(context, it.resourceFileName) != 0 }

    /** Resolve a font key to a Compose FontFamily, falling back to Cursive. */
    fun resolve(context: Context, key: String): FontFamily {
        val entry = ALL.firstOrNull { it.key == key } ?: return FontFamily.Cursive
        val fileName = entry.resourceFileName ?: return when (entry.key) {
            "serif" -> FontFamily.Serif
            "sans_serif" -> FontFamily.SansSerif
            else -> FontFamily.Cursive
        }
        val id = resId(context, fileName)
        if (id == 0) return FontFamily.Cursive
        return runCatching { FontFamily(Font(id)) }.getOrDefault(FontFamily.Cursive)
    }
}
