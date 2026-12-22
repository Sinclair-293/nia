package com.nodus.app.logic

/** 주소 뒤에 오는 기계어. objdump는 x86을 1바이트씩, ARM을 2바이트나 4바이트씩 묶어 적는다. */
private val MACHINE_CODE = Regex(
    """^([ \t]*[0-9a-f]+:)[ \t]+(?!d[bdq][ \t]+0x)(?:[0-9a-f]{2}(?: [0-9a-f]{2})*|[0-9a-f]{4}(?: [0-9a-f]{4})?|[0-9a-f]{8})(?:[ \t]+(?=\S)|[ \t]*$)""",
)

/** 코드의 한 줄. number는 원래 코드에서의 줄 번호다. */
data class CodeLine(val number: Int, val text: String)

fun hasMachineCode(code: String): Boolean = code.lineSequence().any { line ->
    MACHINE_CODE.find(line)?.let { it.range.last + 1 < line.length } == true
}

fun codeLines(code: String, hideMachineCode: Boolean): List<CodeLine> {
    val lines = code.split("\n").mapIndexed { index, line -> CodeLine(index + 1, line) }
    if (!hideMachineCode) return lines
    return lines.mapNotNull { line ->
        val match = MACHINE_CODE.find(line.text)
        when {
            match == null -> line
            // 긴 명령어의 기계어만 이어지는 줄은 통째로 뺀다.
            match.range.last + 1 >= line.text.trimEnd('\r').length -> null
            else -> line.copy(text = match.groupValues[1] + "  " + line.text.substring(match.range.last + 1))
        }
    }
}
