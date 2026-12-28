package com.nodus.app.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.pow
import kotlin.math.sqrt

/*
 * 화면의 비율은 모두 황금비(1:1.618)에서 나온다. 화면 코드에는 숫자를 직접 적지 않고 여기 이름을 쓴다.
 *
 * 예외는 셋이다.
 * - 누르는 영역은 안드로이드 접근성 권고인 48dp를 지킨다.
 * - 선 두께는 1dp다.
 * - 화면 모양을 가르는 폭(600, 840dp)은 안드로이드의 창 크기 구분을 따른다.
 */

/** 황금비 */
const val PHI = 1.618034f

/** 황금비로 나눈 긴 쪽(0.618)과 짧은 쪽(0.382) */
const val LONG = 1 / PHI
const val SHORT = 1 - LONG

/** 0.854. 거의 다 차지하되 가장자리를 남길 때 쓴다. */
const val MOST = 1 - SHORT * SHORT

private fun phi(power: Float) = PHI.pow(power)

/** 여백과 간격. 이웃한 값의 비가 황금비에 가까운 피보나치 수다. */
object Space {
    val xxs = 2.dp
    val xs = 3.dp

    /** 한 묶음 안에서 붙어 있는 줄 사이 */
    val s = 5.dp

    /** 나란히 놓인 버튼과 칩 사이, 목록 한 줄의 위아래 */
    val m = 8.dp

    /** 화면 가장자리와 카드 사이, 카드 안의 항목 사이 */
    val l = 13.dp

    /** 카드 안쪽 여백, 카드 묶음 사이 */
    val xl = 21.dp
    val xxl = 34.dp

    /** 제목 줄의 높이 */
    val bar = 55.dp
}

/** 글자 크기. 네 단계 올라가면 1.618배가 된다. */
object TextSize {
    private fun step(n: Int): TextUnit = (13 * phi(n / 4f)).sp

    /** 아이콘에 겹치는 표시. 9.1sp */
    val badge = step(-3)

    /** 부가 정보와 설명. 11.5sp */
    val small = step(-1)

    /** 병렬 작업 카드와 목록의 글. 13sp */
    val body = step(0)

    /** 대화 본문과 설정 항목. 14.7sp */
    val lead = step(1)

    /** 16.5sp */
    val title = step(2)

    /** 화면 제목. 18.7sp */
    val head = step(3)

    /** 잔액. 21sp */
    val big = step(4)
}

/** 여러 줄로 읽는 글의 줄 높이. 글자 크기의 1.618배 */
val TextUnit.reading: TextUnit get() = this * PHI

/** 한두 줄짜리 이름표와 제목의 줄 높이. 글자 크기의 √1.618(1.272)배 */
val TextUnit.tight: TextUnit get() = this * sqrt(PHI)

/** 넓이. Tab S11의 가로 1280dp를 황금비로 거듭 나눈 값이다. */
object Width {
    private fun part(n: Int): Dp = (1280 / phi(n.toFloat())).dp

    /** 두 열로 놓는 설정. 1280dp */
    val full = part(0)

    /** 한 열로 읽는 화면. 791dp */
    val reading = part(1)

    /** 대화상자와 모델 목록. 489dp */
    val dialog = part(2)

    /** 대화 목록과 긴 이름. 302dp */
    val side = part(3)

    /** 187dp */
    val name = part(4)
}

/** 누르는 영역과 그 안의 그림 */
object Touch {
    val full = 48.dp
    val icon = Space.xl

    /** 답변 아래의 작은 버튼처럼 한 줄에 여럿 놓는 것. 한 단계(글자 크기와 같은 φ^¼) 작다. */
    val compact = full * phi(-0.25f)
    val compactIcon = icon * phi(-0.25f)
}
