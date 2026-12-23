package com.app.dialclock

import android.content.res.AssetManager
import android.graphics.Typeface

/**
 * Five genuinely distinct fonts bundled with the app (v3.9.4), replacing
 * the four Sans weight-variants the user rejected ("one font in four
 * looks, not four fonts"). All five are SIL Open Font License faces from
 * Google Fonts, shipped under app/src/main/assets/fonts/:
 *
 *   Bebas    — tall condensed display (static, one weight)
 *   Pacifico — flowing script (static, one weight)
 *   Orbitron — futuristic squared (variable wght 400..900)
 *   Playfair — elegant high-contrast serif (variable wght 400..900)
 *   Quicksand — soft rounded geometric (variable wght 300..700)
 *
 * v3.16 adds nine more, in the same WidgetVerse-style groups the Studio
 * picker shows (Clean / Bold & display / Serif / Handwritten /
 * Mono & retro). All are SIL OFL faces from Google Fonts:
 *
 *   Outfit, Lexend, Sora — clean geometric sans (variable)
 *   Anton — heavy condensed poster (static); Oswald — tall condensed (variable)
 *   Lora — readable text serif (variable)
 *   Caveat — casual handwriting (variable)
 *   JetBrains Mono — clean monospace (variable); VT323 — pixel terminal (static)
 *
 * A bundled font is stored in the prefs exactly like a system family,
 * under the key "bundled:<name>" (e.g. "bundled:bebas"), so a saved dial
 * keeps working and the Studio picker just offers the key. The renderer
 * is static and takes no Context, so the faces are loaded once into a
 * static cache by whichever entry point runs first — MainActivity,
 * DialWidgetProvider, SecondTickService — and every later render reuses
 * them. A key requested before init (or a file that failed to load)
 * resolves to null and the caller falls back to a system family: a
 * bundled font can never crash a render.
 *
 * Weight: Typeface.create(base, weight, italic) (API 28+) applies the
 * wght axis of a variable font for real. Static faces (Bebas, Pacifico)
 * have only one weight, so the slider leaves them unchanged — they render
 * at their own weight. Below API 28 the weight collapses to BOLD/NORMAL,
 * which for a single-weight face is the same face either way.
 */
object BundledFonts {

    const val PREFIX = "bundled:"

    /** Stored key -> asset path. */
    val FONTS: Map<String, String> = mapOf(
        "bundled:bebas" to "fonts/bebas.ttf",
        "bundled:pacifico" to "fonts/pacifico.ttf",
        "bundled:orbitron" to "fonts/orbitron.ttf",
        "bundled:playfair" to "fonts/playfair.ttf",
        "bundled:quicksand" to "fonts/quicksand.ttf",
        "bundled:outfit" to "fonts/outfit.ttf",
        "bundled:lexend" to "fonts/lexend.ttf",
        "bundled:sora" to "fonts/sora.ttf",
        "bundled:anton" to "fonts/anton.ttf",
        "bundled:oswald" to "fonts/oswald.ttf",
        "bundled:lora" to "fonts/lora.ttf",
        "bundled:caveat" to "fonts/caveat.ttf",
        "bundled:jetbrainsmono" to "fonts/jetbrainsmono.ttf",
        "bundled:vt323" to "fonts/vt323.ttf"
    )

    /** Keys whose file is a variable font (wght axis): the weight slider
     * moves them for real. The other two are static single-weight faces. */
    val VARIABLE: Set<String> = setOf(
        "bundled:orbitron", "bundled:playfair", "bundled:quicksand",
        "bundled:outfit", "bundled:lexend", "bundled:sora", "bundled:oswald",
        "bundled:lora", "bundled:caveat", "bundled:jetbrainsmono"
    )

    /** Picker group -> (label, stored key). The Studio renders one
     * section per group, in this order. */
    val GROUPS: List<Pair<String, List<Pair<String, String>>>> = listOf(
        "Clean" to listOf(
            "Quicksand" to "bundled:quicksand",
            "Outfit" to "bundled:outfit",
            "Lexend" to "bundled:lexend",
            "Sora" to "bundled:sora"
        ),
        "Bold & display" to listOf(
            "Bebas" to "bundled:bebas",
            "Orbitron" to "bundled:orbitron",
            "Anton" to "bundled:anton",
            "Oswald" to "bundled:oswald"
        ),
        "Serif" to listOf(
            "Playfair" to "bundled:playfair",
            "Lora" to "bundled:lora"
        ),
        "Handwritten" to listOf(
            "Pacifico" to "bundled:pacifico",
            "Caveat" to "bundled:caveat"
        ),
        "Mono & retro" to listOf(
            "JetBrains Mono" to "bundled:jetbrainsmono",
            "VT323" to "bundled:vt323"
        )
    )

    @Volatile
    private var cache: Map<String, Typeface>? = null

    fun isBundled(family: String?): Boolean =
        family != null && family.startsWith(PREFIX)

    /** Load every bundled face once. Idempotent and thread-safe; a face
     * that fails to load is simply absent from the cache. */
    fun init(assets: AssetManager) {
        if (cache != null) return
        synchronized(this) {
            if (cache != null) return
            val loaded = mutableMapOf<String, Typeface>()
            for ((key, path) in FONTS) {
                try {
                    loaded[key] = Typeface.createFromAsset(assets, path)
                } catch (_: Exception) {
                    // Absent from the cache: callers fall back gracefully.
                }
            }
            cache = loaded
        }
    }

    /** The cached face for a stored key, or null if it is not a bundled
     * key, init has not run yet, or the file failed to load. */
    fun typeface(family: String?): Typeface? {
        if (!isBundled(family)) return null
        return cache?.get(family)
    }
}
