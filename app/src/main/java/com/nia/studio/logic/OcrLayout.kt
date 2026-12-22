package com.nia.studio.logic

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** 인식한 글 한 줄. 왼쪽 위와 오른쪽 위 모서리의 좌표와 글자 높이를 담는다. */
data class OcrLine(val text: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val height: Float) {
    val width get() = hypot(x1 - x0, y1 - y0)
}

/**
 * OCR은 위치가 붙은 조각을 순서 없이 돌려준다. 사진의 기울기를 바로잡고, 같은 높이의 조각을 한 줄로 이어
 * 코드의 들여쓰기와 열 간격을 공백으로 되살린다.
 */
fun layoutOcr(lines: List<OcrLine>): String {
    val usable = lines.filter { it.text.isNotBlank() && it.width > 0 && it.height > 0 }
    if (usable.isEmpty()) return ""
    // 긴 줄일수록 기울기를 정확히 알려 주므로 길이로 가중한 중앙값을 쓴다.
    val angles = usable.map { atan2(it.y1 - it.y0, it.x1 - it.x0) to it.width }.sortedBy { it.first }
    val half = angles.sumOf { it.second.toDouble() } / 2
    var seen = 0.0
    val angle = angles.first { (_, weight) -> seen += weight; seen >= half }.first

    class Piece(val text: String, val left: Float, val middle: Float, val height: Float, val right: Float)

    val pieces = usable.map {
        val left = it.x0 * cos(angle) + it.y0 * sin(angle)
        val top = -it.x0 * sin(angle) + it.y0 * cos(angle)
        Piece(it.text.trim(), left, top + it.height / 2, it.height, left + it.width)
    }.sortedBy { it.middle }

    val rows = mutableListOf<MutableList<Piece>>()
    for (piece in pieces) {
        val row = rows.lastOrNull()
        val base = row?.first()
        if (base != null && abs(piece.middle - base.middle) < minOf(piece.height, base.height) / 2) row += piece else rows += mutableListOf(piece)
    }
    val charWidths = pieces.map { (it.right - it.left) / it.text.length }.sorted()
    val charWidth = charWidths[charWidths.size / 2]
    val margin = pieces.minOf { it.left }
    return rows.joinToString("\n") { row ->
        buildString {
            for (piece in row.sortedBy { it.left }) {
                val column = ((piece.left - margin) / charWidth).roundToInt()
                // 글자 폭이 고르지 않아 자리가 겹쳐도 낱말은 띄운다.
                val gap = if (isEmpty()) column else maxOf(1, column - length)
                append(" ".repeat(gap.coerceIn(0, 120))).append(piece.text)
            }
        }
    }
}
