package com.nodus.app
import android.content.ClipboardManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.Segment
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
abstract class DeadBase:UiBase() {
  val log get()=File(MockServer.log)
  fun nm(n:SemanticsNode):String=((n.config.getOrNull(SemanticsProperties.ContentDescription)?:emptyList())+(n.config.getOrNull(SemanticsProperties.Text)?.map{it.text}?:emptyList())).joinToString("|").take(50)
  fun tree()=r.onAllNodes(isRoot()).fetchSemanticsNodes().joinToString("#"){ root-> val b=StringBuilder(); fun w(n:SemanticsNode){ b.append(n.config.filter{ it.key.name in setOf("Text","ContentDescription","ToggleableState","Selected","EditableText","Disabled","Focused") }.joinToString{ it.key.name+"="+it.value }).append(n.positionInRoot).append(n.size); n.children.forEach(::w) }; w(root); b.toString() }
  fun state():List<Any?> { r.waitForIdle(); val sh=shadowOf(r.activity); return listOf(tree(),vm.settings,vm.screen,vm.personalization,vm.input,vm.current,vm.artifact,vm.alert?.message,vm.sessions.size) }
  fun sweep(tag:String,skip:Set<String> =emptySet(),scene:()->Unit){
    scene(); r.waitForIdle(); val m=hasClickAction() and isEnabled(); val names=r.onAllNodes(m).fetchSemanticsNodes().map(::nm); println("SWEEP $tag ${names.size} "+names.distinct())
    val seen=HashMap<String,Int>(); var ok=0
    for((i,n) in names.withIndex()){ val k=seen.merge(n,1,Int::plus)!!; if(k>2 || n in skip) continue
      scene(); r.waitForIdle(); val all=r.onAllNodes(m); val cur=all.fetchSemanticsNodes().map(::nm); val at=cur.withIndex().filter{it.value==n}.getOrNull(k-1)?.index; if(at==null){ println("DEAD? $tag '$n' 다시 못 찾음"); continue }
      val clip=r.activity.getSystemService(ClipboardManager::class.java); clip.clearPrimaryClip(); val sh=shadowOf(r.activity); while(sh.nextStartedActivity!=null){}; org.robolectric.shadows.ShadowToast.reset()
      val b=state(); val l=log.length()
      try{ all[at].performSemanticsAction(SemanticsActions.OnClick) }catch(e:Throwable){ println("CRASH $tag '$n' ${e.toString().take(200)}"); continue }
      var a=state(); val end=System.currentTimeMillis()+700; fun changed()=a!=b || log.length()!=l || clip.primaryClip!=null || sh.peekNextStartedActivity()!=null || org.robolectric.shadows.ShadowToast.getLatestToast()!=null
      while(!changed() && System.currentTimeMillis()<end){ Thread.sleep(50); a=state() }
      if(changed()) ok++ else println("DEAD $tag '$n'")
      val e2=System.currentTimeMillis()+4000; while(vm.busy && System.currentTimeMillis()<e2){ Thread.sleep(20); r.waitForIdle() } }
    println("SWEPT $tag ok=$ok") }
  var saved:AppSettings?=null
  fun base(){ if(saved==null){ ready(); r.runOnUiThread{ vm.newChat(); vm.selectModel("openai/gpt-4o-mini") }; send("main 분석"); wait{ !vm.busy && vm.current.messages.size>=2 }; saved=vm.settings; first=vm.current }
    r.runOnUiThread{ vm.alert=null; vm.closeArtifact(); vm.screen=Screen.CHAT; vm.newChat(); vm.updateSettings{ saved!! }; vm.input="" }; r.waitForIdle(); r.activityRule.scenario.recreate(); r.waitForIdle(); r.runOnUiThread{ vm.openSession(first!!.id) }; r.waitForIdle() }
  var first:ChatSession?=null
  fun drawer(){ if(r.onAllNodesWithText("JSON 저장").fetchSemanticsNodes().isEmpty()) r.onNodeWithContentDescription("대화 목록").performClick(); r.waitForIdle() }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h2400dp-hdpi")
class UiTestDeadChat:DeadBase() { @Test fun t(){ sweep("chat"){ base() }; sweep("chatTyped"){ base(); r.runOnUiThread{ vm.input="Segmentation fault" } } } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h1400dp-hdpi")
class UiTestDeadDrawer:DeadBase() { @Test fun t(){ sweep("drawer"){ base(); drawer() } } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h6000dp-hdpi")
class UiTestDeadSet:DeadBase() { @Test fun t(){ sweep("settings"){ base(); r.runOnUiThread{ vm.updateSettings{ it.copy(anthropicKey="sk-ant-GOOD1234",githubToken="GHTOK",githubRepo="me/app",githubBranch="main",budgetLock=true,promptOverrides=mapOf(it.mode to "x")) }; vm.screen=Screen.SETTINGS } } } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h3000dp-hdpi")
class UiTestDeadMem:DeadBase() { @Test fun t(){ sweep("memory"){ base(); r.runOnUiThread{ vm.updatePersonalization{ Personalization(memories=listOf(MemoryItem(id="m1",text="메모리"))) }; vm.screen=Screen.MEMORY } }; sweep("about",(6..200).map{""}.toSet()){ base(); r.runOnUiThread{ vm.screen=Screen.ABOUT }; wait{ r.onAllNodesWithText("Pretendard",substring=true).fetchSemanticsNodes().isNotEmpty() } } } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h1000dp-hdpi")
class UiTestDeadArt:DeadBase() { @Test fun t(){ for(t in listOf("코드 보기","직접 편집","웹/3D 미리보기")) for((l,cd) in listOf("html" to "<h1>a</h1>","python" to "print(1)")) sweep("art:$t:$l"){ base(); r.runOnUiThread{ vm.updateSettings{ it.copy(githubToken="GHTOK",githubRepo="me/app",githubBranch="main") }; vm.openArtifact(Segment.Code(l,cd,true)) }; r.waitForIdle(); r.onNodeWithText(t).performClick(); r.waitForIdle() } } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h1000dp-hdpi")
class UiTestDeadPop:DeadBase() { @Test fun t(){ sweep("mode"){ base(); r.onNodeWithContentDescription("모드 전환",useUnmergedTree=true).performClick() }; sweep("ocr"){ base(); r.onNodeWithContentDescription("OCR 스캔",useUnmergedTree=true).performClick() }; sweep("esc"){ base(); r.onNodeWithContentDescription("에스컬레이션",useUnmergedTree=true).performClick() }
    sweep("github"){ base(); r.runOnUiThread{ vm.updateSettings{ it.copy(githubToken="GHTOK",githubRepo="me/app",githubBranch="main") } }; r.onNodeWithContentDescription("GitHub").performClick(); wait{ vm.github.loadedFrom!=null } } } }
