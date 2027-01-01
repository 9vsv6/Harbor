package app.harbor.android.data.theme

/** Harbor's own looks (theme.ts THEME_PRESETS), then its featured ones (FEATURED_CUSTOM_THEMES and TEMPLATE_THEMES). */
object ThemePresets {
    private fun preview(name: String) = "file:///android_asset/themes/$name.webp"

    val own: List<HarborTheme> = listOf(
        HarborTheme(
            "cool-grey", "Harbor default", "Harbor's first look. Cool grey with a warm accent.", listOf("#2c2e36", "#3a3d47", "#dcdde4"),
            ThemeTokens("oklch(0.18 0.004 260)", "oklch(0.22 0.004 260)", "oklch(0.27 0.004 260)", "oklch(0.32 0.004 260)", "oklch(0.97 0.003 260)", "oklch(0.72 0.003 260)", "oklch(0.50 0.003 260)", "oklch(0.36 0.004 260 / 0.55)", "oklch(0.36 0.004 260 / 0.25)", "oklch(0.78 0.13 60)", "oklch(0.78 0.13 60 / 0.18)", "oklch(0.55 0.18 25)"),
            preview = preview("harbor-classic"),
        ),
        HarborTheme(
            "harbor", "Harbor Void", "Near black, with clear type.", listOf("#060607", "#141416", "#ececf0"),
            ThemeTokens("#060607", "#0d0d0f", "#141416", "#1c1c1f", "#f3f3f5", "#b4b4ba", "#7c7c84", "#ffffff22", "#ffffff10", "#ececf0", "#ececf026", "#ff6b6b"),
            fontPair = "inter-tight",
            preview = preview("harbor"),
        ),
        HarborTheme(
            "nord", "Nord", "Cool grey-blue. Arctic and crisp.", listOf("#2e3440", "#434c5e", "#88c0d0"),
            ThemeTokens("#2e3440", "#353a47", "#3b4252", "#434c5e", "#eceff4", "#d8dee9", "#8b95a4", "#4c566a8c", "#4c566a40", "#88c0d0", "#88c0d02e", "#bf616a"),
            preview = preview("nord"),
        ),
        HarborTheme(
            "stremio", "Stremio", "Purple accent on an indigo background.", listOf("#0c0b11", "#1a173e", "#7b5bf5"),
            ThemeTokens("#0c0b11", "#181434", "#1f1b3f", "#2a2358", "rgba(255,255,255,0.9)", "rgba(255,255,255,0.6)", "rgba(255,255,255,0.35)", "rgba(255,255,255,0.14)", "rgba(255,255,255,0.06)", "#7b5bf5", "rgba(123,91,245,0.18)", "#dc2626"),
            background = "linear-gradient(41deg, #0c0b11 0%, #1a173e 100%)", backgroundDim = 0f,
            fontPair = "plus-jakarta",
            preview = preview("stremio"),
        ),
        HarborTheme(
            "tokyo-night", "Royal", "Deep navy with a warm orange accent.", listOf("#0c1118", "#1c2230", "#f08032"),
            ThemeTokens("#0c1118", "#141a24", "#1c2230", "#262d3d", "#f5f6fa", "#b8bcca", "#6d7384", "#2e3647a0", "#2e36474d", "#f08032", "#f080322e", "#ef5a5a"),
            preview = preview("royal"),
        ),
        HarborTheme(
            "dracula", "Dracula", "Violet on graphite, bold accents. Easy on the eyes.", listOf("#282a36", "#44475a", "#bd93f9"),
            ThemeTokens("#282a36", "#21222c", "#44475a", "#565969", "#f8f8f2", "#d6d6d0", "#6272a4", "#6272a48c", "#6272a440", "#bd93f9", "#bd93f92e", "#ff5555"),
            preview = preview("dracula"),
        ),
        HarborTheme(
            "forest", "Forest", "Quiet, muted greens.", listOf("#1a221d", "#26312a", "#dde7df"),
            ThemeTokens("oklch(0.18 0.018 145)", "oklch(0.22 0.020 145)", "oklch(0.26 0.024 145)", "oklch(0.31 0.026 145)", "oklch(0.97 0.012 140)", "oklch(0.74 0.020 140)", "oklch(0.52 0.022 140)", "oklch(0.38 0.028 145 / 0.55)", "oklch(0.38 0.028 145 / 0.25)", "oklch(0.80 0.15 145)", "oklch(0.80 0.15 145 / 0.18)", "oklch(0.58 0.20 25)"),
            preview = preview("forest"),
        ),
        HarborTheme(
            "noir", "Noir", "Pure black. Clean.", listOf("#000000", "#0a0a0a", "#ffffff"),
            ThemeTokens("#000000", "#070707", "#0e0e0e", "#1a1a1a", "#f5f5f5", "#9a9a9a", "#555555", "rgba(255,255,255,0.08)", "rgba(255,255,255,0.03)", "#ffffff", "rgba(255,255,255,0.10)", "#b94545"),
            fontPair = "general-sans",
            preview = preview("noir"),
        ),
        HarborTheme(
            HarborTheme.GLASS_ID, "Liquid Glass", "Clear panels that bend and blur what is behind them.", listOf("#0b1020", "#31508f", "#eef4ff"),
            ThemeTokens("#0a0e1a", "#141a2b", "#1c2438", "#29334c", "#f5f8ff", "#c3cde2", "#93a0ba", "rgba(255,255,255,0.20)", "rgba(255,255,255,0.10)", "#8cc8ff", "rgba(140,200,255,0.18)", "#ff7b86"),
            background = "radial-gradient(ellipse 80% 55% at 12% 4%, #2b5fae 0%, transparent 70%), radial-gradient(ellipse 75% 50% at 96% 38%, #5b3a9c 0%, transparent 70%), radial-gradient(ellipse 90% 50% at 30% 102%, #12707c 0%, transparent 70%), linear-gradient(180deg, #0d1428 0%, #0a0e1a 100%)", backgroundDim = 0f,
            preview = preview("liquid-glass"),
        ),
    )

    val featured: List<HarborTheme> = listOf(
        HarborTheme(
            "kawaii", "Kawaii", "Pink gingham over cream. Sweet and soft.", listOf("#fdefe0", "#fbd8e2", "#f090ae"),
            ThemeTokens("#fdefe0", "#ffffff", "#ffffff", "#fdeef3", "#7d5c4e", "#a5867a", "#c3a89c", "rgba(240,144,174,0.45)", "rgba(240,144,174,0.22)", "#f090ae", "rgba(240,144,174,0.20)", "#e2607a"),
            preview = preview("kawaii"),
        ),
        HarborTheme(
            "aurora", "Aurora", "Glass over a blue sky.", listOf("#0c1a3a", "#1f4ea8", "#7cd6ff"),
            ThemeTokens("#06112a", "rgba(255,255,255,0.04)", "rgba(255,255,255,0.07)", "rgba(255,255,255,0.11)", "#f4f9ff", "#c7d8ee", "#7d96bd", "rgba(255,255,255,0.18)", "rgba(255,255,255,0.08)", "#7cd6ff", "rgba(124,214,255,0.18)", "#ff7393"),
            background = "radial-gradient(ellipse 90% 70% at 20% 0%, #2e7fd6 0%, #14397f 30%, #0a1c4e 60%, #050d28 100%), radial-gradient(ellipse 70% 60% at 80% 100%, #5e36b8 0%, transparent 60%)", backgroundDim = 0f,
            preview = preview("aurora"),
        ),
        HarborTheme(
            "minui", "MinUI", "Light and crisp.", listOf("#f7f7f8", "#ffffff", "#0d7c66"),
            ThemeTokens("#f6f6f7", "#ffffff", "#ffffff", "#f1f1f2", "#0a0a0c", "#3f3f46", "#71717a", "rgba(15,15,18,0.12)", "rgba(15,15,18,0.06)", "#0d7c66", "rgba(13,124,102,0.12)", "#b91c1c"),
            background = "radial-gradient(ellipse 120% 70% at 50% -10%, #ffffff 0%, #f4f4f6 45%, #ececef 100%)", backgroundDim = 0f,
            fontPair = "general-sans",
            preview = preview("minui"),
        ),
        HarborTheme(
            "minui-dark", "MinUI Dark", "MinUI after dark, in deep charcoal.", listOf("#101014", "#1a1a20", "#14b8a6"),
            ThemeTokens("#101014", "#17171c", "#1e1e25", "#26262e", "#f4f4f5", "#a1a1aa", "#63636b", "rgba(255,255,255,0.12)", "rgba(255,255,255,0.06)", "#14b8a6", "rgba(20,184,166,0.16)", "#e87474"),
            background = "radial-gradient(ellipse 120% 70% at 50% -10%, #1c1c22 0%, #131316 45%, #0c0c0f 100%)", backgroundDim = 0f,
            fontPair = "general-sans",
            preview = preview("minui-dark"),
        ),
        HarborTheme(
            "velvet", "Velvet", "Eggplant + champagne gold + serif. Old theatre, late night.", listOf("#1a0f1f", "#3a1f44", "#d4b562"),
            ThemeTokens("#160c1b", "#1f1226", "#2b1934", "#382242", "#f6efe3", "#c4b6a2", "#7a6c64", "rgba(212,181,98,0.18)", "rgba(212,181,98,0.08)", "#d4b562", "rgba(212,181,98,0.16)", "#e87474"),
            background = "radial-gradient(ellipse 100% 70% at 50% 0%, #3a1f44 0%, #1f1226 40%, #0c0610 100%)", backgroundDim = 0f,
            fontPair = "sentient-switzer",
            preview = preview("velvet"),
        ),
    )

    private val byId = (own + featured).associateBy { it.id }
    val default: HarborTheme = own.first()

    fun find(id: String): HarborTheme? = byId[id]
}
