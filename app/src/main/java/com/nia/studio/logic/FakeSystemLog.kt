package com.nia.studio.logic

import java.util.Locale
import kotlin.random.Random

/** 위장 화면에 보여줄 가짜 리눅스 로그. 실제 시스템 정보는 읽지 않는다. */
class FakeSystemLog(private val random: Random = Random.Default) {
    private var clock = 0.0

    fun boot(): List<String> = BOOT.map { line(it, random.nextDouble(0.0005, 0.09)) }

    fun next(): String = line(event(), random.nextDouble(0.2, 3.0))

    fun cpuLoads(previous: List<Int>): List<Int> =
        previous.map { (it + random.nextInt(-14, 15)).coerceIn(1, 97) }

    private fun line(text: String, step: Double): String {
        clock += step
        return String.format(Locale.US, "[%12.6f] %s", clock, text)
    }

    private fun event(): String {
        val n = random.nextInt(0, 8)
        return when (random.nextInt(9)) {
            0 -> "systemd[1]: Started Session ${random.nextInt(10, 400)} of User root."
            1 -> "eth0: Link is Up - 1Gbps/Full - flow control rx/tx"
            2 -> "EXT4-fs (sda${1 + n % 3}): re-mounted. Opts: errors=remount-ro"
            3 -> "audit: type=1400 audit(${1700000000 + random.nextInt(9999999)}.${random.nextInt(100, 999)}:${random.nextInt(20, 900)}): apparmor=\"STATUS\" operation=\"profile_load\""
            4 -> "CPU$n: Core temperature/speed normal"
            5 -> "usb 1-${1 + n % 4}: new high-speed USB device number ${random.nextInt(2, 30)} using xhci_hcd"
            6 -> "kworker/$n:1: page allocation: order:0, mode:0xcc0(GFP_KERNEL)"
            7 -> "nvme nvme0: ${1 + n}/0/0 default/read/poll queues"
            else -> "perf: interrupt took too long (${random.nextInt(2500, 9000)} > 2500), lowering kernel.perf_event_max_sample_rate"
        }
    }

    private companion object {
        val BOOT = listOf(
            "Linux version 5.15.0-91-generic (buildd@lcy02-amd64-045) (gcc 11.4.0) #101-Ubuntu SMP",
            "Command line: BOOT_IMAGE=/vmlinuz-5.15.0-91-generic root=/dev/mapper/vg0-root ro quiet",
            "x86/fpu: Supporting XSAVE feature 0x001: 'x87 floating point registers'",
            "BIOS-provided physical RAM map:",
            "NX (Execute Disable) protection: active",
            "tsc: Detected 2995.200 MHz processor",
            "Memory: 16252928K/16776692K available (16393K kernel code, 4379K rwdata)",
            "smpboot: CPU0: Intel(R) Xeon(R) CPU E5-2680 v4 @ 2.40GHz (family: 0x6, model: 0x4f)",
            "smp: Brought up 1 node, 4 CPUs",
            "PCI: Using configuration type 1 for base access",
            "NET: Registered PF_INET protocol family",
            "Freeing SMP alternatives memory: 40K",
            "nvme nvme0: pci function 0000:01:00.0",
            "EXT4-fs (dm-0): mounted filesystem with ordered data mode. Quota mode: none.",
            "systemd[1]: Detected architecture x86-64.",
            "systemd[1]: Reached target Local File Systems.",
        )
    }
}
