package com.nodus.app

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import org.junit.Assume

/**
 * ssh/setup.sh가 만든 시험용 계정. 테스트 클래스는 여러 프로세스에서 함께 돌므로,
 * 같은 계정을 쓰는 클래스가 서로의 폴더와 키를 지우지 않게 프로세스가 끝날 때까지 혼자 쓴다.
 */
object SshAccounts {
    private val held = mutableMapOf<String, FileLock>()

    /** 시험용 서버가 없으면 그 테스트를 건너뛴다(SKIPPED로 나온다). */
    @Synchronized fun use(user: String) {
        Assume.assumeTrue("SSH 테스트 서버가 없습니다. app/src/test/ssh/setup.sh를 먼저 돌리세요.", File("$SSHD/c2201").exists())
        held.getOrPut(user) { RandomAccessFile("$SSHD/lock-$user", "rw").channel.lock() }
    }
}
