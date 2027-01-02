package app.harbor.android.data.theme

/** The backgrounds themes carry: one or more CSS gradients, the first on top. */
sealed interface CssGradient {
    /** Colour stops from 0 to 1. */
    val stops: List<Pair<Float, Int>>

    /** [angle] in CSS degrees: 0 goes up, 90 to the right. */
    data class Linear(val angle: Float, override val stops: List<Pair<Float, Int>>) : CssGradient

    /** Centre and radii as parts of the area's width and height; no radii means "to the farthest corner". */
    data class Radial(val x: Float, val y: Float, val rx: Float?, val ry: Float?, val circle: Boolean, override val stops: List<Pair<Float, Int>>) : CssGradient

    companion object {
        fun isGradient(css: String): Boolean = Regex("^(repeating-)?(linear|radial|conic)-gradient", RegexOption.IGNORE_CASE).containsMatchIn(css.trim())

        fun parse(css: String): List<CssGradient> = split(css).mapNotNull(::layer)

        private fun layer(css: String): CssGradient? {
            val open = css.indexOf('(')
            if (open < 0 || !css.trim().endsWith(")")) return null
            val kind = css.substring(0, open).trim().lowercase()
            val args = split(css.trim().substringAfter('(').dropLast(1))
            if (args.isEmpty()) return null
            val first = args.first().lowercase()
            // A first argument that isn't a colour stop is the direction or shape.
            val lead = stop(args.first()) == null
            val stops = stops(if (lead) args.drop(1) else args)
            if (stops.size < 2) return null
            return when (kind) {
                "linear-gradient" -> Linear(if (lead) angle(first) else 180f, stops)
                "radial-gradient" -> radial(if (lead) first else "", stops)
                else -> null
            }
        }

        private fun angle(s: String): Float = when {
            s.endsWith("deg") -> s.removeSuffix("deg").trim().toFloatOrNull() ?: 180f
            s.endsWith("turn") -> (s.removeSuffix("turn").trim().toFloatOrNull() ?: 0.5f) * 360
            s.startsWith("to ") -> {
                val up = "top" in s; val down = "bottom" in s; val left = "left" in s; val right = "right" in s
                when {
                    up && right -> 45f; down && right -> 135f; down && left -> 225f; up && left -> 315f
                    up -> 0f; right -> 90f; left -> 270f; else -> 180f
                }
            }
            else -> 180f
        }

        private fun radial(s: String, stops: List<Pair<Float, Int>>): Radial {
            val shape = s.substringBefore("at ").trim()
            val at = s.substringAfter("at ", "").trim().split(' ').filter { it.isNotEmpty() }
            fun place(word: String?): Float = when (word) {
                "left", "top" -> 0f
                "right", "bottom" -> 1f
                else -> percent(word) ?: 0.5f
            }
            val flipped = at.firstOrNull() in setOf("top", "bottom") || at.getOrNull(1) in setOf("left", "right")
            val sizes = shape.split(' ').mapNotNull(::percent)
            return Radial(
                place(at.getOrNull(if (flipped) 1 else 0)), place(at.getOrNull(if (flipped) 0 else 1)),
                sizes.getOrNull(0), sizes.getOrNull(1) ?: sizes.getOrNull(0), "circle" in shape, stops,
            )
        }

        private fun percent(s: String?): Float? = s?.takeIf { it.endsWith("%") }?.dropLast(1)?.toFloatOrNull()?.div(100)

        private fun stop(s: String): Pair<Int, List<Float>>? {
            val text = s.trim()
            val end = if ('(' in text) text.lastIndexOf(')') + 1 else text.indexOf(' ').let { if (it < 0) text.length else it }
            val color = CssColor.parse(text.substring(0, end)) ?: return null
            return color to text.substring(end).trim().split(' ').mapNotNull { if (it == "0") 0f else percent(it) }
        }

        /** Stops without a place share the room between their neighbours, as CSS has it. */
        private fun stops(args: List<String>): List<Pair<Float, Int>> {
            val raw = args.mapNotNull(::stop).flatMap { (c, at) -> if (at.isEmpty()) listOf<Pair<Float?, Int>>(null to c) else at.map { it to c } }
            if (raw.size < 2) return emptyList()
            val at = raw.map { it.first }.toMutableList()
            if (at.first() == null) at[0] = 0f
            if (at.last() == null) at[at.lastIndex] = 1f
            var i = 0
            while (i < at.size) {
                if (at[i] == null) {
                    val end = (i until at.size).first { at[it] != null }
                    val from = at[i - 1]!!
                    val step = (at[end]!! - from) / (end - i + 1)
                    for (k in i until end) at[k] = from + step * (k - i + 1)
                    i = end
                }
                i++
            }
            var floor = 0f
            return at.mapIndexed { k, v -> v!!.coerceIn(floor.coerceAtMost(1f), 1f).also { floor = it } to raw[k].second }
        }

        /** At the commas that aren't inside brackets. */
        private fun split(css: String): List<String> {
            val out = mutableListOf<String>()
            var depth = 0
            var from = 0
            css.forEachIndexed { i, c ->
                when (c) {
                    '(' -> depth++
                    ')' -> depth--
                    ',' -> if (depth == 0) { out += css.substring(from, i).trim(); from = i + 1 }
                }
            }
            out += css.substring(from).trim()
            return out.filter { it.isNotEmpty() }
        }
    }
}
