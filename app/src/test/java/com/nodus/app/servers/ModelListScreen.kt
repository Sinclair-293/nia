package com.nodus.app
import androidx.compose.ui.test.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class UiTestModels:UiBase() {
  val flag=File(MockServer.folder+"/addmodel")
  fun open(){ r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick(); r.waitForIdle() }
  fun type2(t:String){ r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement(t); r.waitForIdle() }
  fun direct(n:Int)=r.onAllNodesWithText("직접 사용",substring=true).assertCountEquals(n)
  @Test fun t(){ flag.delete(); try{
    ready(); assertEquals(5, vm.catalog.count{ it.restricted }); assertTrue(vm.catalog.all{ it.chat && !it.special })
    assertEquals(368-5, vm.catalog.count{ vm.usable(it) })
    open(); shot("MF1"); type2("toolcall"); r.onNodeWithText("채팅용이 아닌 모델은 표시하지 않습니다",substring=true).assertExists(); shot("MF2")
    type2("scaledown/toolcall:free"); direct(1); type2("openai/text-embedding-3-small"); assertNotNull(vm.modelInfo("openai/text-embedding-3-small")); direct(0)
    type2("some/unlisted-model"); direct(1); type2("openai/gpt-4o-mini"); direct(0)
    type2("anthropic/claude-mythos-5.2"); r.onAllNodesWithContentDescription("사용 불가",useUnmergedTree=true).assertCountEquals(1); shot("MF3")
    type2("morph/morph-v3-fast"); r.onNodeWithText("직접 사용",substring=true).performClick(); r.waitForIdle(); assertEquals("morph/morph-v3-fast",vm.settings.primaryModel); assertTrue(vm.usable(vm.modelInfo("morph/morph-v3-fast")!!))
    send("병합"); wait{ vm.current.messages.size>=2 && !vm.busy }; assertNull(vm.alert)
    r.runOnUiThread{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("정해진 작업 전용 모델이라",substring=true).performScrollTo().assertExists(); shot("MF4")
    r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel="openai/text-embedding-3-small") } }; r.waitForIdle(); r.onNodeWithText("채팅용이 아니어서",substring=true).assertExists()
    r.runOnUiThread{ vm.screen=Screen.CHAT; vm.newChat() }; send("임베딩"); assertTrue(vm.alert!!.message.contains("채팅용이 아니어서")); assertEquals(0,vm.current.messages.size); r.runOnUiThread{ vm.alert=null; vm.selectModel("openai/gpt-4o-mini"); vm.input="" }; r.waitForIdle()
    flag.writeText(""); r.runOnUiThread{ vm.refreshModels(manual=true) }; wait{ !vm.loadingModels }; r.waitForIdle()
    assertEquals(369,vm.catalog.size); assertNotNull(vm.catalog.find{ it.id=="new/chat-9" }); assertNull(vm.catalog.find{ "toolcall" in it.id || "embed-9" in it.id })
    println("TOAST "+org.robolectric.shadows.ShadowToast.getTextOfLatestToast()); assertEquals("모델 369개 · 새로 추가 1개",org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
  } finally { flag.delete() } }
}
