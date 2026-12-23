// JSch 안에서만 보이는 필드를 쓰므로 같은 패키지에 둔다.
package com.jcraft.jsch

/**
 * 서버의 프로그램에 종료 신호를 보낸다. [Channel.sendSignal]만 쓰면 채널이 닫히는 순간과 겹칠 수 있고,
 * 닫힌 채널로 무엇이든 보내면 OpenSSH는 다른 명령까지 함께 쓰는 연결 전체를 끊는다.
 */
internal fun Channel.terminate() = synchronized(this) {
    // 닫는다는 알림도 이 잠금을 잡고 보내므로, 여기서 닫히지 않았으면 신호가 먼저 나간다.
    if (isClosed) return@synchronized
    connectTimeout = 0 // 0이면 응답을 기다리지 않는다. 잠금을 잡은 채 기다리면 그 응답을 받을 수 없다.
    sendSignal("TERM")
}
