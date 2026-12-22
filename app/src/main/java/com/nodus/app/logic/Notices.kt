package com.nodus.app.logic

/** 오픈소스 하나의 라이선스 고지. [parts]는 전문을 화면에 나눠 그릴 크기로 자른 것이다. */
data class Notice(val name: String, val parts: List<String>)

private const val PART_LINES = 60

/** assets/licenses/notices.txt를 읽는다. 항목은 U+001E로 나뉘고 첫 줄이 이름이다. */
fun parseNotices(text: String): List<Notice> = text.split('\u001e').map { item ->
    Notice(item.substringBefore('\n'), item.substringAfter('\n').trim().lines().chunked(PART_LINES).map { it.joinToString("\n") })
}
