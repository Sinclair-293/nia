package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
class HintUnit {
  fun n(s:String)=commandHints(s,true).map{it.name}
  @Test fun match(){ assertEquals(listOf("/hex","/offset","/nc","/ssh","/기억해"),n("/")); assertEquals(listOf("/hex"),n("/h")); assertEquals(listOf("/hex"),n("/HEX")); assertEquals(listOf("/hex"),n("/hex ")); assertEquals(listOf("/memory"),n("/me")); assertEquals(listOf("/기억해"),n("/기")); assertEquals(listOf("/ssh"),n("/ssh\n"))
    for(s in listOf("","hex","/ ","/x","/hexx","/he ","/hex 1","/hex 1 ","가 /","a/","/etc/passwd"," /")) assertEquals("[$s]",emptyList<String>(),n(s))
    assertTrue("설정" in commandHints("/ssh",false).single().description); assertFalse("설정" in commandHints("/ssh",true).single().description)
    // 보여 준 이름은 모두 실제 명령으로 읽힌다
    for(h in n("/")+n("/me")) assertTrue(h,runLocalCommand("$h 1")!=null||Netcat.parse("$h 1")!=null||Ssh.parse("$h 1")!=null||parseMemoryCommand("$h 1")!=null) }
}
abstract class HintBase:UiBase() { abstract val p:String
  fun run(){ ready(); type("/"); r.waitForIdle(); shot("${p}all"); listOf("/hex","/offset").forEach{ r.onNodeWithText(it).assertExists() }; r.onNodeWithText("/기억해").performScrollTo().assertIsDisplayed(); r.onNodeWithContentDescription("전송").assertIsDisplayed()
    type("/o"); r.onNodeWithText("/hex").assertDoesNotExist(); r.onNodeWithText("/offset").performClick(); r.waitForIdle(); assertEquals("/offset ",vm.input); shot("${p}one"); r.onNodeWithText("<주소1> <주소2>").assertExists(); assertEquals(0,vm.current.messages.size)
    // 고른 뒤에는 커서가 끝에 있어 바로 이어 쓴다
    r.onNode(hasSetTextAction() and hasContentDescription("메시지")).performTextInput("10 20"); assertEquals("/offset 10 20",vm.input); r.onNodeWithText("<주소1> <주소2>").assertDoesNotExist(); r.onNodeWithContentDescription("전송").performClick(); r.waitForIdle(); assertTrue("0x10" in vm.current.messages.last().content); assertEquals("",vm.input)
    type("일반 글 /hex"); r.onNodeWithText("진법 변환, 리틀 엔디언, p64").assertDoesNotExist() } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class HintPhone:HintBase() { override val p="H1"; @Test fun t()=run() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w832dp-h384dp-land-xhdpi")
class HintLand:HintBase() { override val p="H2"; @Test fun t()=run() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class HintTab:HintBase() { override val p="H3"; @Test fun t()=run() }

// 폰 가로에서 키보드가 열렸을 때 남는 높이
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w832dp-h190dp-land-xhdpi")
class HintTight:UiBase() { @Test fun t(){ ready(); val f=r.onNode(hasSetTextAction() and hasContentDescription("메시지")); val a=f.fetchSemanticsNode().size.height; shot("H4none"); type("/"); r.waitForIdle(); shot("H4all"); assertEquals(a,f.fetchSemanticsNode().size.height); f.assertIsDisplayed(); r.onNodeWithContentDescription("전송").assertIsDisplayed(); println("TIGHT first=${r.onNodeWithText("/hex").fetchSemanticsNode().boundsInRoot} btn=${r.onNodeWithContentDescription("파일 첨부").fetchSemanticsNode().boundsInRoot}") } }
