"""Writes Logos.kt (service name -> logo drawable) from render-logos.tsx's index.json."""
import json, sys
idx = json.load(open(sys.argv[1]))
lines = ",\n".join(f'        "{k}" to R.drawable.{v}' for k, v in idx.items())
open(sys.argv[2], "w").write(f'''package com.outagemap.app

/**
 * Each service's logo, converted from web/components/icons to vector drawables
 * (res/drawable/logo_*.xml) by scripts/logos/convert.sh. Keyed by the service name in assets/services.json.
 */
object Logos {{
    private val BY_NAME: Map<String, Int> = mapOf(
{lines}
    )

    /** Logos whose dark fills disappear on the dark theme's background (INVERT_IN_DARK in primitives.tsx). */
    val INVERT_IN_DARK = setOf("Notion", "Sentry")

    fun of(name: String): Int = BY_NAME[name] ?: 0
}}
''')
print(f"Logos.kt: {len(idx)} logos")
