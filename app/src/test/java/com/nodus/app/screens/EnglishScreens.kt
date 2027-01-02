package com.nodus.app
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.Segment
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File
open class EnglishBase(val p:String):UiBase() {
  val han=Regex("[가-힣]+.*"); val mock=setOf("값","굵게 그리고 code 링크","둘","스택 실행 방지","제목","하나","항목"); val found=sortedSetOf<String>(); val seen=mutableSetOf<String>()
  fun scan(where:String){ r.waitForIdle()
    r.onAllNodes(SemanticsMatcher("all"){true},useUnmergedTree=true).fetchSemanticsNodes(false).forEach{ n-> val c=n.config
      val t=c.getOrElse(SemanticsProperties.Text){emptyList()}.map{it.text}+c.getOrElse(SemanticsProperties.ContentDescription){emptyList()}+listOfNotNull(c.getOrNull(SemanticsProperties.EditableText)?.text,c.getOrNull(SemanticsActions.OnClick)?.label,c.getOrNull(SemanticsActions.OnLongClick)?.label)
      seen+=t; t.filter{ han.containsMatchIn(it) && it!="한국어" && it!="언어 · Language" && it !in mock }.forEach{ found+="$where: $it" } }
    shot("$p$where") }
  fun alertEn(where:String){ r.waitForIdle(); val m=vm.alert?.message ?: error("no alert $where"); println("ALERT $where: $m"); if(han.containsMatchIn(m)) found+="$where: $m"; scan(where); r.runOnUiThread{ vm.alert=null } }
  fun click(d:String){ r.onAllNodesWithContentDescription(d,useUnmergedTree=true).onFirst().performClick(); r.waitForIdle() }
  fun say(t:String){ r.runOnUiThread{ vm.input=t; vm.send() }; wait{ !vm.busy && !vm.preparing } }
  fun walk(){
    ready(); r.runOnUiThread{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("설정").assertExists(); r.onNodeWithText("English").performClick(); r.waitForIdle(); r.onNodeWithText("Settings").assertExists()
    r.runOnUiThread{ vm.updateSettings{ AppSettings(language="EN",apiKey="GOODKEY",githubToken="GHTOK",githubRepo="o/r",primaryModel="openai/gpt-4o-mini",fallbackModel="openai/gpt-4o",anthropicKey="sk-ant-zzzz",strictMode=true) } }; r.waitForIdle(); scan("set1")
    for((i,x) in listOf(Triple("ANY","OFF","OFF"),Triple("NO_RETENTION","ALWAYS","ALWAYS"),Triple("NO_TRAINING","AUTO","AUTO")).withIndex()){ r.runOnUiThread{ vm.updateSettings{ it.copy(dataPolicy=x.first,webSearch=x.second,promptCache=x.third,primaryModel=listOf("none/none","anthropic/claude-opus-5.6","openai/gpt-4o-mini")[i],mode=PresetMode.entries[i].name,promptOverrides=if(i==1) mapOf("CODE" to "x") else emptyMap()) } }; scan("set2$i") }
    r.runOnUiThread{ vm.updateSettings{ it.copy(apiKey="",anthropicKey="") } }; scan("set3"); r.runOnUiThread{ vm.updateSettings{ it.copy(apiKey="GOODKEY") } }
    r.runOnUiThread{ vm.updatePersonalization{ Personalization(memories=listOf(MemoryItem(id="m1",text="mem")),formatChips=listOf("음슴체/간결체")) }; vm.screen=Screen.MEMORY }; r.waitForIdle(); r.onNodeWithText("Show final prompt").performScrollTo().performClick(); scan("mem"); click("Edit"); scan("memedit"); r.onNodeWithText("Cancel").performClick()
    r.runOnUiThread{ vm.screen=Screen.ABOUT }; scan("about"); r.runOnUiThread{ vm.screen=Screen.CHAT; vm.newChat() }; scan("empty")
    say("Explain the main function"); wait{ vm.usage.total>0 }; scan("chat"); click("Escalate"); scan("esc"); r.onNodeWithText("Choose a model").performClick(); scan("escpick"); r.runOnUiThread{ vm.newChat() }; r.waitForIdle()
    say("/hex 0x401156"); say("/hex zz"); say("/offset 0x10 0x30"); say("/offset"); say("/memory"); say("/memory heap"); say("/nc x"); say("/nc 127.0.0.1 1"); scan("cmd"); vm.current.messages.forEach{ println("CMD "+it.content) }
    say("/nc 127.0.0.1 ${com.nodus.app.net.mockPort} GET / HTTP/1.0\\r\\n\\r\\n"); scan("nc")
    say("refuse"); scan("refuse"); r.runOnUiThread{ vm.input="long"; vm.send() }; wait{ vm.current.messages.last().content.contains("word5") }; scan("stream"); click("Stop"); wait{ !vm.busy && !vm.preparing }; scan("stopped"); r.onNodeWithText("Stopped").assertExists()
    say("ONCE q"); say("ONCE q"); scan("fail")
    r.runOnUiThread{ vm.updateSettings{ it.copy(budgetLock=true,dailyLimit=0.0001) }; vm.input="x"; vm.send() }; alertEn("limit"); r.runOnUiThread{ vm.updateSettings{ it.copy(budgetLock=false) } }
    r.runOnUiThread{ vm.updateSettings{ it.copy(apiKey="") }; vm.input="x"; vm.send() }; alertEn("nokey"); r.runOnUiThread{ vm.updateSettings{ it.copy(apiKey="GOODKEY") } }
    r.runOnUiThread{ vm.attach(listOf(android.net.Uri.fromFile(File("/none")))) }; wait{ vm.alert!=null }; alertEn("attach")
    r.runOnUiThread{ vm.input="This is a fairly long text, please explain in detail. ".repeat(30)+"\n\n\n\n"; vm.compressAndSend() }; wait{ !vm.busy && !vm.preparing }; scan("compress")
    click("Attach file"); r.runOnUiThread{ vm.input="" }; click("OCR scan"); scan("ocr"); r.runOnUiThread{ vm.newChat(true) }; r.waitForIdle(); scan("temp")
    click("Switch mode"); scan("mode"); r.onAllNodesWithText("Deep research").onFirst().performClick(); click("Switch model"); scan("model")
    r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("qqqq"); scan("modelnone"); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("mythos"); scan("modellock"); r.runOnUiThread{ vm.newChat() }
  }
  fun walk2(){
    ready(); r.runOnUiThread{ vm.updateSettings{ AppSettings(language="EN",apiKey="GOODKEY",githubToken="GHTOK",githubRepo="o/r",primaryModel="openai/gpt-4o-mini") }; vm.newChat() }; say("hello"); 
    r.runOnUiThread{ vm.branchFrom(vm.current.messages[0]) }; assertTrue(vm.current.title,vm.current.title.endsWith("(branch)")); r.runOnUiThread{ vm.send() }; wait{ !vm.busy && !vm.preparing }; val first=vm.current; r.runOnUiThread{ vm.updateSettings{ it.copy(language="KO") }; vm.branchFrom(first.messages[0]) }; assertTrue(vm.current.title,vm.current.title.endsWith("hello (분기)")); r.runOnUiThread{ vm.updateSettings{ it.copy(language="EN") } ; vm.input=""; vm.openSession(first.id) }
    r.runOnUiThread{ vm.openArtifact(Segment.Code("c","int a;\u202E",true)) }; scan("view"); r.onNodeWithText("Edit").performClick(); scan("edit"); r.onAllNodesWithText("Web/3D preview").onFirst().performClick(); scan("preview")
    r.runOnUiThread{ vm.artifact!!.insert("x"); vm.pushArtifact() }; scan("push")
    r.runOnUiThread{ vm.github.push?.let{ d-> d.changePath("bad//"); } }; r.onNodeWithText("Commit and push").performClick(); scan("pusherr"); r.onNodeWithText("Cancel").performClick(); r.runOnUiThread{ vm.closeArtifact() }
    if(p!="ET") click("Chat list"); scan("hist"); r.onAllNodesWithContentDescription("Chat menu").onFirst().performClick(); scan("histmenu"); r.onNodeWithText("Delete").performClick(); scan("histdel"); r.onNodeWithText("Cancel").performClick()
    val f=File(r.activity.cacheDir,"b.json"); r.runOnUiThread{ vm.exportBackup(android.net.Uri.fromFile(f),false) }; wait{ vm.alert!=null }; alertEn("export"); r.runOnUiThread{ vm.importBackup(android.net.Uri.fromFile(f)) }; wait{ vm.alert!=null }; alertEn("import"); f.writeText("x"); r.runOnUiThread{ vm.importBackup(android.net.Uri.fromFile(f)) }; wait{ vm.alert!=null }; alertEn("badimport")
    val svc=org.robolectric.Robolectric.buildService(GenerationService::class.java).create().startCommand(0,1).get(); val n=org.robolectric.Shadows.shadowOf(svc).lastForegroundNotification; println("NOTI ${n.extras}")
    // 시스템 설정을 따를 때 기기 언어가 바뀌면 화면도 바로 바뀐다. 저장한 뒤 다시 열어도 유지된다.
    r.runOnUiThread{ vm.updateSettings{ it.copy(language="AUTO") }; vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("설정").assertExists(); r.onNodeWithText("시스템 설정").assertExists(); testDevice=java.util.Locale.US; try{ r.runOnUiThread{ r.activity.onConfigurationChanged(r.activity.resources.configuration) }; r.waitForIdle(); r.onNodeWithText("Settings").assertExists() } finally{ testDevice=java.util.Locale.KOREA }
    r.runOnUiThread{ vm.updateSettings{ it.copy(language="EN") }; Language.use(AppLanguage.KO); println("RAW same=${vm.getApplication<android.app.Application>()===r.activity.application} "+vm.getApplication<android.app.Application>().getSharedPreferences("nodus",0).all.toString().take(300)+" // "+r.activity.application.getSharedPreferences("nodus",0).all.toString().take(200)); println("L0 ${vm.settings.language} ${Language.english}"); val v=ChatViewModel(r.activity.application); println("L1 ${v.settings.language} ${Language.english} "+File(r.activity.dataDir,"shared_prefs/nodus.xml").exists()) }; println("L2 ${Language.english}"); assertTrue("언어 유지",Language.english)
  }
  @After fun report(){ Language.use(AppLanguage.KO); println("SEEN ${seen.size}"); found.forEach{ println("HANGUL $it") }; assertTrue("한글 ${found.size}개",found.isEmpty()) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestEnPhone:EnglishBase("EP") { @Test fun a()=walk() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestEnPhone2:EnglishBase("EP") { @Test fun b()=walk2() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class UiTestEnTablet:EnglishBase("ET") { @Test fun a()=walk() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class UiTestEnTablet2:EnglishBase("ET") { @Test fun b()=walk2() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h5200dp-hdpi")
class UiTestEnTall:EnglishBase("EZ") { @Test fun a()=walk() }
