package com.google.android.datatransport.cct

import com.google.android.datatransport.Encoding
import com.google.android.datatransport.runtime.Destination

/** 원래는 진단 정보를 받는 Google 서버의 주소. 이유는 [com.google.android.datatransport.runtime.TransportRuntime]에 있다. */
object CCTDestination : Destination {
    fun getSupportedEncodings(): Set<Encoding> = emptySet()
}
