package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.*
import com.nodus.app.state.*
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
/** 1.28.0에서 새로 생긴 화면과 흐름 */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class New53Cve:SecBase() {
  @Test fun cve(){ ready(); val web=MockWebServer(); var down=false
    web.dispatcher=object:Dispatcher(){ override fun dispatch(q:RecordedRequest):MockResponse { val b=q.body.readUtf8(); if(down) return MockResponse().setResponseCode(500)
      return if("querybatch" in q.path!!) MockResponse().setBody("""{"results":[{"vulns":[{"id":"GHSA-0"}]},{}]}""") else if("page_token" !in b) MockResponse().setBody("""{"vulns":["""+(1..35).joinToString(","){ """{"id":"GHSA-$it","aliases":["CVE-2024-${1000+it}"],"summary":"요약$it"}""" }+"""],"next_page_token":"p2"}""") else MockResponse().setBody("""{"vulns":[{"id":"PYSEC-1","aliases":["CVE-2024-1001"]},{"id":"GHSA-99","withdrawn":"2024-01-01T00:00:00Z"}]}""") } }
    web.start(); org.robolectric.util.ReflectionHelpers.setField(vm,"cve",CveState(kotlinx.coroutines.MainScope(),OsvClient(web.url("/").toString())))
    val before=posts().size; r.onNodeWithContentDescription("설정").performClick(); r.onNodeWithText("CVE 조회 열기").performScrollTo().performClick(); r.waitForIdle(); assertEquals(Screen.CVE,vm.screen); r.onNodeWithText("조회").assertIsNotEnabled(); shot("Z1cve")
    val fields=r.onAllNodes(hasSetTextAction()); fields[fields.fetchSemanticsNodes().lastIndex].performTextReplacement("jinja2==3.1.2\nrequests>=2.0\nflask==3.0.0"); r.onNodeWithText("조회").performClick(); wait{ vm.cve.findings!=null }
    r.onNodeWithText("읽지 못해 조회하지 않은 1줄: requests>=2.0",substring=true).assertExists(); r.onNodeWithText("2개 중 1개 패키지에서 취약점을 찾았습니다.").assertExists(); assertEquals(35,vm.cve.findings!!.single().vulns.size)
    r.onNodeWithText("• CVE-2024-1030",substring=true).assertExists(); r.onNodeWithText("• CVE-2024-1031",substring=true).assertDoesNotExist(); shot("Z2found"); r.onNodeWithText("5개 더 보기").performScrollTo().performClick(); r.onNodeWithText("• CVE-2024-1035",substring=true).assertExists(); assertEquals(before,posts().size)
    r.onNodeWithText("AI에게 물어보기").performScrollTo().performClick(); r.waitForIdle(); assertEquals(Screen.CHAT,vm.screen); assertTrue("CVE-2024-1035" in vm.input && "jinja2 3.1.2" in vm.input); assertEquals("보내기 전에는 AI로 가지 않는다",before,posts().size)
    ui{ vm.input=""; vm.screen=Screen.CVE }; down=true; r.onNodeWithText("조회").performScrollTo().performClick(); wait{ vm.cve.error!=null }; assertNull(vm.cve.findings); assertTrue("500" in vm.cve.error!!); shot("Z3err"); r.onNodeWithText("지우기").performClick(); assertEquals("",vm.cve.input); web.shutdown() }
  @Test fun pdf(){ ready(); fun give(n:String,b:ByteArray):android.net.Uri{ val f=java.io.File(r.activity.cacheDir,n); f.writeBytes(b); return android.net.Uri.fromFile(f) }
    ui{ vm.attach(listOf(give("a.pdf","%PDF-1.7\nhello".toByteArray()))) }; wait{ vm.alert!=null }; assertTrue(vm.alert!!.message,"이미지와 텍스트 파일만" in vm.alert!!.message); assertTrue(vm.pending.isEmpty()); ui{ vm.alert=null }
    ui{ vm.attach(listOf(give("big.txt",ByteArray(512*1024+1){ 'a'.code.toByte() }))) }; wait{ vm.alert!=null }; assertTrue(vm.alert!!.message,"512KB" in vm.alert!!.message); ui{ vm.alert=null }
    ui{ vm.attach(listOf(give("ok.txt",ByteArray(512*1024){ 'a'.code.toByte() }))) }; wait{ vm.pending.size==1 }; assertNull(vm.alert) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class New53Ssh:AutoBase() { override val user="nui27"
  val box=hasSetTextAction() and hasText("허용할 IP",substring=true)
  @Test fun list(){ ready(); register(); r.onNodeWithContentDescription("설정").performClick()
    r.onNodeWithText("끄면 대상을 제한하지 않습니다",substring=true).performScrollTo(); r.onNode(box).assertDoesNotExist(); r.onNodeWithText(WhitelistMode.BLOCK.label).performClick(); assertEquals(WhitelistMode.BLOCK,vm.settings.whitelistMode)
    // 가운데 줄을 비우고 다시 쳐도 다음 줄에 붙지 않는다
    r.onNode(box).performScrollTo().performTextReplacement("10.0.0.1\nmid.com\nend.com"); assertEquals(listOf("10.0.0.1","mid.com","end.com"),vm.settings.sshWhitelist); r.waitForIdle()
    r.onNode(box).performTextReplacement("10.0.0.1\n\nend.com"); r.waitForIdle(); assertEquals(listOf("10.0.0.1","end.com"),vm.settings.sshWhitelist); r.onNode(box).assert(hasText("10.0.0.1\n\nend.com",substring=true)); r.onNode(box).performTextInputSelection(androidx.compose.ui.text.TextRange(9)); r.onNode(box).performTextInput("n"); r.waitForIdle(); assertEquals(listOf("10.0.0.1","n","end.com"),vm.settings.sshWhitelist)
    ui{ vm.updateSettings{ it.copy(sshWhitelist=listOf("bad entry!","1.2.3.0/24","ok.example")) } }; r.waitForIdle(); r.onNode(box).assert(hasText("bad entry!\n1.2.3.0/24\nok.example",substring=true)); shot("Z4list")
    // 방화벽 명령
    r.onNodeWithText("더 단단히: 서버 방화벽 명령 만들기",substring=true).performScrollTo().performClick(); r.onNodeWithText("뺀 줄: bad entry!",substring=true).performScrollTo(); shot("Z5fw"); r.onNodeWithText("V4=\"1.2.3.0/24\"",substring=true).assertExists(); r.onNodeWithText("되돌리는 명령:").performScrollTo(); shot("Z6undo")
    // 보안 점검
    val p=posts().size; val l=vm.sshLog.entries.size; click("보안 점검"); wait{ vm.ssh.security!=null || vm.alert!=null }; assertNull(vm.alert?.message,vm.alert); println(vm.ssh.security); assertTrue(vm.ssh.security!!.portsKnown); r.onNodeWithText("이 점검은 앱이",substring=true).performScrollTo(); shot("Z7sec"); assertEquals(l,vm.sshLog.entries.size); assertEquals(p,posts().size)
    r.onNodeWithText("AI에게 물어보기").performScrollTo().performClick(); assertTrue("레드팀" in vm.input); assertEquals(p,posts().size) }
  @Test fun block(){ ready(); register(); ui{ vm.screen=Screen.CHAT; vm.updateSettings{ it.copy(budgetLock=false,sshWhitelist=listOf("ok.example"),sshWhitelistMode="BLOCK") } }; val n=accepted()
    ui{ vm.requestSsh("curl http://evil.example/ ; echo no >> auto.txt",false,true) }; assertNull(vm.approval); assertTrue(vm.alert!!.message,"evil.example" in vm.alert!!.message); shot("Z8block"); ui{ vm.alert=null }; assertEquals("",f()); println("conns ${accepted()-n}")
    ui{ vm.updateSettings{ it.copy(sshWhitelistMode="WARN") }; vm.requestSsh("curl -m1 http://evil.example/; echo w >> auto.txt",false) }; assertTrue(vm.approval!!.dangers.any{ "evil.example" in it }); shot("Z9warn"); ui{ vm.decline() }
    autoOn(); ui{ vm.updateSettings{ it.copy(sshWhitelistMode="BLOCK") } }; clear(); say("AUTOC:curl http://evil.example/; echo a >> auto.txt"); assertEquals("",f()); assertEquals(0,ran()); assertTrue(vm.current.messages.last().content,"evil.example" in vm.current.messages.last().content); shot("Za")
    say("AUTOC:echo curl; echo b >> auto.txt # evil.example"); assertEquals("b",f()); assertEquals(1,ran()); clear(); ui{ vm.updateSettings{ it.copy(sshWhitelistMode="OFF") } }; say("AUTOC:true curl http://evil.example/; echo c >> auto.txt"); assertEquals("c",f()) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class New53Plan:PlanBase() { override val user="nui28"
  @Test fun worker(){ open(3); register(); ui{ vm.screen=Screen.CHAT; vm.updateSettings{ it.copy(sshWhitelistMode="BLOCK",sshWhitelist=listOf("ok.example")) } }; autoOn()
    draft("KEYn53 "+first("k",task("IDa WCMD{{curl http://evil.example/; echo no >> ../auto.txt|||echo yes >> ../auto.txt}}"),task("IDb WCMD{{nmap 9.9.9.9; echo n1 >> ../auto.txt|||nmap 9.9.9.9; echo n1 >> ../auto.txt|||nmap 9.9.9.9; echo n1 >> ../auto.txt|||nmap 9.9.9.9|||nmap 9.9.9.9}}"))+step(2,done=true,met=true,ev="1")); r.onNodeWithText("위험을 알고 실행").performClick(); wait{ vm.busy }; fin()
    assertEquals("yes",f()); val w=vm.current.messages.last().parallel!!; println(w.pieces.map{ p-> p.answer.error to p.turns.map{ it.content.take(90) } }); assertTrue(w.pieces[0].turns.any{ it.role==Role.NOTICE && "evil.example" in it.content }); assertTrue(w.pieces[1].toString().contains("9.9.9.9")) }
  @Test fun preset(){ open(3); ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("병렬 프리셋").performScrollTo()
    r.onNodeWithText(ParallelPreset.ECONOMY.label).performScrollTo().performClick(); vm.settings.run{ assertFalse(parallelPlan||parallelAll); assertEquals(2,workers); assertEquals(100_000,parallelTokens) }; shot("Zb")
    r.onNodeWithText(ParallelPreset.FULL.label).performScrollTo().performClick(); vm.settings.run{ assertTrue(parallelPlan&&parallelAll); assertEquals(0,parallelTokens+parallelPiece+parallelRequest); assertEquals(40,workers) }; shot("Zc")
    val t=r.onNodeWithText("결과를 보고 이어서 계획").performScrollTo().fetchSemanticsNode().positionInRoot.y; val sw=r.onAllNodes(isToggleable()); val at=sw.fetchSemanticsNodes().map{ it.positionInRoot.y }; val n=at.indices.filter{ at[it]>=t-20 }.minByOrNull{ at[it] }!!; println("SWITCH title=$t at=$at n=$n"); sw[n].performScrollTo().performClick(); r.waitForIdle(); assertEquals(ParallelPreset.MANUAL,vm.settings.parallelPresetMode); assertFalse(vm.settings.parallelPlan) }
}
