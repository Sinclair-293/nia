package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
abstract class SshUiBase:UiBase() {
  @org.junit.Before fun offMain(){ val seen=java.util.Collections.synchronizedSet(HashSet<String>()); androidx.compose.runtime.snapshots.Snapshot.registerGlobalWriteObserver{ val t=Thread.currentThread(); if(t!==android.os.Looper.getMainLooper().thread){ val st=t.stackTrace.filter{ "nodus" in it.className }.take(5).joinToString(" < "){ it.className.substringAfterLast('.')+"."+it.methodName+":"+it.lineNumber }; if(seen.add(st)) println("OFFMAIN ${t.name} $st") } } }
  open val user="nui"; val L get()=MockServer.log
  /** 화면만 보는 클래스는 끈다. 그래도 [register]를 부르면 계정을 잡는다. */
  open val needsServer get()=true
  @org.junit.Before fun account(){ if (needsServer) SshAccounts.use(user) }
  fun posts()=java.io.File(L).readLines().filter{it.startsWith("POST ")}
  fun sh(c:String):String { val p=ProcessBuilder("bash","-c",c).redirectErrorStream(true).start(); return p.inputStream.readBytes().decodeToString().also{ p.waitFor() }.trim() }
  fun set(l:String,v:String)=r.onNode(hasSetTextAction() and hasText(l)).performScrollTo().performTextReplacement(v)
  fun click(t:String)=r.onNodeWithText(t).performScrollTo().performClick()
  fun auto(){ if (vm.approval!=null) r.runOnUiThread{ vm.approval?.let(vm::approve) } }
  fun ssh(c:String,ask:Boolean){ vm.requestSsh(c,ask); vm.approval?.let(vm::approve) }
  open val port="2201"
  fun register(){ SshAccounts.use(user); (testSshKeys as SoftKeys).run{ dead=false; map.clear() }; sh("rm -rf /home/$user/.ssh /home/$user/nodus"); r.runOnUiThread{ vm.setSshEnabled(true); vm.ssh.check("127.0.0.1",port,user,"uipw!9") }; wait{ vm.ssh.offered!=null }; r.runOnUiThread{ vm.ssh.accept() }; try{ wait{ vm.settings.ssh!=null && !vm.ssh.working } }catch(e:Throwable){ throw AssertionError("${vm.ssh.error} ${vm.ssh.manualLine} ${vm.alert?.message} ${testAuth.asked} ${vm.lock.rules}",e) }; r.runOnUiThread{ vm.alert=null } }
  fun idle(ms:Long){ r.mainClock.advanceTimeBy(ms); r.waitForIdle() }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SshUiA:SshUiBase() {
  @Test fun off(){ ready(); assertFalse(vm.settings.sshEnabled)
    send("SSHASK GDB"); wait{ vm.streamingSessionId==null && vm.current.messages.size>=2 }; idle(1000); r.onNodeWithText("실행하고 AI에게 보내기").assertDoesNotExist(); r.onNodeWithText("SSH 실행 요청").assertDoesNotExist(); assertFalse("[SSH]" in posts().last())
    send("/ssh id"); assertEquals(AlertAction.SETTINGS,vm.alert!!.action); assertEquals("/ssh id",vm.input); assertEquals(2,vm.current.messages.size); r.runOnUiThread{ vm.alert=null; vm.ssh.check("127.0.0.1","2201","nui","x") }; assertFalse(vm.ssh.working); r.runOnUiThread{ vm.input="" }
    r.onNodeWithContentDescription("설정").performClick(); r.onNodeWithText("서버 주소").assertDoesNotExist()
    val tg=isToggleable() and hasAnySibling(hasText("SSH 사용")); r.onNode(tg).performScrollTo(); shot("S1off"); r.onNode(tg).performClick(); shot("S2agree")
    for (t in listOf("처리하는 정보","쓰는 목적","기기에 저장하는 것","저장하지 않는 것","서버에 남기는 것","보내는 곳","보관 기간과 삭제","위험할 수 있는 점")) r.onNodeWithText(t).assertExists()
    r.onNodeWithText("보관 기간과 삭제").performScrollTo(); shot("S3agree2"); r.onNodeWithText("취소").performClick(); assertFalse(vm.settings.sshEnabled)
    r.onNode(tg).performClick(); r.onNodeWithText("위험을 이해했고 동의함").performClick(); assertTrue(vm.settings.sshEnabled); sh("rm -rf /home/nui/.ssh /home/nui/nodus"); (testSshKeys as SoftKeys).map.clear()
    set("서버 주소"," 127.0.0.1 "); set("포트","2201"); set("아이디","nui"); set("비밀번호 (저장 안 함)","uipw!9"); shot("S4form"); click("연결"); wait{ vm.ssh.offered!=null }; shot("S5key"); r.onNodeWithText("취소").performClick(); assertNull(vm.settings.ssh); assertEquals("",sh("ls /home/nui/nodus /home/nui/.ssh 2>/dev/null"))
    set("비밀번호 (저장 안 함)","bad"); click("연결"); wait{ vm.ssh.offered!=null }; r.onNodeWithText("같음 · 등록").performClick(); wait{ vm.ssh.error!=null }; shot("S6bad"); assertNull(vm.settings.ssh)
    click("연결"); wait{ vm.ssh.offered!=null }; r.onNodeWithText("같음 · 등록").performClick(); wait{ vm.ssh.manualLine!=null }; r.onNodeWithText("아래 줄을",substring=true).performScrollTo(); shot("S7manual"); assertTrue(vm.ssh.manualLine!!.startsWith("restrict ecdsa-sha2-nistp256 "))
    set("비밀번호 (저장 안 함)","uipw!9"); click("연결"); wait{ vm.ssh.offered!=null }; r.onNodeWithText("같음 · 등록").performClick(); wait{ vm.settings.ssh!=null && !vm.ssh.working }; assertEquals("서버를 등록했습니다.",vm.alert!!.message); r.runOnUiThread{ vm.alert=null }; r.onNodeWithText("서버 삭제").performScrollTo(); shot("S8done")
    // 저장된 파일에 비밀번호도 평문 주소도 없다
    Thread.sleep(500); val all=vm.getApplication<android.app.Application>().dataDir.walkTopDown().filter{it.isFile}.joinToString("\n"){ it.readText(Charsets.ISO_8859_1) }; assertFalse("uipw!9" in all); assertFalse("127.0.0.1" in all.replace(Regex("127\\.0\\.0\\.1:\\d+"),"")); assertFalse("hostKey" in all)
    // 다시 켜도 남아 있다
    var again:ChatViewModel?=null; r.runOnUiThread{ again=ChatViewModel(r.activity.application) }; assertEquals(vm.settings.ssh,again!!.settings.ssh); assertTrue(again!!.settings.sshEnabled)
    click("서버 삭제"); shot("S9del"); r.onNode(hasText("삭제") and hasAnyAncestor(isDialog())).performClick(); wait{ vm.settings.ssh==null && !vm.ssh.working }; assertNull(vm.alert); assertEquals("",sh("cat /home/nui/.ssh/authorized_keys")); assertNull(testSshKeys.load("nodus-ssh"))
    // 확인하는 동안 설정을 떠나면 창이 뜨지 않는다
    r.runOnUiThread{ vm.ssh.check("127.0.0.1","2201","nui","x"); vm.ssh.clear() }; wait{ !vm.ssh.working }; assertNull(vm.ssh.offered)
    r.onNode(tg).performScrollTo().performClick(); assertFalse(vm.settings.sshEnabled); r.onNodeWithText("서버 주소").assertDoesNotExist()
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SshUiB:SshUiBase() { override val user="nui2"
  @Test fun chat(){ ready(); r.runOnUiThread{ vm.updateSettings{ it.copy(budgetLock=false) }; vm.setSshEnabled(true) }
    val go="실행하고 AI에게 보내기"
    send("SSHASK GDB"); wait{ vm.streamingSessionId==null && vm.current.messages.size>=2 }; r.onNodeWithText("서버 등록하기").assertExists(); assertFalse("[SSH]" in posts().last()); register()
    r.mainClock.autoAdvance=true; send("SSHASK GDB 둘"); wait{ vm.current.messages.last().content.contains("nodus-ssh") }; r.onAllNodesWithText(go).assertCountEquals(1); wait{ vm.streamingSessionId==null }; assertTrue("[SSH]" in posts().last()); assertFalse("127.0.0.1" in posts().last() || "nui2" in posts().last()); idle(1000); shot("S10ask")
    val b=r.onAllNodesWithText(go); assertEquals("",sh("ls /home/nui2/nodus")); val n=vm.current.messages.size
    b.onLast().performScrollTo().performClick(); assertEquals(vm.current.id,vm.sshSessionId); assertTrue(vm.busy); wait{ vm.sshSessionId==null && vm.streamingSessionId==null && vm.current.messages.size==n+2 }
    val res=vm.current.messages[n]; println(res.content); assertEquals(Role.USER,res.role); assertTrue("SIGSEGV" in res.content && "rip" in res.content && "종료 코드 0" in res.content); assertTrue("SIGSEGV" in posts().last()); shot("S11result")
    // 숨은 문자와 긴 명령
    send("SSHASK BAD"); wait{ vm.streamingSessionId==null && "202e".toInt(16).toChar() in vm.current.messages.last().content }; idle(1000); r.onNodeWithText("보이지 않는 문자가 섞여 있어 실행하지 않습니다.").assertExists(); r.onAllNodesWithText(go).assertCountEquals(0); shot("S12bad"); r.runOnUiThread{ vm.requestSsh("echo \u202e",true); assertNotNull(vm.alert); assertFalse(vm.busy); assertNull(vm.approval); vm.alert=null }
    send("SSHASK LONG"); wait{ vm.streamingSessionId==null && "line59" in vm.current.messages.last().content }; idle(1000); r.onNode(hasText("echo line59",substring=true) and hasText("echo line0",substring=true)).assertExists(); shot("S13long")
    // 멈추기
    send("SSHASK SLOW"); wait{ vm.streamingSessionId==null && "sleep 40" in vm.current.messages.last().content }; idle(1000); r.onAllNodesWithText("실행만").onLast().performScrollTo().performClick(); wait{ "go" in vm.current.messages.last().content }; shot("S14run"); r.onNodeWithContentDescription("중단").performClick(); wait{ vm.sshSessionId==null }; assertTrue(vm.current.messages.last().content.endsWith("중단됨")); Thread.sleep(800); assertEquals("",sh("ps -o stat=,args= -u nui2 | grep -v ^Z | grep sleep")); assertEquals(Role.NOTICE,vm.current.messages.last().role)
    // 직접 입력
    send("/ssh for i in \$(seq 1 700); do echo \"n\$i 'q'\"; done"); assertNotNull(vm.approval); assertTrue(vm.input.startsWith("/ssh for")); idle(700); shot("S14b"); r.onNode(hasText("실행") and hasAnyAncestor(isDialog())).performClick(); wait{ vm.sshSessionId==null && "종료 코드 0" in vm.current.messages.last().content }; assertEquals("",vm.input); assertTrue("n700 'q'" in vm.current.messages.last().content); val p=posts().size; shot("S15typed"); val m=vm.current.messages.size
    r.onNodeWithText("AI에게 보내기").performScrollTo().performClick(); wait{ vm.streamingSessionId==null && vm.current.messages.size==m+1 }; assertEquals(p+1,posts().size); assertTrue("n700 'q'" in posts().last()); r.onNodeWithText("AI에게 보내기").assertDoesNotExist()
    // 실행 중 다른 대화로 옮기면 보내지 않는다
    val here=vm.current.id; val q=posts().size; r.runOnUiThread{ ssh("sleep 1; echo z",true); assertTrue(vm.busy) }; wait{ "[" in vm.current.messages.last().content || vm.current.messages.last().role==Role.NOTICE }; r.runOnUiThread{ vm.newChat() }; wait{ vm.sshSessionId==null }; Thread.sleep(300); r.waitForIdle(); assertEquals(q,posts().size); r.runOnUiThread{ vm.openSession(here) }; wait{ vm.current.id==here }; assertTrue(vm.current.messages.last().content,"z\n종료 코드 0" in vm.current.messages.last().content)
    // 실패하면 보내지 않는다
    sh("mv /home/nui2/nodus /home/nui2/x"); r.runOnUiThread{ ssh("id",true) }; wait{ vm.sshSessionId==null }; assertEquals(q,posts().size); assertTrue("폴더가 없습니다" in vm.current.messages.last().content); shot("S16err"); sh("mv /home/nui2/x /home/nui2/nodus")
    // 끄면 실행 중인 명령도 멈추고 버튼이 사라진다
    r.runOnUiThread{ ssh("sleep 41",true); vm.setSshEnabled(false) }; wait{ vm.sshSessionId==null }; r.onNodeWithText(go).assertDoesNotExist(); r.runOnUiThread{ vm.requestSsh("id",false); assertNull(vm.approval); assertFalse(vm.busy) }; assertNotNull(vm.settings.ssh); r.runOnUiThread{ vm.alert=null }
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1205dp-h753dp-land-xhdpi")
class SshUiC:SshUiBase() { override val user="nui11"
  @Test fun english(){ ready(); r.runOnUiThread{ vm.updateSettings{ it.copy(language="EN") } }; r.onNodeWithContentDescription("Settings").performClick(); val tg=isToggleable() and hasAnySibling(hasText("Use SSH")); r.onNode(tg).performScrollTo().performClick(); shot("S20en"); r.onNodeWithText("Left on your server").performScrollTo(); shot("S21en"); r.onNodeWithText("I understand the risks and agree").performClick(); r.onNodeWithText("Server address").performScrollTo(); shot("S22en") 
    val han=Regex("[가-힣]"); val nodes=r.onAllNodes(SemanticsMatcher("ko"){ n-> n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text){ emptyList() }.any{ han.containsMatchIn(it.text) } }).fetchSemanticsNodes().map{ it.config[androidx.compose.ui.semantics.SemanticsProperties.Text].toString() }; println("KO $nodes") }
}
