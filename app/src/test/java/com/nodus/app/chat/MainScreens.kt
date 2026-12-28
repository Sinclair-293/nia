package com.nodus.app
import android.graphics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
abstract class UiBase {
  @get:Rule val r = createAndroidComposeRule<MainActivity>()
  val vm get() = androidx.lifecycle.ViewModelProvider(r.activity)[ChatViewModel::class.java]
  fun shot(n:String){ r.waitForIdle()
    val roots=org.robolectric.util.ReflectionHelpers.getField<List<android.view.View>>(org.robolectric.util.ReflectionHelpers.callStaticMethod<Any>(Class.forName("android.view.WindowManagerGlobal"),"getInstance"),"mViews")
    val d=roots[0]; val b=Bitmap.createBitmap(d.width,d.height,Bitmap.Config.ARGB_8888); r.runOnUiThread{ val c=Canvas(b); roots.forEach{v-> val p=v.layoutParams as android.view.WindowManager.LayoutParams; c.save(); if(v!==d) c.translate(p.x.toFloat(),p.y.toFloat()); v.draw(c); c.restore()} }
    File("$OUT/shots/$n.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)} }
  fun wait(c:()->Boolean){ r.waitUntil(15000){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); c() }; r.waitForIdle() }
  fun type(t:String)=r.onNode(hasSetTextAction() and hasContentDescription("메시지")).performTextReplacement(t)
  fun send(t:String){ type(t); r.onNodeWithContentDescription("전송").performClick() }
  /** 앱 전체 잠금으로 화면을 덮는다. */
  fun cover(){ r.runOnUiThread{ vm.changeLock{ it.copy(wholeApp=true) } }; wait{ vm.lock.rules.wholeApp }; com.nodus.app.data.testAuth.pass=false; r.runOnUiThread{ vm.lock.lock() }; r.waitForIdle(); assertTrue(vm.covered) }
  fun uncover(){ com.nodus.app.data.testAuth.pass=true; r.runOnUiThread{ vm.unlock() }; wait{ !vm.covered } }
  fun ready(){ try{ wait{ vm.catalog.size>=368 && !vm.loadingModels } }catch(e:Throwable){ println("READYFAIL port=${com.nodus.app.net.mockPort} size=${vm.catalog.size} loading=${vm.loadingModels} alert=${vm.alert?.message} busy=${vm.busy} err=${vm.modelsError}"); println(Thread.getAllStackTraces().filter{ it.value.any{ f-> "nodus" in f.className||"okhttp" in f.className } }.map{ it.key.name+": "+it.value.take(12).joinToString(" < ") }.joinToString("\n")); throw e }; r.runOnUiThread{ vm.updateSettings{ it.copy(apiKey="GOODKEY") }; vm.refreshBalance() }; wait{ vm.balance!=null } }

  fun log()=File(MockServer.log).readLines().count{it.startsWith("POST") && it.contains("refuse")}
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestDesign:UiBase() {
  @Test fun design(){
    ready(); r.onNodeWithText("$4.82 / 오늘 $0.00").assertExists()
    r.onNodeWithContentDescription("모드 전환",useUnmergedTree=true).performClick(); shot("1mode"); r.onNodeWithText("코딩/개발 아키텍트").performClick(); assertEquals("CODE", vm.settings.mode)
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick()
    r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("gpt 4o mini"); shot("2model"); r.onNodeWithText("openai/gpt-4o-mini").performClick()
    assertEquals("openai/gpt-4o-mini", vm.settings.primaryModel); r.waitForIdle()
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick(); r.onNodeWithText("최근 사용").assertExists(); shot("3recent"); r.runOnUiThread{ r.activity.onBackPressedDispatcher }
    r.onAllNodes(hasText("openai/gpt-4o-mini")).onFirst().performClick()
    send("/hex 4198742"); send("/offset 0x7ffff7dc0000 0x7ffff7e12290"); assertEquals(0.0, vm.usage.total, 0.0)
    send("main 함수를 분석해줘"); wait{ vm.streamingSessionId==null && vm.usage.total>0 }
    println(vm.current.messages.last().let{ "${it.outputTokens} ${it.seconds} ${com.nodus.app.logic.telemetry(it)}" }); shot("4chat")
    r.onNodeWithText("Caerbannog").performTouchInput{ longClick() }; assertFalse(vm.covered); r.onNodeWithText("요일",substring=true).assertDoesNotExist(); r.onNodeWithText("roulette").assertDoesNotExist(); cover(); shot("5cover")
    r.runOnUiThread{ vm.alert=Alert("숨김") }; r.onNodeWithText("숨김").assertDoesNotExist()
    uncover(); r.onNodeWithText("숨김").assertExists(); r.onNodeWithText("확인").performClick()
    r.onNodeWithContentDescription("설정").performClick(); shot("6settings"); r.onNodeWithContentDescription("뒤로").performClick()
    r.onNodeWithContentDescription("대화 목록").performClick(); shot("7drawer")
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestBackend:UiBase() {
  @Test fun backend(){
    ready(); println("START ${vm.usage} sessions=${vm.sessions.size}"); val t0=vm.usage.total; val posts=log(); send("refuse"); wait{ vm.streamingSessionId==null && vm.current.messages.size==3 }
    println("END ${vm.usage} posts=${log()-posts}"); assertEquals(1.2, vm.usage.total-t0, 1e-9)
    r.runOnUiThread{ vm.updateSettings{ it.copy(budgetLock=true) } }; send("x"); assertTrue(vm.alert!!.message.startsWith("설정한 사용 한도($1.00)")); shot("8limit")
    r.runOnUiThread{ vm.alert=null; vm.updateSettings{ it.copy(budgetLock=false) } }
    send("/기억해 heap"); assertEquals("heap", vm.personalization.memories.single().text)
    send("long"); wait{ vm.current.messages.last().content.contains("word5") }; r.onNodeWithContentDescription("중단").performClick(); wait{ vm.streamingSessionId==null }
    println(com.nodus.app.logic.telemetry(vm.current.messages.last())); wait{ org.robolectric.shadows.ShadowLooper.idleMainLooper(1,java.util.concurrent.TimeUnit.SECONDS); vm.current.messages.last().cost==0.02 }
    val s=vm.current; Thread.sleep(400); var again:ChatViewModel?=null; r.runOnUiThread{ again=ChatViewModel(r.activity.application) }; val dir=File(r.activity.filesDir,"sessions"); try{ wait{ again!!.sessions.isNotEmpty() } }catch(e:Throwable){ println("AFTER "+dir.listFiles()?.map{it.name+":"+it.length()}+" dec="+dir.listFiles()?.map{ com.nodus.app.data.Backup.decodeSession(it.readText())?.id }); throw e }; assertEquals(s, again!!.sessions.single{it.id==s.id})
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestEditor:UiBase() {
  fun posts()=File(MockServer.log).readLines().filter{it.startsWith("POST")}
  fun open(lang:String,code:String)=r.runOnUiThread{ vm.openArtifact(com.nodus.app.logic.Segment.Code(lang,code,true)) }
  fun editor()=r.onNodeWithContentDescription("코드 편집기")
  fun web():android.webkit.WebView { var w:android.webkit.WebView?=null; fun f(v:android.view.View){ if(v is android.webkit.WebView) w=v; if(v is android.view.ViewGroup) for(i in 0 until v.childCount) f(v.getChildAt(i)) }; r.waitForIdle(); r.runOnUiThread{ f(r.activity.window.decorView) }; return w!! }
  fun shadow(w:android.webkit.WebView)=org.robolectric.Shadows.shadowOf(w)
  @Test fun editor_(){
    ready(); val code=(1..60).joinToString("\n"){ if(it==3) "def f(b): return b[9]  # a long comment line that must scroll sideways and never wrap" else "x$it = $it" }
    open("python",code); listOf("코드 보기","직접 편집","웹/3D 미리보기","채팅에 첨부").forEach{ r.onNodeWithText(it).assertExists() }; r.onNodeWithText("콘솔 실행").assertDoesNotExist(); shot("A1view")
    r.onNodeWithText("직접 편집").performClick(); editor().performClick(); editor().performTextInputSelection(androidx.compose.ui.text.TextRange(0)); shot("A2edit")
    r.onNodeWithText("Tab").performClick(); r.onNodeWithText("{").performClick(); assertTrue(vm.artifact!!.code.startsWith("    {x1")); r.onNodeWithText("python (수정됨)").assertExists()
    r.onNodeWithContentDescription("실행 취소").performClick(); assertTrue(vm.artifact!!.code.startsWith("    x1")); r.onNodeWithContentDescription("다시 실행").performClick(); assertTrue(vm.artifact!!.code.startsWith("    {x1"))
    editor().performTextReplacement("print(\"EDITED\")\nf([1])")
    r.onNodeWithContentDescription("코드 복사").performClick(); assertEquals("print(\"EDITED\")\nf([1])", (r.activity.getSystemService("clipboard") as android.content.ClipboardManager).primaryClip!!.getItemAt(0).text.toString())
    r.runOnUiThread{ vm.closeArtifact() }
    open("python",code); assertTrue("edits kept on reopen", vm.artifact!!.code.contains("EDITED"))
    r.runOnUiThread{ vm.input="이거 봐줘" }; r.onNodeWithText("채팅에 첨부").performClick(); assertNull(vm.artifact); assertEquals("이거 봐줘\n\n```python\nprint(\"EDITED\")\nf([1])\n```\n", vm.input); shot("A5attach")
    type("Segmentation fault (core dumped)"); r.onNode(hasTextExactly("에러 분석")).performClick(); wait{ vm.streamingSessionId==null }; assertTrue(posts().last{it.contains("Segmentation")}.contains("근본 원인을 1줄로 요약")); assertEquals("", vm.input)
  }
  @Test fun preview(){
    ready(); open("html","<h1>OLD</h1>"); r.onNodeWithText("직접 편집").performClick(); editor().performTextReplacement("<h1>NEW</h1>")
    r.onNodeWithText("웹/3D 미리보기").performClick(); val d=shadow(web()).lastLoadDataWithBaseURL.data; assertTrue(d.contains("NEW") && !d.contains("OLD"))
    r.onNodeWithContentDescription("Download 폴더에 저장").performClick(); wait{ org.robolectric.shadows.ShadowToast.getTextOfLatestToast()!=null }; println("TOAST "+org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
  }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class UiTestTablet:UiBase() {
  @Test fun wide(){
    ready(); r.onNodeWithText("새 대화").assertIsDisplayed(); r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini") }
    send("main 분석"); wait{ vm.streamingSessionId==null && vm.usage.total>0 }; shot("T1chat")
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick()
    r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("mythos"); shot("T2lock")
    r.onNodeWithText("anthropic/claude-mythos-5.2").performClick(); assertEquals("openai/gpt-4o-mini", vm.settings.primaryModel); r.onAllNodesWithContentDescription("사용 불가",useUnmergedTree=true).assertCountEquals(3)
    r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("gpt-4o-mini"); r.onNode(hasText("openai/gpt-4o-mini") and hasClickAction() and hasAnyAncestor(isPopup())).performClick(); r.waitForIdle()
    r.onAllNodesWithText("Artifacts 열기").onFirst().performClick(); r.onNodeWithText("직접 편집").performClick(); r.onNode(hasTextExactly("에러 분석")).assertIsDisplayed(); shot("T3split")
    r.onNodeWithContentDescription("닫기").performClick(); r.onNodeWithContentDescription("대화 목록").performClick(); r.onNodeWithText("새 대화").assertDoesNotExist()
    r.onNodeWithContentDescription("설정").performClick(); shot("T4settings")
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w800dp-h1280dp-port-xhdpi")
class UiTestPortrait:UiBase() {
  @Test fun icon(){ val b=Bitmap.createBitmap(1100,300,Bitmap.Config.ARGB_8888); val c=Canvas(b); c.drawColor(0xff555555.toInt())
    val d=r.activity.getDrawable(R.mipmap.ic_launcher) as android.graphics.drawable.AdaptiveIconDrawable; assertNotNull(d.monochrome); var x=10
    for(z in listOf(280,190,96)){ d.setBounds(x,10,x+z,10+z); d.draw(c); x+=z+20 }
    val n=r.activity.getDrawable(R.drawable.ic_notification)!!; for(z in listOf(240,72,48)){ n.setBounds(x,10,x+z,10+z); n.draw(c); x+=z+10 }
    File("$OUT/shots/icon.png").outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)} }
  @Test fun portrait(){ ready(); r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini") }; send("main 분석"); wait{ vm.streamingSessionId==null && vm.usage.total>0 }; shot("T5port"); r.onNodeWithContentDescription("대화 목록").performClick(); r.onNodeWithText("새 대화").assertIsDisplayed() }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestCompress:UiBase() {
  fun posts()=File(MockServer.log).readLines().filter{it.startsWith("POST")&&it.contains("CMPTEST")}.drop(base)
  var base=0
  @Test fun compress(){
    ready(); base=posts().size; val long="CMPTEST 안녕하세요 혹시 괜찮으시다면 주소 0x401156 부분을 자세하게 설명해 주시면 정말 감사하겠습니다. ".repeat(4)
    type(long); shot("C1input"); r.onNodeWithText("압축 전송").performClick(); wait{ !vm.busy && vm.current.messages.size==3 }
    val m=vm.current.messages; println("NOTICE ${m[0].content} total=${vm.usage.total}"); assertEquals("CMPTEST 0x401156 설명", m[1].content); assertEquals(long.trim(), m[1].original); assertEquals("",vm.input)
    assertEquals(2, posts().size); assertTrue(!posts()[1].contains("감사하겠습니다")); assertEquals(0.601, vm.usage.total, 1e-9); shot("C2sent")
    r.onNodeWithText("압축본 · 원문 보기").performScrollTo().performClick(); r.onNodeWithText(long.trim()).assertExists()
    type(long.replace("CMPTEST","CMPTEST BADCOMP")); r.onNodeWithText("압축 전송").performClick(); wait{ !vm.busy && vm.current.messages.size==6 }; println("NOTICE ${vm.current.messages[3].content}"); assertTrue(vm.current.messages[4].content.contains("감사하겠습니다"))
    type(long.replace("CMPTEST","CMPTEST SLOWCOMP")); r.onNodeWithText("압축 전송").performClick(); wait{ vm.compressing }; r.onNodeWithContentDescription("중단").performClick(); wait{ !vm.busy && !vm.preparing }; assertTrue(vm.input.contains("SLOWCOMP")); assertEquals(6, vm.current.messages.size)
  }
}

abstract class GitHubBase:UiBase() {
  fun puts()=File(MockServer.log).readLines().filter{it.startsWith("PUT ")}.map{ it.removePrefix("PUT ").substringBefore(" {") to com.google.gson.JsonParser.parseString(it.substring(it.indexOf('{'))).asJsonObject }
  fun body(p:Pair<String,com.google.gson.JsonObject>)=String(java.util.Base64.getDecoder().decode(p.second["content"].asString))
  fun remote(path:String,t:String){ var e:Throwable?=null; val th=Thread{ try{ val c=java.net.URL("http://127.0.0.1:${com.nodus.app.net.mockPort}/ext/$path").openConnection() as java.net.HttpURLConnection; c.requestMethod="PUT"; c.doOutput=true; c.outputStream.write("{\"t\":\"$t\"}".toByteArray()); check(c.responseCode==200) }catch(x:Throwable){e=x} }; th.start(); th.join(); e?.let{throw it} }
  fun toast()=org.robolectric.shadows.ShadowToast.getTextOfLatestToast()
  fun editor()=r.onNodeWithContentDescription("코드 편집기")
  fun pick(q:String,name:String){ r.onNodeWithContentDescription("GitHub").performClick(); wait{ vm.github.loadedFrom!=null }; r.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement(q); r.onNode(hasText(name) and hasClickAction() and !hasSetTextAction()).performClick(); println("CLICKED"); wait{ vm.github.file!=null || vm.github.fileError!=null } }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestGitHub:GitHubBase() {
  @Test fun github(){
    ready(); r.onNodeWithContentDescription("GitHub").performClick(); r.onNodeWithText("GitHub 토큰과 저장소를 먼저 설정하세요.").assertExists(); r.onNodeWithText("설정 열기").performClick()
    r.onNodeWithText("Personal Access Token").performScrollTo().performTextInput("BADTOK"); r.onNodeWithText("저장소 (owner/repo)").performTextInput("https://github.com/me/app"); r.onNodeWithText("저장 및 연결 확인").performScrollTo().performClick(); wait{ vm.github.error!=null }; println("ERR ${vm.github.error}"); assertEquals("me/app",vm.settings.githubRepo); assertEquals("main",vm.settings.githubBranch)
    r.onNode(hasText("토큰 등록됨",substring=true)).performTextInput("GHTOK"); r.onNodeWithText("저장 및 연결 확인").performClick(); wait{ vm.github.loadedFrom!=null }; r.onNodeWithText("연결됨 · 파일 5개").performScrollTo().assertExists(); shot("G1settings")
    assertEquals("GHTOK", com.nodus.app.data.PrefsStore(r.activity).settings.githubToken); r.onNodeWithContentDescription("뒤로").performClick()
    pick("a.out","a.out"); assertEquals("UTF-8 텍스트 파일만 열 수 있습니다.", vm.github.fileError); r.runOnUiThread{ vm.github.closeSheet() }
    pick("","exploit.py"); shot("G2sheet"); r.onNodeWithText("Artifacts에서 열기").performClick(); r.waitForIdle()
    r.onNodeWithText("직접 편집").performClick(); r.onNodeWithText("GitHub Push").performClick(); r.onNodeWithText("커밋 및 푸시").performClick(); r.onNodeWithText("변경된 내용이 없습니다.").assertExists(); r.onNodeWithText("취소").performClick()
    editor().performTextReplacement("print(2)\n"); shot("G3editor"); r.onNodeWithText("GitHub Push").performClick(); shot("G4push"); r.onNodeWithText("Update exploit.py via Caerbannog").assertExists(); r.onNodeWithText("커밋 및 푸시").performClick(); wait{ vm.github.push==null }
    println("TOAST ${toast()}"); assertEquals("푸시 완료: exploit.py (abcdef1)", toast()); puts().single().let{ assertEquals("src/exploit.py",it.first); assertEquals("print(2)\n",body(it)); assertEquals("main",it.second["branch"].asString) }; assertFalse(vm.artifact!!.modified)
    editor().performTextReplacement("print(3)\n"); r.onNodeWithText("GitHub Push").performClick(); r.onNodeWithText("커밋 및 푸시").performClick(); wait{ vm.github.push==null }; assertEquals("second push uses new sha",2,puts().size)
    remote("src/exploit.py","remote"); editor().performTextReplacement("print(4)\n"); r.onNodeWithText("GitHub Push").performClick(); r.onNodeWithText("커밋 및 푸시").performClick(); wait{ vm.github.push?.question!=null && !vm.github.push!!.busy }; assertTrue(vm.github.push!!.conflict); shot("G5conflict"); r.onNodeWithText("덮어쓰기").performClick(); wait{ vm.github.push==null }; assertEquals("print(4)\n",body(puts().last()))
    remote("src/exploit.py","remote2"); editor().performTextReplacement("mine"); r.onNodeWithText("GitHub Push").performClick(); r.onNodeWithText("커밋 및 푸시").performClick(); wait{ vm.github.push?.conflict==true && !vm.github.push!!.busy }; r.onNodeWithText("수정본을 버리고 최신 파일 열기").performClick(); wait{ vm.github.push==null }; assertEquals("remote2",vm.artifact!!.code)
    r.runOnUiThread{ vm.closeArtifact() }; pick("win","win.c"); r.onNodeWithText("Artifacts에서 열기").performClick(); r.waitForIdle(); assertEquals("int main(){\n  return 0;\n}\n",vm.artifact!!.code); r.onNodeWithText("직접 편집").performClick(); editor().performTextReplacement("int x;\nint y;\n"); r.runOnUiThread{ vm.closeArtifact() }
    pick("win","win.c"); r.onNodeWithText("Artifacts에서 열기").performClick(); r.waitForIdle(); assertEquals("unpushed edits kept","int x;\nint y;\n",vm.artifact!!.code); r.onNodeWithText("GitHub Push").performClick(); r.onNodeWithText("커밋 및 푸시").performClick(); wait{ vm.github.push==null }; assertEquals("int x;\r\nint y;\r\n",body(puts().last())); r.runOnUiThread{ vm.closeArtifact() }
  }
  @Test fun ask(){
    ready(); r.runOnUiThread{ vm.saveGitHub("GHTOK","me/app","main") }; wait{ vm.github.loadedFrom!=null }; pick("main activity","MainActivity.kt"); println("PICKED"); r.waitForIdle(); println("IDLE"); r.onNodeWithText("이 파일로 AI 질문").performClick(); wait{ vm.pending.isNotEmpty() && !vm.attaching }; assertFalse(vm.github.sheetOpen); shot("G6ask")
    send("리팩토링"); wait{ !vm.busy && vm.current.messages.size==2 }; val p=File(MockServer.log).readLines().last{it.startsWith("POST")}; assertTrue(p.contains("MainActivity.kt\\n```kt\\nclass A"))
    r.runOnUiThread{ vm.openArtifact(com.nodus.app.logic.Segment.Code("kotlin","class B\nclass C",true)) }; r.onNodeWithText("GitHub Push").performClick(); assertEquals("app/src/main/java/com/nodus/app/ui/MainActivity.kt",vm.github.push!!.path)
    val n=puts().size; r.onNodeWithText("커밋 및 푸시").performClick(); wait{ vm.github.push?.question!=null && !vm.github.push!!.busy }; println("Q ${vm.github.push!!.question}"); assertEquals("asks first",n,puts().size); assertFalse(vm.github.push!!.conflict)
    r.onNodeWithContentDescription("파일 경로").performTextReplacement("../../user"); r.onNodeWithText("커밋 및 푸시").performClick(); assertTrue(vm.github.push!!.error!!.startsWith("올바른 파일 경로")); r.onNodeWithContentDescription("파일 경로").performTextReplacement("new/B.kt"); r.onNodeWithText("커밋 및 푸시").performClick(); wait{ vm.github.push==null }
    puts().last().let{ assertEquals("new/B.kt",it.first); assertFalse(it.second.has("sha")); assertEquals("class B\nclass C\n",body(it)); assertEquals("Update B.kt via Caerbannog",it.second["message"].asString) }
  }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w832dp-h384dp-land-xhdpi")
class UiTestRobust:UiBase() {
  @Test fun robust(){
    ready(); val app=r.activity.application; val a=com.nodus.app.logic.Segment.Code("c","int a;",true); val b=com.nodus.app.logic.Segment.Code("c","int b;",true)
    r.runOnUiThread{ vm.openArtifact(a); vm.artifact!!.insert("EDIT"); vm.openArtifact(b); vm.openArtifact(a) }; assertEquals("EDITint a;",vm.artifact!!.code); r.waitForIdle(); shot("L1artifact")
    r.runOnUiThread{ vm.closeArtifact(); }
    r.runOnUiThread{ vm.input="쓰던 글"; vm.openRepoFile(com.nodus.app.logic.RepoFile(com.nodus.app.logic.RepoLink("me/app","main","x.py","s1"),"1\n")); vm.artifact!!.insert("NEW"); vm.saveDrafts(); vm.closeArtifact() }
    Thread.sleep(400); var v2:ChatViewModel?=null; r.runOnUiThread{ v2=ChatViewModel(app) }; wait{ v2!!.input=="쓰던 글" }
    r.runOnUiThread{ v2!!.openArtifact(a) }; assertEquals("EDITint a;",v2!!.artifact!!.code); assertTrue(v2!!.artifact!!.modified)
    r.runOnUiThread{ v2!!.openRepoFile(com.nodus.app.logic.RepoFile(com.nodus.app.logic.RepoLink("me/app","main","x.py","s2"),"2\n")) }; assertEquals("NEW1\n",v2!!.artifact!!.code); assertEquals("s1",v2!!.artifact!!.link!!.sha)
    r.runOnUiThread{ vm.openArtifact(com.nodus.app.logic.Segment.Code("c","x".repeat(25000),true)); vm.attachArtifactToChat() }; wait{ vm.pending.isNotEmpty() && vm.artifact==null }; assertEquals("쓰던 글",vm.input); shot("L2chat")
    val sh=org.robolectric.Shadows.shadowOf(app); while(sh.nextStartedService!=null){}; r.runOnUiThread{ vm.send() }; r.waitForIdle(); wait{ !vm.busy && vm.current.messages.size>=2 }; r.waitForIdle()
    assertEquals("com.nodus.app.GenerationService",sh.nextStartedService?.component?.className); assertEquals("com.nodus.app.GenerationService",sh.nextStoppedService?.component?.className)
    val svc=org.robolectric.Robolectric.buildService(GenerationService::class.java).create().startCommand(0,1).get(); assertNotNull(org.robolectric.Shadows.shadowOf(svc).lastForegroundNotification)
    r.onNodeWithContentDescription("설정").performClick(); shot("L3settings")
  }
}

abstract class ToolsBase(val p:String):UiBase() {
  fun serve(h:(java.net.Socket)->Unit)=java.net.ServerSocket(0,5,java.net.InetAddress.getByName("127.0.0.1")).also{ s-> Thread{ while(true) runCatching{ s.accept().use(h) } }.apply{isDaemon=true}.start() }
  fun posts()=File(MockServer.log).readLines().count{it.startsWith("POST") && it.contains("TOOLSQ$p")}
  fun last()=vm.current.messages.last()
  fun tools(){
    ready(); r.onNodeWithText("enter").assertExists(); r.onNodeWithContentDescription("전송").assertIsNotEnabled().assertHeightIsAtLeast(androidx.compose.ui.unit.Dp(48f)).assertWidthIsAtLeast(androidx.compose.ui.unit.Dp(56f)); r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini") }
    val srv=serve{ it.getOutputStream().write("== ROP warmup ==\r\nbuf @ 0x7fffffffe3a0\r\n> ".toByteArray()); val g=ByteArray(12); java.io.DataInputStream(it.getInputStream()).readFully(g); it.getOutputStream().write("got ".toByteArray()+g+"\n".toByteArray()) }
    send("/nc 127.0.0.1 ${srv.localPort} AAAAAAAA\\x96\\x11\\x40\\x00"); wait{ !vm.busy && !vm.preparing }; val out=last().content; println(out)
    assertTrue(out.contains("송신  12바이트") && out.contains("buf @ 0x7fffffffe3a0") && out.contains("got AAAAAAAA\\x96\\x11@\\x00") && out.endsWith("서버가 연결을 종료함")); assertEquals(0.0,vm.usage.total,0.0); shot("${p}1nc")
    val quiet=serve{ while(true){ it.getOutputStream().write(65); Thread.sleep(300) } }; send("/nc 127.0.0.1 ${quiet.localPort}"); wait{ last().content.contains("연결  127") }; r.onNodeWithContentDescription("중단").performClick(); wait{ !vm.busy && !vm.preparing }; assertTrue(last().content.takeLast(300), last().content.endsWith("중단됨"))
    send("/nc 127.0.0.1"); assertTrue(last().content.contains("사용법"))
    r.runOnUiThread{ vm.newChat() }
    send("TOOLSQ$p first"); wait{ !vm.busy && !vm.preparing }; assertEquals(1500,last().promptTokens); println(com.nodus.app.logic.telemetry(last())); wait{ vm.balance!=null }; Thread.sleep(500); r.waitForIdle(); assertEquals(4.22,vm.balance!!.remaining,1e-9)
    send("TOOLSQ$p second"); wait{ !vm.busy && !vm.preparing }; val original=vm.current; assertEquals(4,original.messages.size); val n=vm.sessions.size
    r.runOnUiThread{ vm.input="쓰던 글" }; r.runOnUiThread{ vm.branchFrom(original.messages[2]) }; assertEquals("TOOLSQ$p second\n\n쓰던 글",vm.input); assertEquals(2,vm.current.messages.size); assertEquals(n,vm.sessions.size); assertTrue(vm.current.title.endsWith("(분기)"))
    r.runOnUiThread{ vm.input="TOOLSQ$p second" }; wait{ true }; shot("${p}2branch")
    r.onAllNodes(hasScrollToIndexAction()).onLast().performScrollToIndex(0); r.onAllNodesWithContentDescription("수정/분기").onLast().performClick(); assertEquals("TOOLSQ$p first",vm.input); assertEquals(0,vm.current.messages.size)
    val before=posts(); send("TOOLSQ$p edited"); wait{ !vm.busy && !vm.preparing }; assertEquals(before+1,posts()); assertEquals(n+1,vm.sessions.size); assertEquals(original,vm.sessions.single{it.id==original.id}); assertEquals(2,vm.current.messages.size); assertTrue(vm.current.title.endsWith("(분기)"))
    val img=File(r.activity.cacheDir,"a.png"); img.outputStream().use{ Bitmap.createBitmap(40,20,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,it) }
    val sent=posts(); r.runOnUiThread{ vm.input="분석:"; vm.scanText(android.net.Uri.fromFile(img),false) }; assertTrue(vm.scanning); wait{ !vm.scanning }; println("OCR "+vm.input+" "+vm.alert); assertEquals("분석:\nmain:\n    puts(s);",vm.input); assertEquals(sent,posts())
    img.outputStream().use{ Bitmap.createBitmap(44,20,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,it) }; r.runOnUiThread{ vm.input=""; vm.scanText(android.net.Uri.fromFile(img),false) }; wait{ !vm.scanning }; assertEquals("오류: 권한 없음",vm.input); assertEquals(sent,posts()); println("KOREAN OK")
    r.runOnUiThread{ vm.scanText(android.net.Uri.fromFile(File("/nope.png")),true) }; wait{ !vm.scanning }; assertNotNull(vm.alert); println(vm.alert); r.onNodeWithText("확인").performClick()
    r.onNodeWithContentDescription("OCR 스캔").performClick(); r.onNodeWithText("갤러리에서 선택").assertExists(); shot("${p}3ocr"); r.onNodeWithText("카메라로 촬영").performClick()
    val i=org.robolectric.Shadows.shadowOf(r.activity).nextStartedActivity; println("INTENT "+i); if(i!=null){ assertEquals("android.media.action.IMAGE_CAPTURE",i.action); assertNotNull(i.clipData) }
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick(); r.onNodeWithText("최신순 정렬").performClick(); r.waitForIdle(); shot("${p}4models"); r.onNodeWithContentDescription("목록 새로고침").performClick(); wait{ !vm.loadingModels }; wait{ org.robolectric.shadows.ShadowToast.getTextOfLatestToast()?.startsWith("모델")==true }; println(org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestToolsPhone:ToolsBase("P") { @Test fun phone()=tools() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class UiTestToolsTablet:ToolsBase("Q") { @Test fun tablet()=tools() }

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestBranchFile:UiBase() {
  @Test fun file(){
    ready(); r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini") }; val f=File(r.activity.cacheDir,"n.c"); f.writeText("int x;"); r.runOnUiThread{ vm.attach(listOf(android.net.Uri.fromFile(f))) }; wait{ !vm.attaching && vm.pending.size==1 }
    val a=vm.pending.single(); val stored=File(r.activity.filesDir,"attachments/${a.id}"); assertTrue(stored.exists()); send("BRFILE"); wait{ vm.current.messages.size==2 && !vm.busy }; val first=vm.current
    r.onNodeWithContentDescription("수정/분기").performClick(); assertEquals(listOf(a),vm.pending); assertEquals("BRFILE",vm.input)
    r.onNode(hasSetTextAction() and hasContentDescription("메시지")).performTextInput("!"); assertEquals("cursor at end","BRFILE!",vm.input)
    r.runOnUiThread{ vm.saveDrafts() }; Thread.sleep(500); var again:ChatViewModel?=null; r.runOnUiThread{ again=ChatViewModel(r.activity.application) }; wait{ again!!.input=="BRFILE!" }; assertEquals(listOf(a),again!!.pending)
    r.runOnUiThread{ vm.detach(a) }; assertTrue("still used by original",stored.exists()); r.runOnUiThread{ vm.branchFrom(vm.current.messages.firstOrNull() ?: first.messages[0]) }
    r.runOnUiThread{ vm.deleteSession(first.id) }; assertFalse(stored.exists())
  }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestStop:ToolsBase("Z") {
  @Test fun slow(){ ready(); val q=serve{ Thread.sleep(60000) }; send("/nc 127.0.0.1 ${q.localPort}"); wait{ last().content.contains("연결  127") }; Thread.sleep(3500); wait{ !vm.busy && !vm.preparing }; println("SLOW "+last().content.lines().last()) }
  @Test fun stops(){ ready(); val q=serve{ while(true){ it.getOutputStream().write(65); Thread.sleep(20) } }; repeat(15){ i-> send("/nc 127.0.0.1 ${q.localPort}"); wait{ last().content.contains("연결  127") }; Thread.sleep(i*37L); r.onNodeWithContentDescription("중단").performClick(); wait{ !vm.busy && !vm.preparing }; assertEquals("중단됨",last().content.lines().last()) }; println("STOPS OK") }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestReasoning:UiBase() {
  fun last()=File(MockServer.log).readLines().filter{it.startsWith("POST")}
  fun go(t:String){ val n=vm.current.messages.size; send(t); wait{ !vm.busy && vm.current.messages.size==n+2 } }
  @Test fun effort(){
    ready(); r.runOnUiThread{ vm.selectModel("anthropic/claude-sonnet-5.6"); vm.updateSettings{ it.copy(dailyLimit=0.0,totalLimit=0.0) } }
    go("RSN one"); assertFalse(last().last().contains("\"reasoning\""))
    r.onNodeWithContentDescription("설정").performClick(); r.onNodeWithText("기본 추론 강도").performScrollTo(); r.onNodeWithText("주력 모델: 모델 기본값 (보통)").assertExists(); r.onNodeWithText("끄기").assertDoesNotExist(); r.onNodeWithText("매우 높음").assertExists(); r.runOnUiThread{ vm.updateSettings{ it.copy(reasoningEffort="NONE") } }
    r.onNodeWithText("주력 모델: 낮음 (끄기 미지원 모델)").assertExists(); r.onNodeWithText("예비 모델: 항상 켜짐 (조절 미지원)").performScrollTo().assertExists()
    r.onNodeWithText("낮음").assertIsSelected(); r.onNodeWithText("높음").performClick(); r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini") }; r.onNodeWithText("주력 모델: 추론 미지원").performScrollTo().assertExists(); r.onNodeWithText("높음").assertDoesNotExist(); shot("R0fixed"); r.runOnUiThread{ vm.selectModel("anthropic/claude-sonnet-5.6") }; r.onNodeWithText("높음").assertIsSelected(); r.onNodeWithText("주력 모델: 높음").performScrollTo().assertExists(); r.onNodeWithText("사용 한도").performScrollTo(); shot("R1effort")
    assertEquals("HIGH", com.nodus.app.data.PrefsStore(r.activity).settings.reasoningEffort); r.onNodeWithContentDescription("뒤로").performClick()
    go("RSN two"); assertTrue(last().last(), last().last().contains("\"reasoning\": {\"effort\": \"high\"}"))
    val n=last().size; go("RJCT"); assertEquals(n+2,last().size); assertFalse(last().last().contains("\"reasoning\"")); assertNull(vm.current.messages.last().error); assertTrue(vm.current.messages.last().content.isNotEmpty())
    go("THINKLEN"); assertTrue(vm.current.messages.last().error, vm.current.messages.last().error!!.startsWith("추론에 응답 토큰을 모두 써서")); r.waitForIdle(); shot("R2length")
  }
}

abstract class FollowBase(val p:String):UiBase() {
  fun posts()=File(MockServer.log).readLines().filter{it.startsWith("POST")}
  fun last()=vm.current.messages.last()
  fun tap(d:String)=r.onNodeWithContentDescription(d,useUnmergedTree=true).performClick()
  fun follow(){
    ready(); r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini") }; send("FOLLOW$p 질문"); wait{ !vm.busy && !vm.preparing }
    tap("다시 생성"); wait{ !vm.busy && !vm.preparing }; assertEquals(2,last().pages.size); assertEquals(2,vm.current.messages.size); r.onNodeWithText("2/2").assertExists()
    tap("이전 답변"); r.onNodeWithText("1/2").assertExists(); tap("다음 답변")
    tap("에스컬레이션"); r.waitForIdle(); shot("${p}F1menu"); r.onNodeWithText("에스컬레이션").performClick(); wait{ !vm.busy && !vm.preparing }
    assertEquals(3,last().pages.size); assertEquals("anthropic/claude-opus-5.6",last().model); assertEquals(1.8,vm.usage.total,1e-9); assertEquals("openai/gpt-4o-mini",vm.settings.primaryModel); shot("${p}F2done")
    val b=com.google.gson.JsonParser.parseString(posts().last().removePrefix("POST ")).asJsonObject; assertEquals("anthropic/claude-opus-5.6",b["model"].asString); assertEquals(listOf("system","user","assistant","user"),b["messages"].asJsonArray.map{it.asJsonObject["role"].asString}); assertTrue(b["messages"].asJsonArray.last().toString().contains("Verify its reasoning")); assertEquals("high",b["reasoning"].asJsonObject["effort"].asString); assertEquals(32000,b["max_tokens"].asInt); assertNull(b["models"]); assertEquals("AUTO",vm.settings.reasoningEffort); assertEquals(16000,vm.settings.maxTokens)
    val c0=vm.escalationCost("anthropic/claude-opus-5.6")!!; r.runOnUiThread{ vm.input="긴 글 ".repeat(3000) }; Thread.sleep(1500); r.waitForIdle(); assertEquals(c0,vm.escalationCost("anthropic/claude-opus-5.6")!!,1e-9); assertTrue(vm.requestTokens>3000); r.runOnUiThread{ vm.input=""; vm.updateSettings{ it.copy(escalationModel="none/none") } }; r.waitForIdle()
    tap("에스컬레이션"); r.waitForIdle(); r.onNodeWithText("목록에 없는 모델 · 설정에서 변경",useUnmergedTree=true).assertExists(); shot("${p}F1bad"); val n0=posts().size; r.onNodeWithText("에스컬레이션").performClick(); r.waitForIdle(); assertEquals(n0,posts().size); r.runOnUiThread{ vm.updateSettings{ it.copy(escalationModel="anthropic/claude-opus-5.6") } }; r.waitForIdle()
    val f=File(r.activity.filesDir,"sessions/${vm.current.id}.json"); wait{ f.exists() && com.nodus.app.data.Backup.decodeSession(f.readText())==vm.current }
    send("long"); wait{ last().content.contains("word5") }; tap("중단"); wait{ !vm.busy && !vm.preparing }; val cut=last(); val total=vm.usage.total
    r.onNodeWithText("이어서 생성").performClick(); wait{ !vm.busy && !vm.preparing }; assertNull(last().error); assertTrue(last().content.startsWith(cut.content) && last().content.length>cut.content.length); assertEquals(cut.outputTokens!!+321,last().outputTokens); assertEquals(cut.id,last().id)
    wait{ org.robolectric.shadows.ShadowLooper.idleMainLooper(1,java.util.concurrent.TimeUnit.SECONDS); last().cost!=null && Math.abs(last().cost!!-0.62)<1e-9 }; assertEquals(total+0.62,vm.usage.total,1e-9); println("CONTINUE OK "+com.nodus.app.logic.telemetry(last()))
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestFollowPhone:FollowBase("U") { @Test fun follow1()=follow() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class UiTestFollowTablet:FollowBase("V") { @Test fun follow2()=follow() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestSessions:FollowBase("W") {
  @Test fun sessions(){
    ready(); r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini") }; send("첫째 힙 질문"); wait{ !vm.busy && !vm.preparing }; val first=vm.current.id
    r.runOnUiThread{ vm.newChat() }; send("둘째 스택 질문"); wait{ !vm.busy && !vm.preparing }; val second=vm.current.id
    r.runOnUiThread{ vm.togglePin(first) }; tap("대화 목록"); r.waitForIdle(); shot("W1drawer")
    r.onAllNodesWithContentDescription("대화 메뉴",useUnmergedTree=true).onFirst().performClick(); r.onNodeWithText("고정 해제").assertExists(); shot("W2menu"); r.onNodeWithText("이름 변경").performClick()
    r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog())).onFirst().performTextReplacement("새 이름"); r.onNodeWithText("저장").performClick(); assertEquals("새 이름",vm.sessions.first{it.id==first}.title)
    val drawerSearch=r.onAllNodes(hasSetTextAction()); println("FIELDS "+drawerSearch.fetchSemanticsNodes().size)
    r.onNode(hasSetTextAction() and !hasContentDescription("메시지")).performTextReplacement("둘째"); wait{ r.onAllNodesWithText("새 이름").fetchSemanticsNodes().isEmpty() }; shot("W3search")
    r.onNodeWithText("임시 대화").performClick(); r.waitForIdle(); assertTrue(vm.current.temporary); shot("W4temp"); r.runOnUiThread{ vm.input="비밀" }; r.runOnUiThread{ vm.send() }; wait{ !vm.busy && !vm.preparing }; val t=vm.current.id
    assertTrue(vm.sessions.any{it.id==t}); r.runOnUiThread{ vm.openSession(second) }; assertFalse(vm.sessions.any{it.id==t}); Thread.sleep(300); assertFalse(File(r.activity.filesDir,"sessions/$t.json").exists()); assertEquals(2,vm.sessions.size)
    val img=File(r.activity.cacheDir,"shot.png"); img.outputStream().use{ Bitmap.createBitmap(3000,1500,Bitmap.Config.ARGB_8888).also{b->b.eraseColor(0xFF008C8C.toInt())}.compress(Bitmap.CompressFormat.PNG,100,it) }
    r.runOnUiThread{ vm.newChat(); vm.input=""; vm.attach(listOf(android.net.Uri.fromFile(img))) }; wait{ !vm.attaching }; assertNull(vm.alert); val a=vm.pending.single(); println("IMG $a"); assertTrue(a.isImage && a.tokens in 1500..1700)
    val blind=vm.catalog.first{ it.chat && !it.vision && !it.restricted }; r.runOnUiThread{ vm.selectModel(blind.id); vm.input="이게 뭐야"; vm.send() }; wait{ vm.alert!=null }; assertTrue(vm.alert!!.message.contains("이미지를 읽지 못합니다")); r.runOnUiThread{ vm.alert=null }; r.waitForIdle(); shot("W5blind")
    r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini"); vm.send() }; wait{ !vm.busy && !vm.preparing }; assertTrue(posts().last().contains("data:image/jpeg;base64,")); r.runOnUiThread{ vm.updateSettings{ it.copy(notifyDone=true) } }; vm.visible=false; r.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(0); Thread.sleep(300); shot("W6image")
    r.runOnUiThread{ vm.input="알림"; vm.send() }; wait{ !vm.busy && !vm.preparing }; val nm=r.activity.getSystemService(android.app.NotificationManager::class.java); assertTrue(nm.activeNotifications.any{ it.id==2 })
    r.onNodeWithContentDescription("설정").performClick(); r.onNodeWithText("에스컬레이션 모델").performScrollTo(); shot("W7settings")
  }
}
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestShare {
  @Test fun share(){
    val f=File(org.robolectric.RuntimeEnvironment.getApplication().dataDir,"shared_prefs/nodus.xml")
    val i=android.content.Intent(android.content.Intent.ACTION_SEND).setClass(org.robolectric.RuntimeEnvironment.getApplication(),MainActivity::class.java).putExtra(android.content.Intent.EXTRA_TEXT,"공유 글").putExtra(android.content.Intent.EXTRA_STREAM,android.net.Uri.fromFile(f))
    val c=org.robolectric.Robolectric.buildActivity(MainActivity::class.java,i).create(); val vm=androidx.lifecycle.ViewModelProvider(c.get())[ChatViewModel::class.java]
    assertEquals("공유 글",vm.input); assertFalse(vm.attaching); c.newIntent(i); assertEquals("공유 글\n\n공유 글",vm.input); assertFalse(vm.attaching)
  }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestKeep:UiBase() {
  fun fresh(){ ready(); r.runOnUiThread{ vm.resetTodayUsage(); vm.resetTotalUsage(); vm.updateSettings{ com.nodus.app.data.AppSettings(apiKey="GOODKEY") }; vm.newChat(); vm.pending.forEach(vm::detach) }; wait{ !vm.busy && !vm.preparing } }
  fun done()=wait{ !vm.busy && !vm.preparing }
  @Test fun killedRetryKeepsAnswer(){
    fresh(); val a=com.nodus.app.data.ChatMessage(id="a",role="assistant",content="답",outputTokens=3); val b=com.nodus.app.data.ChatMessage(id="b",role="assistant",versions=listOf(a),versionIndex=1)
    val s=com.nodus.app.data.ChatSession(id="killed1",messages=listOf(com.nodus.app.data.ChatMessage(id="q",content="질문"),b)); val dir=File(r.activity.filesDir,"sessions"); dir.mkdirs(); File(dir,"killed1.json").writeText(com.nodus.app.data.Backup.encodeSession(s))
    var again:ChatViewModel?=null; r.runOnUiThread{ again=ChatViewModel(r.activity.application) }; wait{ again!!.sessions.any{it.id=="killed1"} }; assertEquals(a, again!!.sessions.single{it.id=="killed1"}.messages.last())
  }
  @Test fun balanceSurvivesFailure(){
    fresh(); r.runOnUiThread{ vm.updateSettings{ it.copy(apiKey="FLAKY") }; vm.refreshBalance() }; wait{ vm.balance!!.remaining<1 }; val b=vm.balance
    r.runOnUiThread{ vm.refreshBalance() }; wait{ vm.balanceError!=null }; assertEquals(b, vm.balance); shot("K2balance")
    r.runOnUiThread{ vm.updateSettings{ it.copy(maxTokens=0) }; vm.selectModel("anthropic/claude-opus-5.6") }
    send("비용"); done(); val sent=File(MockServer.log).readLines().last{it.startsWith("POST")}; println(sent.takeLast(80)); assertTrue("max_tokens" in sent)
    // 옛 잔액이 모자라도 서버가 판단하게 보낸다. 충전했는데 조회만 안 되는 경우 막히면 안 된다.
    assertTrue(vm.balance!!.remaining<0); assertNull(vm.alert); val n=vm.current.messages.size; send("또"); assertNull(vm.alert); wait{ !vm.busy && vm.current.messages.size==n+2 }
    // 한도 잠금은 그대로 지킨다.
    r.runOnUiThread{ vm.updateSettings{ it.copy(budgetLock=true,dailyLimit=0.5) } }; send("셋"); assertTrue("사용 한도" in vm.alert!!.message)
  }
  @Test fun refusalWithoutSwitch(){
    fresh(); r.runOnUiThread{ vm.updateSettings{ it.copy(budgetLock=true,dailyLimit=0.5) } }; send("refuse"); println("RF alert=${vm.alert} plan"); done()
    println(vm.current.messages.map{it.role+":"+it.content.take(30)}); assertEquals("assistant", vm.current.messages.last().role); assertTrue("사용 한도" in vm.alert!!.message)
  }
  @Test fun detachWhileAttaching(){
    fresh(); fun file(n:String)=File(r.activity.cacheDir,n).apply{ writeText("x $n") }.let{ android.net.Uri.fromFile(it) }
    r.runOnUiThread{ vm.attach(listOf(file("a.txt"))) }; wait{ !vm.attaching && vm.pending.size==1 }
    r.runOnUiThread{ vm.attach(listOf(file("b.txt"))); vm.detach(vm.pending[0]) }; wait{ !vm.attaching }; assertEquals(listOf("b.txt"), vm.pending.map{it.name})
  }
}

abstract class RestBase:UiBase() {
  fun fresh(){ ready(); r.runOnUiThread{ vm.newChat() } }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestRestKey:RestBase() {
  @Test fun sameKeyClosesForm(){
    fresh(); r.onNodeWithContentDescription("설정").performClick(); r.onAllNodesWithText("변경").onFirst().performClick()
    r.onNode(hasSetTextAction() and hasText("OpenRouter API 키")).performTextInput("BADKEY"); r.onNodeWithText("키 확인 후 저장").performClick(); wait{ vm.keyError!=null }
    r.onNodeWithText("취소").performClick(); r.onAllNodesWithText("변경").onFirst().performClick(); r.onNodeWithText("유효하지 않은 키입니다.").assertDoesNotExist()
    r.onNode(hasSetTextAction() and hasText("OpenRouter API 키")).performTextInput("GOODKEY"); r.onNodeWithText("키 확인 후 저장").performClick(); wait{ !vm.checkingKey }; r.onNodeWithText("키 확인 후 저장").assertDoesNotExist(); r.onNodeWithText("등록됨 …DKEY").assertExists()
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w832dp-h384dp-land-xhdpi")
class UiTestRestPush:RestBase() {
  @Test fun pushDialogScrolls(){
    fresh(); r.runOnUiThread{ vm.updateSettings{ it.copy(githubToken="GHTOK",githubRepo="a/b") }; vm.openArtifact(com.nodus.app.logic.Segment.Code("python","print(2)",true)); vm.pushArtifact(); vm.github.push!!.changePath("src/exploit.py"); vm.github.push!!.message="m\n".repeat(6)+"m"; vm.github.confirmPush() }
    wait{ vm.github.push!!.question!=null }; shot("X1push"); val n=r.onNodeWithText("이미 존재하는 파일입니다",substring=true).fetchSemanticsNode(); println("PUSH h=${n.size.height} vis=${n.boundsInRoot.height}"); r.onNodeWithText("이미 존재하는 파일입니다",substring=true).performScrollTo(); shot("X2push"); r.onNodeWithText("이미 존재하는 파일입니다",substring=true).assertIsDisplayed()
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestRestText:RestBase() {
  @Test fun headingKeepsSharp(){
    fresh(); r.runOnUiThread{ vm.updateSettings{ it.copy(notifyDone=true) } }
    val dir=File(r.activity.filesDir,"sessions"); dir.mkdirs(); File(dir,"h1.json").writeText(com.nodus.app.data.Backup.encodeSession(com.nodus.app.data.ChatSession(id="h1",messages=listOf(com.nodus.app.data.ChatMessage(content="q"),com.nodus.app.data.ChatMessage(role="assistant",content="## C#\n### 닫음 ##\n끝",outputTokens=3)))))
    r.runOnUiThread{ vm.importBackup(android.net.Uri.fromFile(File(r.activity.cacheDir,"b.json").apply{ writeText(com.nodus.app.data.Backup.exportJson(listOf(com.nodus.app.data.Backup.decodeSession(File(dir,"h1.json").readText())!!),com.nodus.app.data.Personalization())) })) }; wait{ vm.sessions.any{it.id=="h1"} }
    r.runOnUiThread{ vm.alert=null; vm.openSession("h1") }; r.waitForIdle(); r.onNodeWithText("닫음").assertExists(); r.onNodeWithText("C#").assertExists()
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestRestNotice:RestBase() {
  @Test fun failedNoticeSaysSo(){
    fresh(); r.runOnUiThread{ vm.updateSettings{ it.copy(notifyDone=true) } }; val nm=r.activity.getSystemService(android.app.NotificationManager::class.java)
    fun title()=nm.activeNotifications.single{it.id==2}.notification.extras.getString("android.title")
    vm.visible=false; send("ONCE a"); wait{ !vm.busy && !vm.preparing }; assertEquals("답변이 완료되었습니다",title()); nm.cancelAll(); r.runOnUiThread{ vm.regenerate() }; wait{ !vm.busy && !vm.preparing }; assertEquals("답변을 끝까지 받지 못했습니다",title()); assertTrue(vm.current.messages.last().error==null); nm.cancelAll(); r.runOnUiThread{ vm.alert=null }; send("ONCE b"); wait{ !vm.busy && !vm.preparing }; assertEquals("답변을 끝까지 받지 못했습니다",title())
  }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestKeepRetry:UiBase() {
  fun fresh(){ ready(); r.runOnUiThread{ vm.resetTodayUsage(); vm.resetTotalUsage(); vm.updateSettings{ com.nodus.app.data.AppSettings(apiKey="GOODKEY") }; vm.newChat(); vm.pending.forEach(vm::detach) }; wait{ !vm.busy && !vm.preparing } }
  fun done()=wait{ !vm.busy && !vm.preparing }
  @Test fun failedRetryKeepsAnswer(){
    fresh(); send("ONCE 질문"); wait{ vm.usage.total>0 && !vm.busy }; val first=vm.current.messages.last(); assertTrue(first.content.isNotBlank())
    r.onNodeWithContentDescription("다시 생성").performScrollTo().performClick(); wait{ vm.alert!=null && !vm.busy }
    println("ALERT "+vm.alert!!.message); assertEquals(first, vm.current.messages.last()); assertEquals(2, vm.current.messages.size); assertTrue("upstream down" in vm.alert!!.message); shot("K1keep")
    r.runOnUiThread{ vm.alert=null; vm.escalate("anthropic/claude-opus-5.6") }; wait{ vm.alert!=null && !vm.busy }; assertEquals(first, vm.current.messages.last())
    r.runOnUiThread{ vm.alert=null }
    val id=vm.current.id; val f=File(r.activity.filesDir,"sessions/$id.json"); Thread.sleep(1500); println("DIR ${f.parentFile} "+f.parentFile.listFiles()?.map{it.name}+" want "+id+" temp="+vm.current.temporary+" insess="+vm.sessions.any{it.id==id}); File("/tmp").listFiles()!!.filter{it.name.startsWith("robolectric-UiTestKeep")}.forEach{ d-> println("ROB ${d.name} "+File(d,"com.nodus.app-dataDir/files/sessions").listFiles()?.map{it.name}) }; assertEquals(first, com.nodus.app.data.Backup.decodeSession(f.readText())!!.messages.last())
    // 답변이 없던 질문이 실패하면 예전처럼 오류가 대화에 남는다.
    send("ONCE 둘"); done(); assertTrue("upstream down" in vm.current.messages.last().error!!); assertNull(vm.alert)
  }
}

@RunWith(RobolectricTestRunner::class) @Config(sdk=[34])
class UiTestSecrets {
  val app get()=org.robolectric.RuntimeEnvironment.getApplication()
  fun file(n:String)=app.getSharedPreferences(n,0).all.toString()
  fun store()=com.nodus.app.data.PrefsStore(app)
  @After fun back(){ com.nodus.app.data.testBox=good }
  val good=com.nodus.app.data.testBox
  fun old()=app.getSharedPreferences("nodus",0).edit().putString("settings","{\"apiKey\":\"sk-OLD\",\"githubToken\":\"ghp-OLD\",\"primaryModel\":\"a/b\"}").commit()
  /** 평문 키를 옮기는 코드를 뺐다. 남아 있던 평문 키는 쓰지 않고, 다음 저장 때 지워진다. */
  @Test fun ignoresPlaintext(){
    old(); val p=store(); val s=p.settings; assertEquals("",s.apiKey); assertEquals("a/b",s.primaryModel); p.settings=s.copy(temperature=0.2); assertFalse("OLD" in file("nodus")+file("secrets"))
  }
  @Test fun writesAndDeletes(){
    val p=store(); p.settings=p.settings.copy(apiKey="sk-NEW",githubToken="ghp-NEW"); assertFalse("NEW" in file("nodus")+file("secrets")); val sealed=file("secrets")
    p.settings=p.settings.copy(temperature=1.0); assertEquals("다시 암호화하지 않음",sealed,file("secrets")); assertEquals("sk-NEW",store().settings.apiKey)
    p.settings=p.settings.copy(apiKey="",githubToken=""); assertEquals("{}",file("secrets")); assertEquals("",store().settings.apiKey)
  }
  @Test fun keystoreFails(){
    old(); com.nodus.app.data.testBox=com.nodus.app.data.SecretBox.device(); val p=store(); 
    p.settings=p.settings.copy(apiKey="sk-NEW2"); assertFalse("NEW2" in file("nodus")+file("secrets")); assertTrue(p.takeProblem()!!.contains("저장하지 못했습니다")); assertNull(p.takeProblem())
  }
  @Test fun cannotOpen(){
    store().let{ it.settings=it.settings.copy(apiKey="sk-X") }; val sealed=file("secrets"); val k=javax.crypto.spec.SecretKeySpec(ByteArray(32){9},"AES"); com.nodus.app.data.testBox=com.nodus.app.data.SecretBox{k}
    val p=store(); val s=p.settings; assertEquals("",s.apiKey); assertTrue(p.takeProblem()!!.contains("열 수 없습니다")); p.settings=s.copy(temperature=0.1); assertEquals(sealed,file("secrets"))
    com.nodus.app.data.testBox=good; assertEquals("sk-X",store().settings.apiKey)
  }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestLang:RestBase() {
  @Test fun views(){
    fresh(); for((n,l,c) in listOf(
      Triple("L1asm","objdump","0000000000401136 <main>:\n  401136:\t55                   \tpush   rbp\n  401137:\t48 89 e5             \tmov    rbp,rsp\n  40113a:\t48 83 ec 10          \tsub    rsp,0x10\n  40113e:\te8 fd fe ff ff       \tcall   401040 <puts@plt>\n  401143:\tc3                   \tret"),
      Triple("L2rust","rust","use std::io;\n\n#[derive(Debug)]\nstruct Node<'a> {\n    name: &'a str,\n    size: usize,\n}\n\nimpl<'a> Node<'a> {\n    fn grow(&mut self, by: usize) -> Option<usize> {\n        // 넘치면 None\n        self.size = self.size.checked_add(by)?;\n        println!(\"{:?}\", self);\n        Some(self.size)\n    }\n}"),
      Triple("L3arm","aarch64",".global _start\n_start:\n\tstp\tx29, x30, [sp, #-16]!\n\tmov\tx0, #1\n\tadr\tx1, msg   // 버퍼\n\tmov\tx8, #64\n\tsvc\t#0\nmsg:\n\t.ascii \"hi\\n\""),
      Triple("L4sql","go","package main\n\nfunc main() {\n\tdefer close(ch)\n\tfor i := range 3 {\n\t\tfmt.Println(i, 'x', `raw`)\n\t}\n}"))) {
      r.runOnUiThread{ vm.openArtifact(com.nodus.app.logic.Segment.Code(l,c,true)) }; r.onNodeWithText("코드 보기").performClick(); shot(n); r.runOnUiThread{ vm.closeArtifact() }; r.waitForIdle() }
  }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xxhdpi")
class UiTestLongView:RestBase() {
  @Test fun longLineView(){ fresh(); r.runOnUiThread{ vm.openArtifact(com.nodus.app.logic.Segment.Code("json","{\"a\":\""+"abc ".repeat(25000)+"\"}",true)) }; r.waitForIdle(); r.onNodeWithText("코드 보기").performClick(); shot("G1") }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xxhdpi")
class UiTestLongEdit:RestBase() {
  @Test fun longLineEdit(){ fresh(); r.runOnUiThread{ vm.openArtifact(com.nodus.app.logic.Segment.Code("json","{\"a\":\""+"abc ".repeat(25000)+"\"}",true)) }; r.waitForIdle(); r.onNodeWithText("직접 편집").performClick(); r.waitForIdle(); shot("G2") }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xxhdpi")
class UiTestLongCard:RestBase() {
  @Test fun longLineCard(){ fresh(); val m=com.nodus.app.data.ChatSession(id="g1",messages=listOf(com.nodus.app.data.ChatMessage(content="q"),com.nodus.app.data.ChatMessage(role="assistant",content="```json\n"+"abc ".repeat(25000)+"\n```\n\n끝문장",outputTokens=3)))
    r.runOnUiThread{ vm.importBackup(android.net.Uri.fromFile(File(r.activity.cacheDir,"g.json").apply{ writeText(com.nodus.app.data.Backup.exportJson(listOf(m),com.nodus.app.data.Personalization())) })) }; wait{ vm.sessions.any{it.id=="g1"} }
    r.runOnUiThread{ vm.alert=null; vm.openSession("g1") }; r.waitForIdle(); shot("G3") }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestBytes:RestBase() {
  @Test fun hideAndColor(){
    fresh(); val d="0000000000401136 <main>:\n  401136:\t55                   \tpush   rbp\n  401137:\t48 b8 88 77 66 55 44 \tmovabs rax,0x1122334455667788\n  40113e:\t33 22 11 \n  401141:\te8 fd fe ff ff       \tcall   401040 <puts@plt>"
    r.runOnUiThread{ vm.openArtifact(com.nodus.app.logic.Segment.Code("objdump",d,true)) }; r.onNodeWithText("기계어 숨기기").performClick(); r.onNodeWithText("  401141:  call   401040 <puts@plt>").assertExists(); r.onNodeWithText("5").assertExists(); r.onNodeWithText("4").assertDoesNotExist(); shot("B1")
    r.onNodeWithText("직접 편집").performClick(); r.onNodeWithText("코드 보기").performClick(); r.onNodeWithText("기계어 보기").performClick(); r.onNodeWithText("4").assertExists(); assertEquals(d,vm.artifact!!.code); r.runOnUiThread{ vm.closeArtifact() }; r.waitForIdle()
    r.runOnUiThread{ vm.openArtifact(com.nodus.app.logic.Segment.Code("c","int first = 1;\n"+"int x = 1; // comment\n".repeat(8000),true)) }; r.onNodeWithText("코드 보기").performClick(); r.onNodeWithText("기계어 숨기기").assertDoesNotExist()
    wait{ r.onNodeWithText("int first = 1;").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().spanStyles.isNotEmpty() }; shot("B2")
  }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestDirect:RestBase() {
  val M="anthropic/claude-mythos-5.2"
  fun posts()=File(MockServer.log).readLines().drop(base)
  var base=0
  fun ask(q:String){ send(q); wait{ vm.streamingSessionId==null && !vm.busy && vm.current.messages.lastOrNull()?.role=="assistant" } }
  @Test fun direct(){
    base=posts().size
    wait{ vm.catalog.size>=368 && !vm.loadingModels }
    // 키가 없으면 잠겨 있다.
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick(); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("mythos"); r.waitForIdle(); shot("D1lock")
    r.onAllNodesWithText("승인된 조직의 자체 키 필요 · 설정에서 등록",substring=true).onFirst().assertExists(); assertFalse(vm.usable(vm.catalog.first{it.id==M}))
    r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement(vm.settings.primaryModel); r.waitForIdle(); r.onAllNodes(hasText(vm.settings.primaryModel) and hasAnyAncestor(isPopup()) and !hasSetTextAction()).onFirst().performClick(); r.waitForIdle()
    r.onNodeWithContentDescription("설정").performClick(); r.onNodeWithText("Anthropic API 키 (Mythos)").performScrollTo().performTextReplacement("BADP"); r.onNodeWithText("Anthropic 키 확인 후 저장").performScrollTo().performClick(); wait{ vm.providerError!=null }; r.onNodeWithText("유효하지 않은 키입니다.").assertExists(); assertEquals("",vm.settings.anthropicKey); shot("D2bad")
    r.onNodeWithText("Anthropic API 키 (Mythos)").performTextReplacement("sk-ant-GOOD1234"); r.onNodeWithText("Anthropic 키 확인 후 저장").performClick(); wait{ vm.alert!=null }; assertTrue(vm.alert!!.message,"사용할 수 있는 모델: claude-mythos-5-2" in vm.alert!!.message); r.runOnUiThread{ vm.alert=null }; r.waitForIdle()
    r.onNodeWithText("Anthropic 등록됨 …1234").performScrollTo().assertExists(); shot("D3ok"); assertNull(vm.providerError)
    r.onNodeWithText("OpenAI API 키 (Cyber)").performScrollTo().performTextReplacement("sk-oai"); r.onNodeWithText("OpenAI 키 확인 후 저장").performScrollTo().performClick(); wait{ vm.alert!=null }; assertTrue("승인이 필요한 모델이 없습니다" in vm.alert!!.message); r.runOnUiThread{ vm.alert=null }
    r.onNodeWithContentDescription("뒤로").performClick(); r.waitForIdle()
    assertFalse("sk-ant" in com.nodus.app.data.Backup.exportJson(vm.sessions,com.nodus.app.data.Personalization()))
    // 이제 목록에서 고를 수 있고, OpenRouter 키 없이도 보낸다.
    assertEquals("",vm.settings.apiKey)
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick(); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("mythos 5.2"); r.waitForIdle(); shot("D4open"); r.onNodeWithText(M).performClick(); assertEquals(M,vm.settings.primaryModel); assertFalse(vm.keyMissing)
    val t0=vm.usage.total; ask("안녕 하나"); val m=vm.current.messages.last(); assertEquals("MYTHOS답",m.content); assertNull(m.error); assertEquals(M,m.model); assertEquals(100,m.outputTokens)
    assertEquals(1000*8e-6+100*40e-6, vm.usage.total-t0, 1e-9); shot("D5chat"); assertTrue(posts().any{ it=="DIRECT /anth/v1/messages" }); assertFalse(posts().any{ "generation" in it })
    // 승인되지 않은 키면 이유를 알려 준다. 요금은 더하지 않는다.
    val t1=vm.usage.total; ask("DENYME"); assertTrue(vm.current.messages.last().error!!,"승인받았는지" in vm.current.messages.last().error!!); assertEquals(t1,vm.usage.total,0.0); r.runOnUiThread{ vm.newChat() }; r.waitForIdle()
    // 웹 검색은 막고 알린다.
    r.runOnUiThread{ vm.updateSettings{ it.copy(webSearch="ALWAYS") } }; send("검색"); wait{ vm.alert!=null }; assertTrue("웹 검색" in vm.alert!!.message); r.runOnUiThread{ vm.alert=null; vm.updateSettings{ it.copy(webSearch="OFF") } }; r.waitForIdle()
    // 사용 한도 잠금은 그대로 적용된다.
    r.runOnUiThread{ vm.updateSettings{ it.copy(budgetLock=true,dailyLimit=0.0001,totalLimit=0.0) } }; send("한도"); wait{ vm.alert!=null }; assertTrue("사용 한도" in vm.alert!!.message); r.runOnUiThread{ vm.alert=null; vm.updateSettings{ it.copy(budgetLock=false) } }; r.waitForIdle()
    // OpenAI: 목록에 없는 이름도 되고, 추론 요약을 거부하면 빼고 다시 보낸다.
    r.runOnUiThread{ vm.selectModel("openai/gpt-6-cyber") }; ask("둘"); assertEquals("OAI답",vm.current.messages.last().content); assertNull(vm.current.messages.last().error)
    // 거절해도 대화를 다른 회사로 보내지 않는다.
    r.runOnUiThread{ vm.newChat(); vm.updateSettings{ it.copy(apiKey="GOODKEY",primaryModel=M,autoFallback=true,fallbackModel="openai/gpt-4o-mini") } }; r.waitForIdle(); ask("DECLINE"); assertEquals("MYTHOS답",vm.current.messages.last().content); assertEquals(M,vm.current.messages.last().model)
    // OpenRouter로 보낼 때 전용 모델을 예비로 끼워 넣지 않는다.
    r.runOnUiThread{ vm.newChat(); vm.updateSettings{ it.copy(primaryModel="openai/gpt-4o-mini",fallbackModel=M) } }; r.waitForIdle(); ask("셋"); val p=posts().last{ it.startsWith("POST") }; assertFalse(p, "mythos" in p)
    r.runOnUiThread{ vm.removeProviderKey(com.nodus.app.net.Provider.ANTHROPIC) }; assertFalse(vm.usable(vm.catalog.first{it.id==M}))
  }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestCache:RestBase() {
  fun last()=File(MockServer.log).readLines().last{ it.startsWith("POST") }.removePrefix("POST ").let{ com.google.gson.JsonParser.parseString(it).asJsonObject }
  fun ask(q:String){ val n=vm.current.messages.size; send(q); wait{ vm.current.messages.size>=n+2 && vm.streamingSessionId==null && !vm.busy } }
  @Test fun cache(){
    fresh(); r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel="anthropic/claude-opus-5.6") } }; r.waitForIdle()
    ask("하나"); assertFalse(last().has("cache_control")); assertEquals(0,vm.current.messages.last().cachedTokens)
    ask("둘"); val id=vm.current.id; assertTrue(last().has("cache_control")); assertEquals(id,last()["session_id"].asString); assertEquals(1200,vm.current.messages.last().cachedTokens)
    r.onNodeWithText("↑1500 (캐시 1200)",substring=true).assertExists(); shot("C1chat")
    r.onNodeWithContentDescription("설정").performClick(); r.onAllNodesWithText("항상").onFirst().performScrollTo(); shot("C2set"); r.onAllNodesWithText("끔").onFirst().performClick(); assertEquals("OFF",vm.settings.promptCache); r.onNodeWithContentDescription("뒤로").performClick(); r.waitForIdle()
    ask("셋"); assertFalse(last().has("cache_control"))
    r.runOnUiThread{ vm.newChat(); vm.updateSettings{ it.copy(promptCache="ALWAYS") } }; r.waitForIdle(); ask("넷"); assertTrue(last().has("cache_control"))
    r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini") }; r.waitForIdle(); ask("다섯"); assertFalse(last().has("cache_control"))
  }
}

abstract class S11Base:RestBase() {
  fun run(p:String){
    fresh(); r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel="anthropic/claude-opus-5.6") } }; r.waitForIdle()
    send("main 함수의 취약점을 분석해줘"); wait{ vm.current.messages.size>=2 && vm.streamingSessionId==null && !vm.busy }; send("이어서 익스플로잇 코드도 보여줘"); wait{ vm.current.messages.size>=4 && vm.streamingSessionId==null && !vm.busy }; shot(p+"1chat")
    r.onAllNodesWithText("Artifacts 열기").onFirst().performClick(); r.waitForIdle(); shot(p+"2code"); r.onNodeWithContentDescription("닫기").performClick(); r.waitForIdle()
    r.onNodeWithContentDescription("설정").performClick(); r.waitForIdle(); shot(p+"3set"); r.onAllNodesWithText("항상").onFirst().performScrollTo(); shot(p+"4set")
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class UiTestS11Land:S11Base() { @Test fun land()=run("SL") }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w800dp-h1280dp-port-xhdpi")
class UiTestS11Port:S11Base() { @Test fun port()=run("SP") }

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestAuditTemp:RestBase() {
  fun drafts():String{ r.runOnUiThread{ vm.saveDrafts() }; Thread.sleep(500); return File(r.activity.filesDir,"drafts.json").readText() }
  @Test fun temporaryLeavesNothing(){
    fresh(); val normal=com.nodus.app.logic.Segment.Code("c","int keep;",true); r.runOnUiThread{ vm.openArtifact(normal); vm.artifact!!.insert("NORMALCODE"); vm.closeArtifact() }
    r.runOnUiThread{ vm.newChat(temporary=true) }; r.waitForIdle(); send("비밀질문"); wait{ vm.current.messages.size>=2 && !vm.busy }
    val tmp=vm.current.id; val code=com.nodus.app.logic.parseSegments(vm.current.messages.last().content).filterIsInstance<com.nodus.app.logic.Segment.Code>().first()
    val f=File(r.activity.cacheDir,"note.txt").apply{ writeText("SECRETFILE") }; r.runOnUiThread{ vm.attach(listOf(android.net.Uri.fromFile(f))) }; wait{ !vm.attaching }; val att=vm.pending.single(); val stored=r.activity.filesDir.walk().first{ it.name==att.id }
    r.runOnUiThread{ vm.openArtifact(code); vm.artifact!!.insert("SECRETCODE"); vm.input="SECRETINPUT" }
    var d=drafts(); assertFalse("SECRET" in d); assertFalse(att.id in d); assertTrue("NORMALCODE" in d)
    r.runOnUiThread{ vm.closeArtifact(); vm.openArtifact(code) }; assertTrue("kept inside temp", vm.artifact!!.code.contains("SECRETCODE"))
    r.runOnUiThread{ vm.newChat() }; r.waitForIdle(); assertEquals("",vm.input); assertTrue(vm.pending.isEmpty()); assertNull(vm.artifact); assertFalse(stored.exists()); assertFalse(File(r.activity.filesDir,"sessions/$tmp.json").exists())
    d=drafts(); assertFalse("SECRET" in d); assertTrue("NORMALCODE" in d); r.runOnUiThread{ vm.openArtifact(code) }; assertEquals(code.code,vm.artifact!!.code); r.runOnUiThread{ vm.closeArtifact(); vm.openArtifact(normal) }; assertTrue(vm.artifact!!.code.contains("NORMALCODE")); r.runOnUiThread{ vm.closeArtifact() }
    r.runOnUiThread{ vm.newChat(temporary=true); vm.input="비밀2" }; r.runOnUiThread{ vm.send() }; wait{ vm.current.messages.size>=2 && !vm.busy }; r.runOnUiThread{ vm.input="SECRET3"; vm.deleteSession(vm.current.id) }; assertEquals("",vm.input); assertFalse(vm.current.temporary)
    r.runOnUiThread{ vm.input="보통 글" }; assertTrue("보통 글" in drafts())
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestAuditCover:RestBase() {
  @Test fun coverSurvives(){
    fresh(); cover(); shot("C1cover"); r.runOnUiThread{ vm.receiveShared("공유한 글", emptyList()) }; r.waitForIdle(); assertTrue(vm.covered); assertEquals("공유한 글",vm.input); uncover(); r.onNodeWithText("공유한 글",substring=true).assertExists()
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestAuditDirect:RestBase() {
  @Test fun directStaysPrivate(){
    fresh(); val f=File(MockServer.log)
    fun direct()=f.readLines().count{it.startsWith("DIRECT")}
    fun posts()=f.readLines().count{it.startsWith("POST")}
    r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel="anthropic/claude-mythos-9", anthropicKey="sk-ant-GOOD1234", budgetLock=true, dailyLimit=5.0, totalLimit=0.0, autoFallback=true, fallbackModel="openai/gpt-4o-mini") }; vm.resetTodayUsage() }; r.waitForIdle()
    var p=posts(); send("안녕"); assertTrue(vm.alert!!.message.contains("목록에 가격이 없어")); assertEquals(p,posts()); assertEquals("안녕",vm.input); shot("C5limit")
    r.runOnUiThread{ vm.alert=null; vm.updateSettings{ it.copy(budgetLock=false) }; vm.input=""}; r.waitForIdle(); send("안녕"); wait{ vm.current.messages.size>=2 && !vm.busy }; assertEquals("MYTHOS답",vm.current.messages.last().content)
    r.runOnUiThread{ vm.newChat(); vm.updateSettings{ it.copy(primaryModel="anthropic/claude-mythos-5.2", budgetLock=true) } }; r.waitForIdle(); val u=vm.usage.today; send("한도 안"); wait{ vm.current.messages.size>=2 && !vm.busy }; assertTrue(vm.usage.today>u)
    p=posts(); var d=direct(); r.runOnUiThread{ vm.newChat(); vm.input="TOPSECRET   \n\n\n\n"+"이 프로그램의 구조를 아주 자세하게 설명해 주시면 정말 감사하겠습니다 ".repeat(12) }; r.runOnUiThread{ vm.compressAndSend() }; wait{ vm.current.messages.any{it.role=="assistant"} && !vm.busy }
    assertEquals(1,posts()-p); assertEquals(1,direct()-d); assertTrue(vm.current.messages.first().content.contains("직접 연결 모델은 AI 압축 안 함"))
    p=posts(); d=direct(); r.runOnUiThread{ vm.newChat() }; send("DECLINE 비밀"); wait{ vm.current.messages.size>=2 && !vm.busy }; assertEquals(1,posts()-p); assertEquals(1,direct()-d); assertTrue(vm.current.messages.none{ "자동 전환" in it.content })
    p=posts(); d=direct(); r.runOnUiThread{ vm.newChat(); vm.updateSettings{ it.copy(fallbackModel="anthropic/claude-mythos-5.1") } }; send("DECLINE 둘"); wait{ vm.current.messages.size>=3 && !vm.busy }; assertEquals(2,posts()-p); assertEquals(2,direct()-d)
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestAuditTab:RestBase() {
  @Test fun previewWaits(){
    fresh()
    fun webs():Int{ var n=0; fun f(v:android.view.View){ if(v is android.webkit.WebView) n++; if(v is android.view.ViewGroup) for(i in 0 until v.childCount) f(v.getChildAt(i)) }; r.waitForIdle(); r.runOnUiThread{ f(r.activity.window.decorView) }; return n }
    r.runOnUiThread{ vm.openArtifact(com.nodus.app.logic.Segment.Code("html","<html><script>fetch('https://x')</script></html>",true)) }; assertEquals(0,webs()); shot("C6html"); r.onNodeWithText("웹/3D 미리보기").performClick(); assertEquals(1,webs())
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestGuard:RestBase() {
  fun web():android.webkit.WebView { var w:android.webkit.WebView?=null; fun f(v:android.view.View){ if(v is android.webkit.WebView && w==null) w=v; if(v is android.view.ViewGroup) for(i in 0 until v.childCount) f(v.getChildAt(i)) }; r.waitForIdle(); r.runOnUiThread{ f(r.activity.window.decorView) }; return w!! }
  fun mark()=File(r.activity.noBackupFilesDir,"temporary-sandbox")
  @Test fun guards(){
    fresh(); r.runOnUiThread{ vm.openArtifact(com.nodus.app.logic.Segment.Code("html","<h1>x</h1>",true)) }; r.onNodeWithText("웹/3D 미리보기").performClick(); val w=web(); assertFalse(mark().exists()); assertFalse(android.webkit.CookieManager.getInstance().acceptCookie())
    val c=w.webChromeClient!!; fun res():android.webkit.JsPromptResult{ val k=android.webkit.JsPromptResult::class.java.declaredConstructors.first(); k.isAccessible=true; return k.newInstance(Class.forName("android.webkit.JsResult\$ResultReceiver").let{ t-> java.lang.reflect.Proxy.newProxyInstance(t.classLoader,arrayOf(t)){ _,_,_->null } }) as android.webkit.JsPromptResult }
    r.runOnUiThread{ repeat(5){ assertFalse(c.onJsAlert(w,"","m",res())) }; }; cover(); r.runOnUiThread{ assertTrue(c.onJsAlert(w,"","m",res())); assertTrue(c.onJsConfirm(w,"","m",res())); assertTrue(c.onJsPrompt(w,"","m",null,res())); }; uncover(); r.runOnUiThread{ repeat(15){ assertFalse(c.onJsConfirm(w,"","m",res())) }; assertTrue(c.onJsAlert(w,"","m",res())); assertTrue(c.onJsBeforeUnload(w,"","m",res())) }
    r.runOnUiThread{ vm.newChat(true); vm.openArtifact(com.nodus.app.logic.Segment.Code("html","<h1>t</h1>",true)) }; r.waitForIdle(); assertFalse(mark().exists()); r.onNodeWithText("웹/3D 미리보기").performClick(); r.waitForIdle(); assertTrue(mark().exists())
    r.runOnUiThread{ vm.newChat() }; r.waitForIdle(); org.robolectric.shadows.ShadowLooper.idleMainLooper(1500,java.util.concurrent.TimeUnit.MILLISECONDS); assertFalse(mark().exists())
    mark().createNewFile(); r.runOnUiThread{ ChatViewModel(r.activity.application) }; assertFalse(mark().exists())
  }
  @Test fun badIntent(){ fresh(); val evil=object:android.content.Intent(android.content.Intent.ACTION_SEND){ override fun getExtras():android.os.Bundle? = throw android.os.BadParcelableException("x"); override fun getCharSequenceExtra(n:String?):CharSequence? = throw android.os.BadParcelableException("x") };
    r.runOnUiThread{ org.robolectric.util.ReflectionHelpers.callInstanceMethod<Any>(r.activity,"onNewIntent",org.robolectric.util.ReflectionHelpers.ClassParameter.from(android.content.Intent::class.java,evil)) }; r.waitForIdle(); assertEquals("",vm.input) }
  @Test fun damagedSessionKeepsFiles(){ fresh(); val a=File(r.activity.filesDir,"attachments").apply{mkdirs()}; val f=File(a,"old").apply{ writeText("x"); setLastModified(1000) }; val d=File(r.activity.filesDir,"sessions").apply{mkdirs()}; val b=File(d,"bad.json").apply{ writeText("{oops") }
    r.runOnUiThread{ ChatViewModel(r.activity.application) }; Thread.sleep(600); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(300); assertTrue(f.exists()); b.delete(); r.runOnUiThread{ ChatViewModel(r.activity.application) }; val e=System.currentTimeMillis()+5000; while(f.exists()&&System.currentTimeMillis()<e){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(20) }; assertFalse(f.exists()) }
}

open class TallBase(val p:String):UiBase() {
  fun all(){
    ready(); r.runOnUiThread{ vm.newChat(); vm.updateSettings{ com.nodus.app.data.AppSettings(apiKey="GOODKEY",primaryModel="openai/gpt-4o-mini",fallbackModel="openai/gpt-4o",escalationModel="none/none",autoFallback=true,promptOverrides=mapOf("GENERAL" to "x"),mode="GENERAL",strictMode=true,anthropicKey="sk-ant-zzzz") }
      vm.updatePersonalization{ com.nodus.app.data.Personalization(memories=listOf(com.nodus.app.data.MemoryItem(id="m1",text="메모리 하나"),com.nodus.app.data.MemoryItem(id="m2",text="둘")),preferences="선호",customFormat="규칙") }; vm.screen=Screen.SETTINGS }
    r.waitForIdle(); wait{ !vm.loadingModels }; shot("${p}set")
    r.runOnUiThread{ vm.updateSettings{ it.copy(apiKey="",autoFallback=false,strictMode=false,promptCache="OFF",anthropicKey="") } }; r.waitForIdle(); shot("${p}set2")
    r.runOnUiThread{ vm.screen=Screen.MEMORY }; r.waitForIdle(); r.onNodeWithText("최종 프롬프트 보기").performClick(); r.waitForIdle(); shot("${p}mem")
    r.onAllNodesWithContentDescription("수정").onFirst().performClick(); r.waitForIdle(); shot("${p}memedit")
    r.onNodeWithText("취소").performClick(); r.runOnUiThread{ vm.screen=Screen.CHAT; vm.input="/hex 41"; vm.send(); vm.renameSession(vm.current.id,"이름") }; r.waitForIdle()
    if(p!="ZT") r.onNodeWithContentDescription("대화 목록").performClick(); r.waitForIdle()
    r.onAllNodesWithContentDescription("대화 메뉴").onFirst().performClick(); r.waitForIdle(); shot("${p}menu")
    r.onNodeWithText("이름 변경").performClick(); r.waitForIdle(); shot("${p}rename"); r.onNodeWithText("취소").performClick(); r.waitForIdle()
    r.onAllNodesWithContentDescription("대화 메뉴").onFirst().performClick(); r.waitForIdle(); r.onNodeWithText("삭제").performClick(); r.waitForIdle(); shot("${p}delete"); r.onNodeWithText("취소").performClick(); r.waitForIdle()
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h4600dp-hdpi")
class UiTestTallPhone:TallBase("ZP") { @Test fun tall()=all() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h3600dp-mdpi")
class UiTestTallTab:TallBase("ZT") { @Test fun tall()=all() }

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestFree:RestBase() {
  fun key(k:String){ r.runOnUiThread{ vm.saveApiKey(k) }; wait{ !vm.checkingKey && vm.balance!=null && vm.settings.apiKey==k } }
  @Test fun freeNeedsNoCredit(){
    fresh(); r.onNodeWithContentDescription("음성 입력").assertDoesNotExist(); key("ZEROKEY"); assertEquals(0.0,vm.balance!!.remaining,1e-9)
    val free="prime-intellect/intellect-4:free"; r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel=free,fallbackModel="openai/gpt-4o",autoFallback=true) }; vm.input="hello"; vm.send() }
    wait{ !vm.busy && vm.current.messages.size==2 }; assertNull(vm.alert); val a=vm.current.messages.last(); assertNull(a.error); assertEquals(free,a.model); r.waitForIdle(); r.onNodeWithContentDescription("소리 내어 읽기").assertDoesNotExist(); shot("FREE1")
    r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel="openai/gpt-4o") }; vm.input="hi"; vm.send() }; assertTrue(vm.alert!!.message,"선불 크레딧이 부족" in vm.alert!!.message); r.runOnUiThread{ vm.alert=null }
    key("NEGKEY"); r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel=free) }; vm.input="hi"; vm.send() }; assertNull(vm.alert); wait{ !vm.busy && vm.current.messages.size==4 }; assertNull(vm.current.messages.last().error); r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel="openai/gpt-4o") }; vm.input="hi"; vm.send() }; assertTrue(vm.alert!!.message,"선불 크레딧이 부족" in vm.alert!!.message); r.runOnUiThread{ vm.alert=null; vm.updateSettings{ it.copy(primaryModel=free) }; vm.input="hi" }
    key("GOODKEY"); r.runOnUiThread{ vm.send() }; wait{ !vm.busy && vm.current.messages.size==6 }; assertNull(vm.alert)
  }
}
