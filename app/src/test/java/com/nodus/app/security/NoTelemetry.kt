package com.nodus.app

import com.google.android.datatransport.Encoding
import com.google.android.datatransport.Event
import com.google.android.datatransport.cct.CCTDestination
import com.google.android.datatransport.runtime.TransportRuntime
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NoTelemetryTest {
    /** 라이브러리를 올리거나 더하다가 진단 정보를 보내는 코드가 다시 들어오면 알아챈다. */
    @Test
    fun sendingCodeIsNotBundled() {
        listOf("cct.CctTransportBackend", "cct.CctBackendFactory", "runtime.scheduling.jobscheduling.Uploader").forEach {
            assertThrows(ClassNotFoundException::class.java) { Class.forName("com.google.android.datatransport.$it") }
        }
    }

    /** ML Kit이 부르는 순서 그대로 불러도 실패하지 않고, 넘긴 내용은 읽지도 않는다. */
    @Test
    fun discardsWhatMlKitReports() {
        assertTrue(CCTDestination.getSupportedEncodings().isEmpty())
        TransportRuntime.getInstance().newFactory(CCTDestination)
            .getTransport("FIREBASE_ML_SDK", ByteArray::class.java, Encoding.of("proto")) { error("읽으면 안 된다") }
            .send(Event.ofTelemetry(byteArrayOf(1)))
    }
}
