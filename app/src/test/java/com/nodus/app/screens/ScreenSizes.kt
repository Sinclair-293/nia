package com.nodus.app
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import com.nodus.app.logic.Segment
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
abstract class DeviceBase(val p:String):UiBase() {
  val bad=mutableListOf<String>()
  fun check(at:String){ r.waitForIdle(); shot("$p$at")
    val roots=r.onAllNodes(isRoot()).fetchSemanticsNodes()
    for(n in r.onAllNodes(hasClickAction() or hasText("",substring=true),useUnmergedTree=true).fetchSemanticsNodes()){ var q=n; var scroll=false; while(q.parent!=null){ q=q.parent!!; if(q.config.contains(SemanticsProperties.HorizontalScrollAxisRange)) scroll=true }
      val w=q.size.width; val x=n.positionInRoot.x; val name=(n.config.getOrNull(SemanticsProperties.Text)?.joinToString()?:"")+(n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()?:"")
      if(!scroll && n.size.width>0 && ((x< -1 && x+n.size.width>1) || x+n.size.width>w+1)) bad+="$at OUT '${name.take(30)}' x=$x w=${n.size.width} root=$w"
      if(!scroll && n.config.contains(SemanticsActions.OnClick) && n.size.width<8) bad+="$at THIN '${name.take(30)}' w=${n.size.width}" }
    for(q in roots){ val b=q.positionInWindow; if(b.x<0 || b.x+q.size.width>r.activity.window.decorView.width) bad+="$at POPUP x=${b.x} w=${q.size.width} win=${r.activity.window.decorView.width}" } }
  fun run(){
    ready(); r.runOnUiThread{ vm.newChat(); vm.selectModel("openai/gpt-4o-mini") }; check("0"); send("/hex 0x7ffff7dc0000"); send("main 분석"); wait{ !vm.busy && vm.current.messages.size>=2 }; r.runOnUiThread{ vm.input="긴 입력 ".repeat(12) }; check("1chat"); r.runOnUiThread{ vm.input="" }
    r.onNodeWithContentDescription("에스컬레이션",useUnmergedTree=true).performClick(); check("2esc"); r.onNodeWithText("모델 직접 선택").performClick(); check("3pick"); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("nano-banana"); r.waitForIdle(); assertEquals(0,r.onAllNodes(hasText("banana",substring=true) and !hasSetTextAction()).fetchSemanticsNodes().size)
    r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("google/gemini-nano-banana-3"); r.waitForIdle(); r.onAllNodesWithText("직접 사용",substring=true).assertCountEquals(0); r.onNodeWithText("검색 결과 없음",substring=true).assertExists(); check("3none"); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("openai/gpt-4o-mini"); r.waitForIdle(); r.onAllNodes(hasText("openai/gpt-4o-mini") and !hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performClick(); wait{ !vm.busy && !vm.preparing }; r.runOnUiThread{ vm.screen=Screen.SETTINGS }; check("4set"); r.onNodeWithText("개인정보·오픈소스 라이선스").performScrollTo(); check("5set"); r.onNodeWithText("개인정보·오픈소스 라이선스").performClick(); wait{ r.onAllNodesWithText("JetBrains Mono",substring=true).fetchSemanticsNodes().isNotEmpty() }; check("6about"); r.onNodeWithText("JetBrains Mono",substring=true).performScrollTo().performClick(); check("7lic"); r.onNodeWithContentDescription("뒤로").performClick(); assertEquals(Screen.SETTINGS,vm.screen)
    r.runOnUiThread{ vm.screen=Screen.MEMORY }; check("8mem"); r.runOnUiThread{ vm.screen=Screen.CHAT; vm.openArtifact(Segment.Code("python","print('hello world')\n".repeat(5),true)) }; check("9art"); r.onNodeWithText("직접 편집").performClick(); check("Aedit"); r.runOnUiThread{ vm.closeArtifact() }
    val n=vm.current.messages.size; r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel="google/gemini-nano-banana-3") } }; send("그림"); assertTrue(vm.alert!!.message.contains("채팅용이 아니어서")); assertEquals(n,vm.current.messages.size); check("Balert")
    bad.distinct().forEach{ println("LAYOUT $p $it") }; assertTrue(bad.distinct().joinToString("\n"),bad.isEmpty())
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w320dp-h640dp-xhdpi", fontScale=1f)
class UiTestD320:DeviceBase("D320_") { @Test fun t()=run() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w360dp-h740dp-xhdpi", fontScale=1f)
class UiTestD360:DeviceBase("D360_") { @Test fun t()=run() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w360dp-h740dp-xhdpi", fontScale=1.3f)
class UiTestD360big:DeviceBase("D360big_") { @Test fun t()=run() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w412dp-h915dp-xhdpi", fontScale=1f)
class UiTestD412:DeviceBase("D412_") { @Test fun t()=run() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w673dp-h841dp-hdpi", fontScale=1f)
class UiTestD673:DeviceBase("D673_") { @Test fun t()=run() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w600dp-h960dp-hdpi", fontScale=1f)
class UiTestD600:DeviceBase("D600_") { @Test fun t()=run() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w915dp-h412dp-land-hdpi", fontScale=1f)
class UiTestD915:DeviceBase("D915_") { @Test fun t()=run() }
