package com.nodus.app.data

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** 기기에 설치된 음성 엔진으로 글을 읽는다. onDone은 다른 스레드에서 불릴 수 있다. */
class Speaker(private val context: Context, private val onDone: () -> Unit, private val onFail: () -> Unit) {
    private var engine: TextToSpeech? = null
    private var ready = false
    private var waiting: String? = null
    private var turn = 0

    fun speak(text: String) {
        waiting = text
        when {
            ready -> start()
            engine == null -> connect()
        }
    }

    private fun connect() {
        var failed = false
        val created = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                listen()
                start()
            } else {
                failed = true
                shutdown()
                onFail()
            }
        }
        // 음성 엔진이 없는 기기에서는 생성자가 끝나기 전에 실패를 알린다. 그 객체를 남기면 다시 눌러도 반응이 없다.
        if (failed) created.shutdown() else engine = created
    }

    fun stop() {
        waiting = null
        turn++ // 멈춘 글의 완료 신호가 다음 글을 끝내지 않게 한다.
        if (ready) engine?.stop()
    }

    fun shutdown() {
        engine?.shutdown()
        engine = null
        ready = false
        waiting = null
    }

    private fun listen() {
        engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) = finish(id)

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(id: String) = finish(id)
            override fun onError(id: String, code: Int) = finish(id)
        })
    }

    private fun finish(id: String) {
        if (id == "$turn:last") onDone()
    }

    private fun start() {
        val text = waiting ?: return
        val tts = engine ?: return
        waiting = null
        turn++
        tts.language = if (text.any { it in '가'..'힣' }) Locale.KOREAN else Locale.US
        // 한 번에 읽을 수 있는 길이에 한도가 있어 문장 경계에서 나눈다.
        val parts = splitSpeech(text, TextToSpeech.getMaxSpeechInputLength() - 1)
        tts.stop()
        if (parts.isEmpty()) return onDone()
        parts.forEachIndexed { i, part ->
            val id = if (i == parts.lastIndex) "$turn:last" else "$turn:$i"
            if (tts.speak(part, TextToSpeech.QUEUE_ADD, null, id) != TextToSpeech.SUCCESS) {
                stop()
                onFail()
                return
            }
        }
    }
}

fun splitSpeech(text: String, limit: Int): List<String> {
    val parts = mutableListOf<String>()
    var rest = text
    while (rest.length > limit) {
        val cut = rest.lastIndexOfAny(charArrayOf('\n', '.', '?', '!'), limit - 1).let { if (it <= 0) limit else it + 1 }
        parts += rest.take(cut)
        rest = rest.drop(cut)
    }
    return (parts + rest).filter { it.isNotBlank() }
}
