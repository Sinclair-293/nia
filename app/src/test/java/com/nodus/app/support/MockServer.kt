package com.nodus.app

import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPInputStream

/** src/test/mock/server.py. 테스트 클래스마다 새 프로세스에서 돌므로 서버도 클래스마다 하나씩 뜬다. */
object MockServer {
    private const val SOURCE = "src/test/mock"

    val folder: String = Files.createTempDirectory("nodus-mock").toString()

    /** 받은 요청이 한 줄에 하나씩 쌓이는 파일. 줄은 GET, POST, PUT 등으로 시작한다. */
    val log = "$folder/log"

    val port: Int by lazy {
        val process = ProcessBuilder("python3", "$SOURCE/server.py", folder).redirectError(File("$folder/errors")).start()
        Runtime.getRuntime().addShutdownHook(Thread {
            process.destroy()
            File(folder).deleteRecursively()
        })
        process.inputStream.bufferedReader().readLine()?.toInt() ?: error("가짜 서버가 뜨지 않음: ${File("$folder/errors").readText()}")
    }

    /** 가짜 OpenRouter가 주는 모델 목록 */
    fun models(): String = GZIPInputStream(File("$SOURCE/models.json.gz").inputStream()).bufferedReader().readText()
}
