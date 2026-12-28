package com.nodus.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AGENTS.md에 적은 규칙 가운데 기계가 볼 수 있는 것. 테스트는 app 폴더에서 돈다. */
class ProjectRulesTest {
    private val source = File("src/main/java/com/nodus/app")
    private val root = File("..")

    /** 황금비에서 나오지 않은 치수. 왼쪽은 파일, 오른쪽은 그대로 두는 값이다. */
    private val allowed = mapOf(
        // 기기의 폭. 화면을 어떻게 나눌지 정하는 경계와 채팅의 최소 폭이다.
        "NodusApp.kt" to setOf("384.dp"),
        "Theme.kt" to setOf("384.dp", "832.dp", "480.dp", "600.dp", "840.dp", "0.sp"),
        "TopBar.kt" to setOf("600.dp", "690.dp", "7.sp", "0.5.sp"),
        // 자리에 맞춰 줄이는 글자의 하한과 단계
        "ArtifactScreen.kt" to setOf("480.dp", "8.sp", "0.5.sp"),
        // 폰의 편집 키는 한 줄에 모두 들어가야 한다.
        "CodeEditor.kt" to setOf("28.dp"),
        // Material 아이콘의 원래 크기
        "Glyphs.kt" to setOf("24.dp"),
    )
    /** 선 하나와 간격 없음 */
    private val everywhere = setOf("0.dp", "1.dp")

    @Test fun sizesComeFromGolden() {
        val number = Regex("""(?<![\w.])\d+(?:\.\d+)?f?\.(?:dp|sp)\b""")
        val found = File(source, "ui").listFiles().orEmpty().filter { it.name != "Golden.kt" }.sorted().flatMap { file ->
            file.readLines().withIndex().filterNot { it.value.trim().startsWith("*") || it.value.trim().startsWith("//") || it.value.trim().startsWith("/**") }.flatMap { (at, line) ->
                number.findAll(line).map { it.value }.filter { it !in everywhere && it !in allowed[file.name].orEmpty() }.map { "${file.name}:${at + 1} $it" }.toList()
            }
        }
        assertEquals("ui/Golden.kt의 이름을 쓰세요.\n" + found.joinToString("\n"), 0, found.size)
    }

    /** 문서가 가리키는 파일이 있고, 모든 소스 파일이 README의 구조에 나온다. */
    @Test fun documentsMatchFiles() {
        val path = Regex("""`((?:data|logic|net|state|ui)/\w+\.kt)`""")
        val gone = listOf("README.md", "AGENTS.md").flatMap { name ->
            path.findAll(File(root, name).readText()).map { it.groupValues[1] }.filterNot { File(source, it).exists() }.map { "$name: $it" }.toList()
        }
        assertEquals(emptyList<String>(), gone)
        val readme = File(root, "README.md").readText()
        val missing = source.walk().filter { it.extension == "kt" }.map { it.relativeTo(source).path }.filterNot { "`$it`" in readme }.sorted().toList()
        assertEquals("README의 구조에 더하세요.", emptyList<String>(), missing)
    }

    /** 계산만 하는 코드는 안드로이드 화면과 네트워크를 쓰지 않는다. net/Json.kt의 읽기 함수만 함께 쓴다. */
    @Test fun logicStaysPure() {
        val bad = File(source, "logic").listFiles().orEmpty().flatMap { file ->
            file.readLines().filter { it.startsWith("import ") && Regex("""android\.(?!graphics\.Color)|androidx\.compose\.ui\.(?!graphics|text)|okhttp3|\.app\.(ui|state)\.|\.app\.net\.[A-Z]""").containsMatchIn(it) }.map { "${file.name}: $it" }
        }
        assertEquals(emptyList<String>(), bad)
    }

    /** ui는 네트워크 클라이언트를 직접 만들지 않는다. */
    @Test fun screensDoNotCallNetwork() {
        val bad = File(source, "ui").listFiles().orEmpty().flatMap { file ->
            file.readLines().filter { Regex("""\b(OpenRouter|Direct|GitHub|Endpoint|Osv|Ssh|Tcp)Client\(|okhttp3""").containsMatchIn(it) }.map { "${file.name}: ${it.trim()}" }
        }
        assertTrue(bad.toString(), bad.isEmpty())
    }
}
