package com.nodus.app
import android.app.Application
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

class ArtUnit {
  fun out(cmd:String,o:String)=ChatMessage(role=Role.NOTICE,content=Ssh.report(cmd,o,"종료 코드 0 · 0.1초"))
  @Test fun proof(){ val t=listOf(ChatMessage(role=Role.ASSISTANT,content="LISTEN 0.0.0.0:22"),out("ss -tln","State\nLISTEN  0   128  0.0.0.0:22\n"),out("echo root:x:0","root:x:0"))
    assertTrue(Evidence.supports("LISTEN 0 128 0.0.0.0:22",t)); assertFalse("AI의 말은 근거가 아니다",Evidence.supports("LISTEN 0.0.0.0:22",t)); assertFalse("스스로 출력한 것",Evidence.supports("root:x:0",t)); assertFalse(Evidence.supports("22",t)); assertFalse(Evidence.supports("종료 코드 0 · 0.1초",t)); assertFalse(Evidence.supports("",t)); assertFalse(Evidence.supports("nothing",listOf(out("true","")))) }
  @Test fun split(){ assertEquals("a\nb" to "x\ny",Ssh.split(Ssh.report("a\nb","x\ny\n","끝"))); assertEquals("",Ssh.split(Ssh.report("a","","끝")).second); assertEquals("x",Ssh.split("> /ssh a\n--- OUTPUT ---\nx\nExit code 0").second) }
  @Test fun read(){ val t=listOf(out("ss","port 22 open"))
    val f=Evidence.findings("- **FINDING:** SSH가 열림 | **EVIDENCE:** `port 22 open`\nFINDING: 지어냄 | EVIDENCE: port 99 open\nFINDING: 근거 없음\n```\nFINDING: 코드 안 | EVIDENCE: port 22 open\n```",2,t); assertEquals(listOf("SSH가 열림","지어냄","근거 없음"),f.map{it.text}); assertEquals(listOf(true,false,false),f.map{it.proven}); assertEquals("port 22 open",f[0].quote)
    val k=Evidence.join(listOf(Finding(2,"지어냄")),f); assertEquals(3,k.size); assertEquals("지어냄",k[0].text); val k2=Evidence.join(k,listOf(Finding(2,"지어냄","q4444",true))); assertTrue(k2[0].proven); assertFalse("다른 조각은 못 바꾼다",Evidence.join(k,listOf(Finding(1,"지어냄","q4444",true)))[0].proven)
    val p=Piece(retest=listOf(0)); val v=Evidence.verdicts("VERDICT: F1 REFUTED | EVIDENCE: port 22 open\nVERDICT: F2 CONFIRMED | EVIDENCE: port 22 open",p,t,k); assertEquals(listOf(Verdict.REFUTED,Verdict.NONE,Verdict.NONE),v.map{it.verdict})
    assertEquals("근거가 없으면 판정하지 않는다",Verdict.NONE,Evidence.verdicts("VERDICT: F1 CONFIRMED | EVIDENCE: made up line",p,t,k)[0].verdict); assertEquals(Verdict.NONE,Evidence.verdicts("VERDICT: F1 UNCLEAR | x",p,t,k)[0].verdict); assertEquals(k,Evidence.verdicts("VERDICT: F9999 CONFIRMED | EVIDENCE: port 22 open",p,t,k)) }
  @Test fun anchor(){ val t=listOf(ChatMessage(role=Role.NOTICE,content=Ssh.report("ss","80 open nginx","끝")))
    val f=Evidence.findings("FINDING: nginx가 열림 | EVIDENCE: 80 open nginx | ASSET: 80/tcp\nFINDING: 버전 노출 | ASSET: nginx | EVIDENCE: 80 open nginx\nFINDING: 앵커 없음 | EVIDENCE: 80 open nginx",0,t)
    assertEquals(listOf("80/tcp","nginx",""),f.map{it.asset}); assertEquals(listOf("nginx가 열림","버전 노출","앵커 없음"),f.map{it.text}); assertTrue(f.all{it.proven})
    val assets=listOf(Asset("service","nginx"),Asset("port","80/tcp","nginx"))
    val w=Parallel(pieces=listOf(Piece(done=true)),findings=f.map{it.copy(proven=true)}); val m=Evidence.anchored(w,assets,9)
    assertEquals("앵커로 연결",listOf("port 80/tcp","service nginx"),m.take(2).map{it.parent}); assertEquals("이름으로 연결","service nginx",m[2].parent) }
  @Test fun graph(){ val a=listOf(Asset("service","nginx"),Asset("folder","nginx"),Asset("port","80/tcp","service nginx"),Asset("file","x.conf","folder nginx")); val t=Evidence.tree(a)
    assertEquals("종류까지 보고 잇는다",listOf(0 to "service nginx",1 to "port 80/tcp",0 to "folder nginx",1 to "file x.conf"),t.map{it.first to Evidence.label(it.second)})
    val w=Parallel(pieces=listOf(Piece(done=true)),facts=listOf(Fact(0,"설정이 옛것","folder nginx"),Fact(0,"조각 2가 끝남"),Fact(0,"없는 것","port 1"),Fact(0,"틀린 사실","service nginx")),findings=listOf(Finding(0,"8080/tcp가 열림","q",true),Finding(0,"nginx가 옛것","q",true),Finding(0,"거둬들인 것","q",true)),
      fixes=listOf(Correction(Correction.Kind.FACT,3,"틀린 사실","맞는 사실",listOf(0)),Correction(Correction.Kind.ASSET,-1,"finding 거둬들인 것","",listOf(0)))); val m=Evidence.anchored(w,a,9)
    assertEquals("자산에 대한 사실만, 거둬들인 것은 되살리지 않는다",listOf("설정이 옛것","8080/tcp가 열림","nginx가 옛것"),m.map{it.name}); assertEquals("folder nginx",m[0].parent); assertEquals("8080 안의 80에 잇지 않는다","",m[1].parent); assertEquals("service nginx",m[2].parent)
    assertEquals(listOf("fact 틀린 사실"),Evidence.disproved(w).map{it.wrong}); assertEquals("이번 것은 뺀다",listOf("옛 발견"),Evidence.earlier(m+Asset("finding","옛 발견"),w).map{it.name})
    assertTrue("모델이 발견을 지어 적지 못한다",Evidence.assets("ASSET: Finding | 확인됨 | nginx | confirmed by a separate re-check\nASSET: fact | x",1).isEmpty())
    val k=Evidence.merge(m,a,5); assertEquals("자산을 먼저 남긴다",a.map{it.name}.toSet()+"8080/tcp가 열림",k.map{it.name}.toSet()); assertTrue(Evidence.map(listOf(m[0])+a,60).startsWith("- service nginx"))
    val r=listOf(out("ss","port 22 open")); assertEquals("판정에 자산을 붙여도 읽는다",Verdict.CONFIRMED,Evidence.verdicts("VERDICT: F1 CONFIRMED | EVIDENCE: port 22 open | ASSET: port 22/tcp",Piece(retest=listOf(0)),r,listOf(Finding(0,"a")))[0].verdict)
    assertEquals(listOf(Fact(3,"열림","port 22/tcp"),Fact(3,"a | b")),Planner.facts("FACT: 열림 | ASSET: port 22/tcp\nFACT: a | b\nFACT: | ASSET: x",3,Parallel())) }
  @Test fun map(){ val a=Evidence.assets("ASSET: Port | 22/tcp | sshd | 모두에게 열림\nASSET: 혼자\nASSET: service | sshd\nASSET: file | /a\u202E\u0007b | - | ghp_"+"aB3d".repeat(9),5); assertEquals(3,a.size); assertEquals(Asset("port","22/tcp","sshd","모두에게 열림",5),a[0]); assertEquals("",a[2].parent); assertEquals("/ab",a[2].name); assertFalse("aB3daB3d" in a[2].note)
    val m=Evidence.merge(a,listOf(Asset("port","22/TCP","","닫힘",9)),10); assertEquals(3,m.size); assertEquals("닫힘",m[0].note); assertEquals("sshd",m[0].parent); assertEquals(2,Evidence.merge(a,emptyList(),2).size)
    assertEquals(listOf(0 to "sshd",1 to "22/tcp"),Evidence.tree(a.take(2)).map{it.first to it.second.name}); val loop=listOf(Asset("a","x","y"),Asset("a","y","x"),Asset("a","z","z")); assertEquals(3,Evidence.tree(loop).size)
    assertTrue(Evidence.map(List(1000){Asset("f","n$it")},500).length<=500) }
  @Test fun plan(){ val msgs=listOf(ChatMessage(role=Role.USER,content="q")); val ok=ChatMessage(role=Role.ASSISTANT,content="r"); val w=Parallel(pieces=listOf(Piece("a","a",answer=ok,done=true),Piece("b","b",answer=ok,done=true,retest=listOf(0))),goals=listOf(Goal("g")),facts=listOf(Fact(0,"사실")),findings=listOf(Finding(0,"발견","quote",true)),limit=40)
    assertTrue("이미 맡겼다",Evidence.waiting(w).isEmpty()); assertEquals(listOf(listOf(0)),Evidence.waiting(w.copy(pieces=w.pieces.take(1)))); assertTrue(Evidence.waiting(w.copy(pieces=listOf(Piece("a","a")))).isEmpty())
    val rep=Planner.report(msgs,w,emptySet(),listOf(Asset("port","22"))); assertTrue(rep,"1. Task 1: 사실" in rep && "F1 [task 1; evidence found" in rep && "- port 22" in rep && "at most 39 more" in rep)
    val reply="""{"goals":[{"number":1,"met":true,"evidence":[1]}],"add":[{"title":"c","task":"c","after":[1],"from":[1,7]}],"done":false}"""; val s=Planner.step(reply,w,emptySet(),msgs)!!; assertTrue(s.goals[0].met); assertEquals(listOf(0),s.added[0].from)
    val bad=w.copy(findings=listOf(w.findings[0].copy(verdict=Verdict.REFUTED))); assertFalse("틀린 근거로는 이루지 못한다",Planner.step(reply,bad,emptySet(),msgs)!!.goals[0].met)
    val m=Planner.message(s.added[0],2,w.copy(pieces=w.pieces+s.added),msgs)!!.content; assertTrue(m,"[Facts that led to your task]" in m && "[Findings so far]" in m); val mm=Pieces.mergeRequest("q",w.pieces,w.goals,bad.findings); assertTrue("REFUTED by a separate" in mm)
    val c=ChatSession(messages=listOf(ChatMessage(role=Role.ASSISTANT,parallel=bad.copy(pieces=w.pieces+s.added)))); assertEquals(c.messages[0].parallel,Backup.importJson(Backup.exportJson(listOf(c),Personalization())).sessions.single().messages[0].parallel) }
}
abstract class ArtBase:PlanBase() {
  fun found()=vm.current.messages.last().parallel!!.findings
  fun all(){ ready(); ui{ vm.updateSettings{ it.copy(parallel=true,parallelPlan=true,parallelAll=true,budgetLock=false,primaryModel="openai/gpt-4o-mini") } }; ui{ vm.setSshEnabled(true) }; register(); ui{ vm.screen=Screen.CHAT }; autoOn() }
  fun go(t:String){ begin2(t,"위험을 알고 실행") }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ArtA:ArtBase() { override val user="nui23"
  @Test fun retest(){ all(); ui{ vm.serverMap.clear() }; ui{ vm.updateSettings{ it.copy(parallelMore=listOf("openai/gpt-4o"),parallelLimit=2) } }
    val n=posts().size; go("KEYr1 "+first("k",task("IDa WCMD{{seq 7001 7004}} WF{{참 RT<<seq 7000 7003; seq 8000 8003>> RV<<CONFIRMED::7001 7002>>##7002|||거짓 RV<<REFUTED::8001 8002>>##7003|||지어냄 RV<<CONFIRMED::없는 줄>>##9999}} WA{{port | 22/tcp | sshd | open|||service | sshd}}"))+step(1)+step(2,done=true,met=true,ev="1")); fin(); show()
    println("FIND "+found().map{ listOf(it.text.take(4),it.proven,it.verdict) }+" P "+work().pieces.map{ it.title+"/"+it.model+"/"+it.retest+"/"+it.answer.error }); assertEquals(listOf(true,true,false),found().map{it.proven}); assertEquals(listOf(Verdict.CONFIRMED,Verdict.REFUTED,Verdict.NONE),found().map{it.verdict}); assertEquals(2,work().pieces.size); assertEquals(listOf(0,1,2),work().pieces[1].retest); assertNotEquals("다른 모델이 확인한다",work().pieces[0].model,work().pieces[1].model)
    assertTrue(work().merged); assertTrue("Planner가 판정을 본다",rp(n).any{ "confirmed by a separate re-check" in it && "REFUTED by" in it }); assertTrue(posts().last{ "turns the results of several workers" in it }.contains("REFUTED by a separate")); assertTrue(rp(n).any{ "- service sshd" in it && "port 22/tcp (in sshd): open" in it })
    r.onNodeWithText("발견 3개 · 재검증됨 1 · 틀림 1 펼치기").performScrollTo().performClick(); r.waitForIdle(); shot("R1find"); r.onNodeWithText("재검증에서 틀린 것으로 나옴").assertExists(); r.onNodeWithText("근거가 실제 출력에 없음").assertExists()
    // 다음 작업의 Planner가 지도를 본다
    clear(); val m=posts().size; draft("KEYr2 "+first("k",task("IDb"))); assertTrue(posts().drop(m).any{ "Known about the server" in it && "port 22/tcp" in it }); ui{ vm.cancelParallel() }
    ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("서버 지도 3개 펼치기").performScrollTo().performClick(); r.waitForIdle(); shot("R2map"); r.onNodeWithText("지도 지우기").performScrollTo().performClick(); r.waitForIdle(); r.onNodeWithText("서버 지도",substring=true).let{ r.onAllNodesWithText("서버 지도 3개 접기").assertCountEquals(0) } }
  /** 여럿이 동시에 알려도 하나도 잃지 않는다 */
  @Test fun many(){ all(); ui{ vm.updateSettings{ it.copy(parallelRetest=false,parallelMap=true) } }; ui{ vm.serverMap.clear() }
    go("KEYm1 "+first("k",*(1..40).map{ task("ID$it WCMD{{열림$it | ASSET: port ${it}00/tcp~~seq ${it}7001 ${it}7003}} WF{{발견$it##${it}7002}} WA{{port | ${it}00/tcp | sshd | open}}") }.toTypedArray())+step(40,done=true,met=true,ev="1")); fin(); val m=vm.serverMap.of(vm.settings.ssh!!); println("MANY ${work().seconds}s ${work().requests} "+m.groupingBy{it.kind}.eachCount()); assertTrue(work().pieces.all{it.ok})
    assertEquals(mapOf("port" to 40,"finding" to 40,"fact" to 40),m.groupingBy{it.kind}.eachCount()); (1..40).forEach{ i-> assertEquals("port ${i}00/tcp",m.single{it.name=="열림$i"}.parent) } }
  /** 중간에 멈춰도 알아낸 것은 남는다 */
  @Test fun halt(){ all(); ui{ vm.updateSettings{ it.copy(parallelMap=true,parallelRetest=true) } }; ui{ vm.serverMap.clear() }; go("KEYh1 "+first("k",task("IDa WCMD{{seq 7001 7003}} WF{{남는발견 RT<<sleep 20; seq 7000 7003>>##7002}} WA{{service | sshd}}"),task("IDb WCMD{{sleep 30}}"))); wait{ work().pieces[0].done && found().isNotEmpty() }; r.onNodeWithContentDescription("중단").performClick(); quiet()
    assertEquals(setOf("sshd","남는발견"),vm.serverMap.of(vm.settings.ssh!!).map{it.name.substringBefore(" ")}.toSet()) }
  @Test fun off(){ all(); ui{ vm.updateSettings{ it.copy(parallelRetest=false,parallelMap=false) } }; ui{ vm.serverMap.clear() }
    go("KEYo1 "+first("k",task("IDa WCMD{{seq 7001 7003}} WF{{참##7002}} WA{{port | 22/tcp | sshd | open}}"))+step(1,done=true,met=true,ev="1")); fin(); assertEquals(1,work().pieces.size); assertEquals(1,found().size); assertTrue(vm.serverMap.of(vm.settings.ssh!!).isEmpty()); assertTrue(work().goals[0].met) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ArtB:ArtBase() { override val user="nui24"
  /** 이뤘다고 끝낸 뒤 근거가 틀린 것으로 나오면 다시 계획한다 */
  @Test fun fake(){ all(); val n=posts().size; go("KEYf9 "+first("k",task("IDa WCMD{{seq 7001 7003}} WF{{참 RT<<sleep 4; seq 8000 8002>> RV<<REFUTED::8001>>##7002}}"))+step(1,done=true,met=true,ev="1")+step(2,listOf(task("IDn 다른 길")))+step(3,done=true,met=true,ev="3")); fin(); show()
    println("FAKE "+work().pieces.map{ it.title }+" goals "+work().goals+" plans "+work().plans.map{it.content}); assertEquals(3,work().pieces.size); assertTrue(work().goals[0].met); assertEquals(listOf(2),work().goals[0].evidence); assertTrue(rp(n).size>=3) }
  /** 막힌 모델의 일을 고른 다른 모델이 이어받는다 */
  @Test fun busy(){ all(); ui{ vm.updateSettings{ it.copy(parallelMore=listOf("openai/gpt-4o"),parallelLimit=2) } }; val t=System.currentTimeMillis()
    go("KEYb1 "+first("k",task("IDa PBUSY<<openai/gpt-4o-mini>>"),task("IDb"),task("IDc PBUSY<<openai/gpt-4o-mini>>"))+step(3,done=true,met=true,ev="1")); fin(); show(); println("BUSY "+work().pieces.map{ it.model+">"+it.answer.model+" "+it.answer.error }+" "+(System.currentTimeMillis()-t)); assertTrue(work().pieces.all{it.ok}); assertEquals("openai/gpt-4o",work().pieces[0].answer.model); assertNull(vm.alert) }
  /** 조각 하나의 한도와 같은 명령 되풀이 */
  @Test fun loops(){ all(); ui{ vm.updateSettings{ it.copy(parallelPiece=50_000) } }; go("KEYl1 "+first("k",task("IDa WCMD{{echo same|||echo same|||echo same|||echo other}}"))+step(1,done=true,met=true,ev="1")); fin(); show(); val p=work().pieces[0]; assertTrue(p.ok); assertEquals(1,p.turns.count{ "3 times in a row" in it.content }); assertEquals("알리기만 하고 멈추지 않는다",4,p.ran().size) }
  @Test fun lock(){ all(); go("KEYk1 "+first("k",task("IDa WCMD{{seq 7001 7003}} WF{{비밀발견 RT<<seq 7000 7002>> RV<<CONFIRMED::7001 7002>>##7002}}"))+step(2,done=true,met=true,ev="1")); fin(); r.onNodeWithText("발견 1개",substring=true).performScrollTo().performClick(); r.onNodeWithText("[1] 비밀발견",substring=true).assertExists(); ui{ vm.lock.screenOff() }; r.waitForIdle(); r.onAllNodesWithText("비밀발견",substring=true).assertCountEquals(0) }
}
