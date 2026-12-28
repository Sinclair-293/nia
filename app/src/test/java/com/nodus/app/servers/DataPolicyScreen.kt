package com.nodus.app
import androidx.compose.ui.test.*
import com.google.gson.*
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestPolicy:UiBase() {
  fun posts()=File(MockServer.log).readLines().filter{it.startsWith("POST")}.map{ JsonParser.parseString(it.drop(5)).asJsonObject }
  fun ask(t:String):List<JsonObject>{ val n=posts().size; r.runOnUiThread{ vm.newChat() }; send(t); wait{ !vm.busy && vm.current.messages.size>=2 }; return posts().drop(n) }
  fun pol(l:String,name:String){ r.onNodeWithContentDescription("설정").performClick(); r.onNodeWithText(l).performScrollTo().performClick(); r.waitForIdle(); assertEquals(name,vm.settings.dataPolicy); r.onNodeWithText("OpenRouter 계정 설정").performScrollTo(); shot("P_$name"); r.onNodeWithContentDescription("뒤로").performClick(); r.waitForIdle() }
  @Test fun t(){
    ready(); val c=vm.catalog.groupingBy{ it.noRetention to it.safetyRetention }.eachCount(); println("POL $c"); assertEquals("NO_TRAINING",vm.settings.dataPolicy); assertTrue(c.size>=4)
    val kept="anthropic/claude-opus-5.6"; val ok="anthropic/claude-sonnet-4.6"; assertEquals(false,vm.modelInfo(kept)!!.noRetention); assertEquals(true,vm.modelInfo(ok)!!.noRetention)
    r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel=ok,fallbackModel=kept) } }
    ask("hi").single().let{ assertEquals("{\"data_collection\":\"deny\"}",it["provider"].toString()); assertEquals(2,it["models"].asJsonArray.size()) }; assertFalse(vm.againstPolicy(kept)); assertNull(vm.escalationProblem(kept))
    pol("보관 안 함","NO_RETENTION"); assertTrue(vm.againstPolicy(kept)); println("POL esc ${vm.escalationProblem(kept)}")
    ask("hi").single().let{ assertEquals("{\"data_collection\":\"deny\",\"zdr\":true}",it["provider"].toString()); assertEquals("보관하는 예비 모델 제외",ok,it["model"].asString) }; assertNull(vm.current.messages.last().error)
    // 압축도 같은 조건
    val n=posts().size; r.runOnUiThread{ vm.newChat(); vm.input="긴 글을 자세히 설명해 주시면 정말 감사하겠습니다 0x401156 ".repeat(40); vm.compressAndSend() }; wait{ !vm.busy && vm.current.messages.size>=2 && vm.streamingSessionId==null }; posts().drop(n).let{ println("POL comp ${it.map{b->b["model"].toString()+b["provider"]}}"); assertEquals(2,it.size); assertTrue(it.all{b->b.getAsJsonObject("provider")["zdr"].asBoolean}) }
    r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel=kept,fallbackModel=ok,autoFallback=false,webSearch="AUTO") } }
    val e=ask("hi"); println("POL err n=${e.size} ${vm.current.messages.last().error}"); assertEquals("조건을 빼고 다시 보내지 않음",1,e.size); assertTrue(e[0].getAsJsonObject("provider")["zdr"].asBoolean); assertTrue("대화 데이터 보호" in vm.current.messages.last().error!!); shot("P_err")
    r.runOnUiThread{ vm.updateSettings{ it.copy(webSearch="OFF") } }
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick(); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("claude opus 5.6"); r.waitForIdle(); r.onAllNodesWithText("대화를 보관하지 않는 제공사 없음",substring=true).onFirst().assertExists(); shot("P_pick"); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("gemini 3"); r.waitForIdle(); r.onAllNodesWithText("악용 방지용 보관 있음",substring=true).onFirst().assertExists(); shot("P_pick2"); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement(ok.replace("/"," ")); r.waitForIdle(); r.onAllNodes(hasText(ok) and hasAnyAncestor(isPopup())).onFirst().performClick(); r.waitForIdle()
    pol("제한 없음","ANY"); assertFalse(ask("hi").single().has("provider"))
    pol("학습 차단","NO_TRAINING")
  }
}
