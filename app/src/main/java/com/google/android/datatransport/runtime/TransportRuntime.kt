package com.google.android.datatransport.runtime

import android.content.Context
import com.google.android.datatransport.Encoding
import com.google.android.datatransport.Event
import com.google.android.datatransport.Transformer
import com.google.android.datatransport.Transport
import com.google.android.datatransport.TransportFactory
import com.google.android.datatransport.TransportScheduleCallback

/*
 * ML Kit이 진단 정보를 보낼 때 쓰는 Google 라이브러리(transport-runtime, transport-backend-cct)를 앱에서 빼고 넣은 대체품.
 * ML Kit은 이 클래스가 없으면 OCR도 시작하지 못하므로, ML Kit이 부르는 메서드만 두고 받은 정보는 버린다.
 */

interface Destination

object TransportRuntime {
    @JvmStatic
    fun initialize(@Suppress("UNUSED_PARAMETER") context: Context) = Unit

    @JvmStatic
    fun getInstance(): TransportRuntime = this

    fun newFactory(@Suppress("UNUSED_PARAMETER") destination: Destination): TransportFactory = Discard
}

private object Discard : TransportFactory {
    @Deprecated("TransportFactory를 따른다.")
    override fun <T> getTransport(name: String, type: Class<T>, transformer: Transformer<T, ByteArray>): Transport<T> = DiscardTransport()

    override fun <T> getTransport(name: String, type: Class<T>, encoding: Encoding, transformer: Transformer<T, ByteArray>): Transport<T> =
        DiscardTransport()
}

private class DiscardTransport<T> : Transport<T> {
    override fun send(event: Event<T>) = Unit

    override fun schedule(event: Event<T>, callback: TransportScheduleCallback) = callback.onSchedule(null)
}
