package com.nodus.app.data

import com.nodus.app.tr
import java.util.UUID

object Role {
    const val USER = "user"
    const val ASSISTANT = "assistant"

    /** 앱이 만든 안내 버블. 화면에만 보이고 API로는 보내지 않는다. */
    const val NOTICE = "notice"
}

data class Citation(val title: String = "", val url: String = "")

/** 파일 내용은 filesDir/attachments/<id>에 있고 여기에는 정보만 둔다. */
data class Attachment(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val size: Long = 0,
    /** 텍스트 파일의 추정 토큰 수 */
    val tokens: Int = 0,
    /** GitHub에서 읽은 파일이면 저장소 안의 경로와 읽은 버전. */
    val repoPath: String = "",
    val repoSha: String = "",
    /** 이미지면 image/jpeg. 나머지는 비어 있다. */
    val mime: String = "",
) {
    val isImage: Boolean get() = mime.startsWith("image/")
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String = Role.USER,
    val content: String = "",
    /** 압축해서 보냈을 때의 원문. 화면에만 쓰고 API로는 보내지 않는다. */
    val original: String = "",
    val reasoning: String = "",
    val model: String = "",
    val cost: Double? = null,
    /** 생성 토큰 수. outputEstimated이면 서버 값이 없어 글자 수로 추정한 값이다. */
    val outputTokens: Int? = null,
    val outputEstimated: Boolean = false,
    /** 서버가 센 입력 토큰 수. 시스템 프롬프트와 이전 대화를 모두 포함한다. */
    val promptTokens: Int? = null,
    /** 입력 토큰 중 캐시에서 할인된 가격으로 읽은 수 */
    val cachedTokens: Int = 0,
    /** 출력 토큰 중 추론에 쓰인 수. 본문을 받는 속도를 계산할 때 뺀다. */
    val hiddenTokens: Int = 0,
    /** 첫 토큰부터 마지막 토큰까지 걸린 시간(초). */
    val seconds: Double? = null,
    val citations: List<Citation> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** 같은 질문에 대한 다른 답변들. 지금 보이는 답변은 빠져 있고 [versionIndex]가 그 자리다. */
    val versions: List<ChatMessage> = emptyList(),
    val versionIndex: Int = 0,
    /** 여러 조각으로 나눠 받은 답변이면 그 기록. [content]에는 합친 글이 들어간다. */
    val parallel: Parallel? = null,
) {
    /** 보이는 답변을 포함한 모든 버전. 만든 순서다. */
    val pages: List<ChatMessage>
        get() = versions.take(versionIndex) + copy(versions = emptyList(), versionIndex = 0) + versions.drop(versionIndex)

    /** [index]번째 버전을 보이게 한 메시지. 비용 조회가 늦게 끝나도 짝이 맞도록 버전마다 ID를 유지한다. */
    fun showing(index: Int): ChatMessage = of(pages, index)

    fun has(id: String): Boolean = this.id == id || parallel?.has(id) == true || versions.any { it.has(id) }

    /** 보이는 답변이든 가려진 버전이든 ID가 같은 것을 바꾼다. */
    fun update(id: String, change: (ChatMessage) -> ChatMessage): ChatMessage = when {
        this.id == id -> change(this)
        parallel?.has(id) == true -> copy(parallel = parallel.update(id, change))
        versions.any { it.has(id) } -> copy(versions = versions.map { it.update(id, change) })
        else -> this
    }

    companion object {
        /** 사용자가 직접 멈춘 답변의 [error]. 문제가 아니므로 화면에서 구분한다. 대화 파일에 저장되는 값이라 언어와 상관없이 같다. */
        const val STOPPED = "중단됨"

        fun of(pages: List<ChatMessage>, index: Int): ChatMessage =
            pages[index].copy(versions = pages.filterIndexed { i, _ -> i != index }, versionIndex = index)
    }
}

data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = tr("새 대화", "New chat"),
    val model: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList(),
    val pinned: Boolean = false,
    /** 임시 대화. 기기에 저장하지 않고 다른 대화로 옮기면 사라진다. */
    val temporary: Boolean = false,
) {
    val attachments: List<Attachment> get() = messages.flatMap { it.attachments }
}
