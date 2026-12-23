package com.nodus.app.logic

/**
 * 모델이 LaTeX로 쓴 수식을 유니코드 글자로 바꾼다. 조판기가 아니라 간단한 식을 읽을 수 있게 하는 변환이고,
 * 모르는 명령은 이름만 남긴다. 코드(`...`)와 달러 표시($5, $rax)는 건드리지 않는다.
 */
fun renderMath(text: String): String {
    if ('\\' !in text && '$' !in text) return text
    // 기기의 정규식 엔진이 감당하지 못하는 글이면 바꾸지 않는다.
    return try {
        replaceMath(text)
    } catch (_: StackOverflowError) {
        text
    } catch (_: RuntimeException) {
        text
    }
}

private fun replaceMath(text: String): String =
    mathSpan.replace(text) { match ->
        val (display, bracket, paren, dollar) = match.destructured
        val tex = display + bracket + paren
        when {
            match.value.length > MAX_MATH -> match.value
            tex.isNotEmpty() -> plainMath(tex)
            dollar.isNotEmpty() && (dollar.length == 1 || dollar.any { it in "\\^_=+" }) -> plainMath(dollar)
            else -> match.value
        }
    }

/** 이보다 긴 식은 겹친 묶음을 푸는 데 오래 걸릴 수 있어 원문을 보여 준다. */
private const val MAX_MATH = 5000

private val mathSpan = Regex(
    """`[^`\n]+`|\$\$([^$]+)\$\$|\\\[((?:[^\\]+|\\[^\[\]]){1,2000}+)\\]|\\\(((?:[^\\]+|\\[^()]){1,2000}+)\\\)|(?<![\w$\\])\$([^\s`$](?:[^$\n`]*[^\s$\\`])?)\$(?![\w$])""",
)

private val wrapper = Regex("""\\(?:text|textbf|textit|texttt|mathrm|mathbf|mathit|mathtt|mathbb|mathcal|operatorname|boxed|overline)\{([^{}]*)\}""")
private val fraction = Regex("""\\[dt]?frac\{([^{}]*)\}\{([^{}]*)\}""")
private val root = Regex("""\\sqrt\{([^{}]*)\}""")
private val script = Regex("""([\^_])(?:\{([^{}]*)\}|(\\?[A-Za-z]+|.))""")
private val environment = Regex("""\\(?:begin|end)\{[^{}]*\}(?:\{[^{}]*\})?""")
private val spacing = Regex("""\\(?:left|right|big|Big|displaystyle|limits)(?![A-Za-z])|\\[,;:! ]""")
private val command = Regex("""\\([A-Za-z]+)""")

private fun plainMath(tex: String): String {
    var s = environment.replace(tex, "").replace("\\\\", "\n")
    s = spacing.replace(s) { if (it.value.length == 2 && it.value != "\\!") " " else "" }
    s = s.replace("\\{", "\uE000").replace("\\}", "\uE001") // 글자로 쓴 중괄호는 묶음 기호와 구분해 둔다.
    // 안쪽 묶음부터 푼다. 바뀌는 것이 없으면 멈춘다.
    while (true) {
        val before = s
        s = wrapper.replace(s) { it.groupValues[1] }
        s = script.replace(s) { m ->
            // ^\circ 처럼 명령 하나가 올 수도 있고, ^ab는 첫 글자만 위로 간다.
            val single = m.groupValues[3]
            val body = m.groupValues[2] + if (single.startsWith("\\")) single else single.take(1)
            scripted(m.groupValues[1] == "^", command.replace(body, ::symbol)) + if (single.startsWith("\\")) "" else single.drop(1)
        }
        s = fraction.replace(s) { grouped(it.groupValues[1]) + "/" + grouped(it.groupValues[2]) }
        s = root.replace(s) { "√" + grouped(it.groupValues[1]) }
        if (s == before) break
    }
    s = command.replace(s, ::symbol).replace('\uE002', '^').replace('\uE003', '_')
    s = Regex("""\\([%$#&_])""").replace(s) { it.groupValues[1] }.replace("&", " ")
    s = s.replace("{", "").replace("}", "").replace('\uE000', '{').replace('\uE001', '}')
    return s.lines().map { it.trim().replace(Regex(" {2,}"), " ") }.filter { it.isNotEmpty() }.joinToString("\n")
}

private fun grouped(text: String) = text.trim().let { if (it.length <= 1 || it.all { c -> c.isLetterOrDigit() }) it else "($it)" }

private fun symbol(match: MatchResult) = symbols[match.groupValues[1]] ?: match.groupValues[1]

/** 유니코드 글자가 없으면 ^(ab)처럼 쓴다. 되풀이할 때 다시 첨자로 읽히지 않도록 기호를 임시 글자로 바꿔 둔다. */
private fun scripted(up: Boolean, text: String): String {
    val mark = if (up) '\uE002' else '\uE003'
    val from = if (up) "0123456789+-=()n i".replace(" ", "") else "0123456789+-=()aeioxhklmnpst"
    val to = if (up) "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿⁱ" else "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑᵢₒₓₕₖₗₘₙₚₛₜ"
    return when {
        text == "°" -> text
        text.isNotEmpty() && text.all { it in from } -> text.map { to[from.indexOf(it)] }.joinToString("")
        text.length == 1 -> "$mark$text"
        else -> "$mark($text)"
    }
}

private val symbols = mapOf(
    "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "mp" to "∓", "ast" to "∗", "star" to "⋆",
    "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "ne" to "≠", "neq" to "≠", "approx" to "≈", "equiv" to "≡",
    "sim" to "∼", "propto" to "∝", "ll" to "≪", "gg" to "≫", "infty" to "∞", "partial" to "∂", "nabla" to "∇",
    "sum" to "∑", "prod" to "∏", "int" to "∫", "in" to "∈", "notin" to "∉", "subset" to "⊂", "subseteq" to "⊆",
    "cup" to "∪", "cap" to "∩", "emptyset" to "∅", "forall" to "∀", "exists" to "∃", "neg" to "¬", "land" to "∧",
    "lor" to "∨", "wedge" to "∧", "vee" to "∨", "oplus" to "⊕", "otimes" to "⊗", "to" to "→", "rightarrow" to "→",
    "leftarrow" to "←", "Rightarrow" to "⇒", "Leftarrow" to "⇐", "leftrightarrow" to "↔", "Leftrightarrow" to "⇔",
    "implies" to "⇒", "iff" to "⇔", "mapsto" to "↦", "ldots" to "…", "cdots" to "⋯", "dots" to "…", "vdots" to "⋮",
    "lfloor" to "⌊", "rfloor" to "⌋", "lceil" to "⌈", "rceil" to "⌉", "langle" to "⟨", "rangle" to "⟩", "mid" to "∣",
    "circ" to "°", "quad" to "  ", "qquad" to "    ", "bmod" to "mod", "pmod" to "mod ",
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ε", "varepsilon" to "ε", "zeta" to "ζ",
    "eta" to "η", "theta" to "θ", "iota" to "ι", "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
    "pi" to "π", "rho" to "ρ", "sigma" to "σ", "tau" to "τ", "phi" to "φ", "varphi" to "φ", "chi" to "χ", "psi" to "ψ",
    "omega" to "ω", "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Pi" to "Π", "Sigma" to "Σ",
    "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
)
