package com.nodus.app.net

import com.nodus.app.logic.Tailnet
import java.net.Inet6Address
import java.net.NetworkInterface

/** 이 기기가 Tailscale에 연결되어 있는지 본다. 서버에 접속하지 않고 기기의 네트워크 주소만 읽는다. */
object TailnetState {
    /**
     * 통신사도 100.64.0.0/10을 쓰므로 IPv4는 VPN의 인터페이스(tun)에 있을 때만 믿는다. IPv6 대역은 Tailscale만 쓴다.
     * @return 주소를 읽을 수 없는 기기면 null
     */
    fun connected(): Boolean? = runCatching {
        val all = NetworkInterface.getNetworkInterfaces()?.toList() ?: return null
        all.any { card ->
            card.inetAddresses.asSequence().any { address ->
                Tailnet.isAddress(address.hostAddress.orEmpty()) && (address is Inet6Address || card.name.startsWith("tun"))
            }
        }
    }.getOrNull()
}
