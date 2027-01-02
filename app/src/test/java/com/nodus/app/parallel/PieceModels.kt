package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.google.gson.Gson
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
class Bug23Slots {
  @Test fun slots(){ var s=AppSettings(primaryModel="m/chat",parallelLimit=3); assertEquals(List(5){"m/chat"},(0..4).map{ s.pieceModel(it) })
    s=s.copy(parallelModel="m/1",parallelMore=listOf("","m/3","m/4")); assertEquals(listOf("m/1","m/1","m/3","m/1","m/1","m/3"),(0..5).map{ s.pieceModel(it) }); assertEquals("m/1",s.judgeModel)
    s=s.copy(parallelLimit=1); assertEquals(listOf("m/1","m/1","m/1"),(0..2).map{ s.pieceModel(it) }); s=s.copy(parallelLimit=4); assertEquals("m/4",s.pieceModel(3)); assertEquals("m/1",s.pieceModel(4)); assertEquals("m/1",s.copy(parallelLimit=99).pieceModel(7))
    // 이전 버전의 설정에는 없는 항목이다
    val old=Gson().fromJson("""{"parallelLimit":2,"parallelModel":"m/o"}""",AppSettings::class.java); assertEquals("m/o",old.pieceModel(1)) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Bug23B:ParBase() {
  fun rows()=r.onAllNodes(hasText("을 맡을 모델",substring=true) and hasText("조각 ",substring=true)).fetchSemanticsNodes().size
  @Test fun perPiece(){ on(3); ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("동시에 실행할 조각").performScrollTo(); shot("B23set"); r.onNodeWithText("조각 3 담당 모델").performScrollTo(); r.onNodeWithText("조각 4 담당 모델").assertDoesNotExist()
    r.onNodeWithText("조각 2 담당 모델").performScrollTo(); shot("B23set2")
    fun n(k:Int){ ui{ vm.updateSettings{ it.copy(parallelLimit=k) } }; r.waitForIdle() }
    n(8); r.onNodeWithText("조각 8 담당 모델").performScrollTo().assertExists(); n(1); r.onNodeWithText("조각을 맡을 모델").performScrollTo().assertExists(); r.onNodeWithText("조각 2 담당 모델").assertDoesNotExist(); n(2)
    val c=vm.catalog.filter{it.chat}.map{it.id}; val a="google/gemini-2.5-flash".takeIf{it in c}?:c.first{it.startsWith("google/")}
    // 화면에서 2번을 바꾼다
    val y=r.onNodeWithText("조각 2 담당 모델").performScrollTo().fetchSemanticsNode().boundsInRoot.center.y
    val all=r.onAllNodesWithText("변경"); val i=all.fetchSemanticsNodes().withIndex().minByOrNull{ kotlin.math.abs(it.value.boundsInRoot.center.y-y) }!!.index; all[i].performClick(); r.waitForIdle()
    r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement(a.substringAfter('/')); r.waitForIdle(); r.onAllNodes(hasText(a) and hasClickAction() and hasAnyAncestor(isPopup())).onFirst().performClick(); r.waitForIdle()
    assertEquals(listOf(a),vm.settings.parallelMore); assertEquals("",vm.settings.parallelModel); shot("B23set3"); r.onNodeWithText("다른 곳에도 보냅니다",substring=true).assertExists()
    ui{ vm.screen=Screen.CHAT }; r.waitForIdle(); val z=lines().size; draft("셋 "+plan("IDa","IDb","IDc")); assertEquals(listOf("openai/gpt-4o-mini",a,"openai/gpt-4o-mini"),vm.parallelDraft!!.pieces.map{it.model}); go(); done(); assertTrue("\"$a\"" in pp(z).single{"IDb" in it}); assertFalse("\"$a\"" in pp(z).single{"IDc" in it})
    val again=ChatViewModel(r.activity.application); assertEquals(listOf(a),again.settings.parallelMore)
    ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("조각 1과 같게").performScrollTo().performClick(); r.waitForIdle(); assertEquals("openai/gpt-4o-mini",vm.settings.pieceModel(1)) }
}
