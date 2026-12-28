package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.logic.*
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestRoute:UiBase() {
  val F="prime-intellect/intellect-4:free"
  fun logs()=File(MockServer.log).readLines()
  fun posts()=logs().filter{it.startsWith("POST")}.map{ Regex("\"models?\": (\\[[^\\]]*\\]|\"[^\"]*\")").find(it)!!.groupValues[1].replace("\"","").trim('[',']').split(", ") }
  @Test fun push(){ ready(); r.runOnUiThread{ vm.updateSettings{ it.copy(githubToken="GHTOK",githubRepo="me/app",githubBranch="main") }; vm.openArtifact(Segment.Code("python","print(1)",true)); vm.pushArtifact(); vm.github.push!!.changePath("src/new.py"); vm.github.confirmPush() }; wait{ vm.github.push==null }
    r.runOnUiThread{ vm.artifact!!.insert("#"); vm.pushArtifact(); vm.github.confirmPush() }; wait{ vm.github.push==null }
    val c=logs().filter{it.startsWith("PUT")}.map{ String(java.util.Base64.getDecoder().decode(Regex("\"content\": \"([^\"]+)").find(it)!!.groupValues[1])) }.takeLast(2)
    println("ROUTE push $c"); assertTrue(c.all{it.endsWith(")\n")||it.endsWith("#\n")}); assertTrue(c.none{it.endsWith("\n\n")}) }
  fun key(k:String){ r.runOnUiThread{ vm.saveApiKey(k) }; wait{ !vm.checkingKey && vm.settings.apiKey==k }; Thread.sleep(400); wait{true} }
  fun ask(p:String,fb:String,auto:Boolean,q:String):List<List<String>>{ val n=posts().size; r.runOnUiThread{ vm.newChat(); vm.updateSettings{ it.copy(primaryModel=p,fallbackModel=fb,autoFallback=auto) }; vm.input=q; vm.send() }; try{ wait{ !vm.busy && vm.current.messages.size>=2 } }catch(e:Throwable){ println("ROUTE HANG $q busy=${vm.busy} alert=${vm.alert?.message} input=${vm.input} msgs=${vm.current.messages.map{it.role+it.content.take(20)+it.error}} posts=${posts().drop(n)}"); throw e }
    val out=posts().drop(n); println("ROUTE $p fb=$fb auto=$auto q=$q -> $out served=${vm.current.messages.last().model} err=${vm.current.messages.last().error}"); return out }
  fun isFree(id:String)=vm.catalog.first{it.id==id}.isFree
  @Test fun route(){ ready(); val paid="deepseek/deepseek-r1-0528"
    key("ZEROKEY"); var p=ask(F,paid,true,"BUSYALL"); assertTrue("혼잡" in vm.current.messages.last().error!!)
    p=ask(F,paid,false,"BUSY"); assertEquals(listOf(listOf(F)),p); assertNotNull(vm.current.messages.last().error)
    p=ask(F,paid,true,"BUSY"); assertEquals(1,p.size); assertEquals(3,p[0].size); assertTrue(p[0].all(::isFree)); val m=vm.current.messages.last(); assertNull(m.error); assertEquals(p[0][1],m.model)
    key("GOODKEY"); p=ask(F,"openrouter/free",true,"hi"); assertEquals("openrouter/free",p[0][1])
    key("GOODKEY"); p=ask(F,paid,true,"hi"); assertTrue("잔액이 있어도 유료로 넘어가지 않음",p[0].all(::isFree))
    p=ask(paid,"openai/gpt-4o",true,"hi"); assertEquals(listOf(listOf(paid,"openai/gpt-4o")),p)
    r.runOnUiThread{ vm.screen=Screen.SETTINGS; vm.updateSettings{ it.copy(primaryModel=F) } }; r.waitForIdle(); val hint=r.onAllNodesWithText("무료 모델로만 전환",substring=true).fetchSemanticsNodes(); println("ROUTE hint "+hint.size); shot("ROUTE_set") }
  @Test fun unknownBalance(){ ready(); key("NOBALKEY"); val p=ask(F,"deepseek/deepseek-r1-0528",true,"hi"); assertNull(vm.current.messages.last().error); assertEquals(1,p.size)
    val q=ask("deepseek/deepseek-r1-0528","openai/gpt-4o",true,"hi"); assertEquals(2,q.size); assertEquals(1,q[1].size); assertTrue("402" in vm.current.messages.last().error!!) }
}
abstract class Bar(val tag:String):UiBase(){ val long="nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free"
  fun y(m:SemanticsNodeInteraction)=m.fetchSemanticsNode().boundsInRoot
  @Test fun bar(){ ready(); for(mdl in listOf("nvidia/nemotron-3.5-super-vl:free",long)){ r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel=mdl) } }; r.waitForIdle(); shot("BAR_${tag}_${mdl.length}")
    val n=y(r.onNodeWithText("Caerbannog")); r.onNodeWithText("roulette").assertDoesNotExist(); val g=y(r.onNodeWithContentDescription("GitHub")); val b=y(r.onNodeWithText("오늘",substring=true)); val mo=y(r.onNodeWithContentDescription("모드 전환",useUnmergedTree=true)); println("BAR $tag one=${mo.center.y in n.top..n.bottom} nodus=$n mode=$mo bal=$b git=$g"); assertTrue(b.right<=g.left+1&&mo.right<=b.left+1||mo.top>=n.bottom) }
    r.runOnUiThread{ vm.openArtifact(Segment.Code("c","int main(){}",true)) }; r.waitForIdle(); shot("BAR_${tag}_art") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi") class UiTestBarS11L:Bar("S11L")
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w800dp-h1280dp-port-xhdpi") class UiTestBarS11P:Bar("S11P")
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi") class UiTestBarPhone:Bar("Phone")
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w832dp-h384dp-land-xhdpi") class UiTestBarPhoneL:Bar("PhoneL")
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w800dp-h1280dp-port-xhdpi", fontScale=1.5f) class UiTestBarBig:Bar("Big")
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w765dp-h1000dp-port-xhdpi") class UiTestBarW760:Bar("W760")

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class UiTestWebSize:UiBase(){ @Test fun size(){ ready(); r.runOnUiThread{ vm.openArtifact(Segment.Code("html","<b>x</b>",true)) }; r.onNodeWithText("웹/3D 미리보기").performClick(); r.waitForIdle()
  fun f(v:android.view.View):List<android.webkit.WebView> = if(v is android.webkit.WebView) listOf(v) else if(v is android.view.ViewGroup)(0 until v.childCount).flatMap{f(v.getChildAt(it))} else emptyList()
  val w=f(r.activity.window.decorView).single(); println("WEB lp=${w.layoutParams.width}x${w.layoutParams.height} size=${w.width}x${w.height}"); assertEquals(-1,w.layoutParams.height); } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h2600dp-mdpi")
class UiTestWideSet:UiBase(){ @Test fun columns(){ ready(); r.runOnUiThread{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); shot("WIDE_set")
  fun b(t:String)=r.onAllNodesWithText(t).onFirst().fetchSemanticsNode().boundsInRoot
  println("WIDE lang=${b("언어 · Language")} reason=${b("기본 추론 강도")}"); assertTrue(b("기본 추론 강도").left>b("언어 · Language").left+400)
  r.runOnUiThread{ vm.screen=Screen.MEMORY }; r.waitForIdle(); shot("WIDE_mem"); r.runOnUiThread{ vm.screen=Screen.ABOUT }; r.waitForIdle(); Thread.sleep(500); wait{true}; shot("WIDE_about") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w800dp-h1280dp-port-xhdpi")
class UiTestTurn:UiBase(){ @Test fun keepsText(){ ready(); r.runOnUiThread{ vm.screen=Screen.MEMORY }; r.waitForIdle(); r.onNodeWithText("기억할 내용").performTextInput("draft-x"); r.onNodeWithText("draft-x").assertExists()
  org.robolectric.RuntimeEnvironment.setQualifiers("w1280dp-h800dp-land-xhdpi"); r.runOnUiThread{ r.activity.onConfigurationChanged(r.activity.resources.configuration); r.activity.window.decorView.requestLayout() }; r.waitForIdle(); println("TURN w=${r.activity.window.decorView.width}"); r.onNodeWithText("draft-x").assertExists() } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestAudit30:UiBase(){
  @Test fun sameModelTwice(){ ready(); r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini:online"); vm.selectModel("openai/gpt-4o-mini") }; println("A30 recent=${vm.settings.recentModels}")
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick(); r.waitForIdle(); r.onNodeWithText("최근 사용").assertExists(); println("A30 dup ok") }
  @Test fun lateCost(){ ready(); r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel="openai/gpt-4o-mini",autoFallback=false) }; vm.input="LATECUT"; vm.send() }; wait{ !vm.busy && vm.current.messages.size>=2 }; assertNotNull(vm.current.messages.last().error)
    repeat(28){ Thread.sleep(1000); org.robolectric.shadows.ShadowLooper.idleMainLooper(1,java.util.concurrent.TimeUnit.SECONDS) }; assertEquals(0.0,vm.usage.total,0.0)
    val b=vm.balance!!.remaining; r.runOnUiThread{ vm.onResume() }; try{ wait{ vm.usage.total>0 } }catch(e:Throwable){}; println("A30 late usage=${vm.usage.total} bal=$b->${vm.balance!!.remaining}"); assertEquals(0.03,vm.usage.total,1e-9)
    r.runOnUiThread{ vm.onResume() }; Thread.sleep(1500); wait{true}; assertEquals(0.03,vm.usage.total,1e-9) }
}
