package com.nodus.app.logic

import com.nodus.app.tr

/**
 * 입력창에 /를 쳤을 때 보여 줄 명령
 * @property name 누르면 입력창에 들어갈 이름
 * @property usage 이름 뒤에 쓸 것
 */
data class CommandHint(val name: String, val usage: String, val description: String)

private class Command(val names: List<String>, val usage: String, val description: String)

/** 이름과 쓰는 법은 각 명령을 읽는 함수(runLocalCommand, Netcat.parse, Ssh.parse, parseMemoryCommand)와 같아야 한다. */
private fun commands(sshReady: Boolean) = listOf(
    Command(listOf("/hex"), tr("<10진수 또는 0x 16진수>", "<decimal or 0x hexadecimal>"), tr("진법 변환, 리틀 엔디언, p64", "Convert bases, little endian, p64")),
    Command(listOf("/offset"), tr("<주소1> <주소2>", "<address1> <address2>"), tr("두 주소의 차이", "Difference between two addresses")),
    Command(listOf("/nc"), tr("<IP> <포트> [페이로드]", "<IP> <port> [payload]"), tr("TCP로 접속해 보내고 받기", "Connect over TCP, send, and receive")),
    Command(
        listOf("/ssh"), tr("<명령>", "<command>"),
        if (sshReady) tr("등록한 서버에서 명령 실행", "Run a command on your server")
        else tr("서버에서 명령 실행 · 설정에서 켜야 함", "Run a command on your server · turn on in Settings"),
    ),
    Command(listOf(tr("/기억해", "/memory"), tr("/memory", "/기억해")), tr("<내용>", "<text>"), tr("모든 대화에서 기억할 내용 저장", "Save something to remember in every chat")),
)

/**
 * 지금 입력에 맞는 명령. 이름을 치는 동안에는 그 글자로 시작하는 것을, 이름 뒤를 띄우면 그 명령만 돌려준다.
 * 내용을 쓰기 시작했거나 명령이 아니면 비어 있다.
 * @param sshReady SSH를 켜고 서버를 등록했는지
 */
fun commandHints(input: String, sshReady: Boolean): List<CommandHint> {
    if (!input.startsWith('/')) return emptyList()
    val typed = input.trimEnd()
    if (typed.any(Char::isWhitespace)) return emptyList()
    val whole = typed.length < input.length
    return commands(sshReady).mapNotNull { command ->
        val name = command.names.firstOrNull { if (whole) it.equals(typed, ignoreCase = true) else it.startsWith(typed, ignoreCase = true) }
        name?.let { CommandHint(it, command.usage, command.description) }
    }
}
