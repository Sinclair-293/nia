package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
class Bug23Unit {
  @Test fun oldTitle(){ val s=Backup.decodeSession(Backup.encodeSession(ChatSession(title="> /ssh cat flag",messages=emptyList())))!!; assertEquals("SSH 실행 결과",s.title); assertEquals("평범",Backup.decodeSession(Backup.encodeSession(ChatSession(title="평범")))!!.title) }
  @Test fun exit(){ assertTrue("124" in Ssh.exitStatus(124,"5.0")); assertTrue("124" in Ssh.exitStatus(124,"59.9")); assertTrue("60초가" in Ssh.exitStatus(124,"60.0")); assertTrue("60초가" in Ssh.exitStatus(137,"65.0")); assertTrue("SIGKILL" in Ssh.exitStatus(137,"2.0")) }
  fun cut(vararg d:String):List<StreamEvent>{ val s=MockWebServer(); s.start(); try{ val b=d.joinToString(""){ "data: $it\n\n" }; s.enqueue(MockResponse().setBody(b+":"+"x".repeat(b.length+50)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)); return runBlocking{ OpenRouterClient(s.url("/api/v1/").toString()).stream("k",ChatRequest.build(AppSettings(),"a/b",emptyList(),"s",emptyList(),null)).toList() } }finally{ s.shutdown() } }
  val t="""{"id":"g","model":"a/b","choices":[{"delta":{"content":"답"}}]}"""
  @Test fun resetAfterFinish(){ val e=cut(t,"""{"id":"g","choices":[{"delta":{},"finish_reason":"stop"}]}"""); assertEquals(StreamEvent.Finish("stop"),e.last()) }
  @Test fun resetBefore(){ assertThrows(java.io.IOException::class.java){ cut(t,t) }; assertThrows(java.io.IOException::class.java){ cut(t,"""{"id":"g","choices":[{"delta":{},"finish_reason":"tool_calls"}]}""") } }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Bug23A:FixBase() { override val user="nui3"
  @Test fun inner(){ ready(); register(); go("timeout 1 sleep 5"); println(last()); assertTrue(last(),"종료 코드 124" in last()); assertFalse("60초" in last())
    ui{ ssh("sleep 70",false) }; val t=System.nanoTime(); while((vm.sshSessionId!=null || vm.current.messages.size<2 || "진행 중" in last()) && System.nanoTime()-t<8e10){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(100) }; println(last()); assertTrue(last(),"60초가 지나 중단됨" in last()) }
  fun started()=shadowOf(r.activity).nextStartedActivity
  fun clip()=r.activity.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()
  @Test fun leak(){ ready(); register(); go("echo SECRET-AB\$((1+1))",true); calm(); println("제목=${vm.current.title}"); assertFalse(vm.current.title,"SECRET" in vm.current.title)
    ui{ vm.input="AUTOC:echo HIDDEN-CMD"; vm.send() }; calm(); assertTrue(last(),"nodus-ssh" in last()); println(vm.current.messages.map{ it.role+":"+it.content.take(60) })
    while(started()!=null){}; ui{ vm.lock.screenOff() }; assertTrue(vm.sshCovered); testAuth.pass=false; r.waitForIdle()
    // 잠긴 동안 답변 복사와 공유는 인증을 거친다
    r.onAllNodesWithContentDescription("답변 복사").onLast().performClick(); calm(); assertFalse("복사 "+clip(),"HIDDEN-CMD" in clip().orEmpty())
    r.onAllNodesWithContentDescription("답변 공유").onLast().performClick(); calm(); assertNull(started())
    // 검색
    r.onNodeWithContentDescription("대화 목록").performClick(); r.waitForIdle()
    r.onNode(hasSetTextAction() and hasText("대화 검색",substring=true)).performTextInput("SECRET-AB2"); calm(); Thread.sleep(300); r.waitForIdle(); shot("B23search")
    r.onNodeWithText("검색 결과 없음").assertExists(); assertTrue(r.onAllNodes(hasText("종료 코드",substring=true)).fetchSemanticsNodes().isEmpty())
    r.onNode(hasSetTextAction() and hasText("SECRET-AB2")).performTextClearance(); calm()
    fun share(){ r.onAllNodesWithContentDescription("대화 메뉴").onFirst().performClick(); r.waitForIdle(); r.onNodeWithText("공유").performClick(); calm() }
    share(); assertNull(started()); assertTrue(vm.lock.locked)
    r.onNodeWithText("JSON 저장").performClick(); calm(); assertNull(started())
    r.onNodeWithText("Markdown 저장").performClick(); calm(); assertNull(started())
    // 인증하면 한 번에 이어진다
    testAuth.pass=true; share(); val i=started(); assertNotNull(i); assertTrue("SECRET-AB2" in i!!.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!.getStringExtra(android.content.Intent.EXTRA_TEXT)!!); assertFalse(vm.lock.locked)
    r.onNode(hasSetTextAction() and hasText("대화 검색",substring=true)).performTextInput("SECRET-AB2"); calm(); Thread.sleep(300); r.waitForIdle(); assertTrue(r.onAllNodes(hasText("SECRET-AB2",substring=true)).fetchSemanticsNodes().size>1)
    r.onNodeWithText("JSON 저장").performClick(); calm(); assertEquals(android.content.Intent.ACTION_CREATE_DOCUMENT,started()?.action) }
  @Test fun noSsh(){ ready(); register(); send("안녕"); calm(); while(started()!=null){}; ui{ vm.lock.screenOff() }; testAuth.pass=false; testAuth.asked.clear()
    // SSH가 없는 대화는 묻지 않는다
    r.onAllNodesWithContentDescription("답변 공유").onLast().performClick(); calm(); assertNotNull(started()); r.onNodeWithContentDescription("대화 목록").performClick(); r.waitForIdle(); r.onAllNodesWithContentDescription("대화 메뉴").onFirst().performClick(); r.waitForIdle(); r.onNodeWithText("공유").performClick(); calm(); assertNotNull(started()); assertTrue(testAuth.asked.isEmpty()) }
  @Test fun endKey(){ ready(); val s=Backup.importJson("""{"format":"nodus-backup","sessions":[{"id":"zz","title":"끝","messages":[{"id":"end","role":"user","content":"질문"},{"id":"0","role":"assistant","content":"불러온 답변"}]}]}""").sessions
    val f=java.io.File(r.activity.cacheDir,"b.json").apply{ writeText(Backup.exportJson(s,Personalization())) }; ui{ vm.importBackup(android.net.Uri.fromFile(f)) }; calm(); ui{ vm.alert=null; vm.openSession("zz") }; r.waitForIdle(); r.onNodeWithText("불러온 답변").assertExists() }
}
