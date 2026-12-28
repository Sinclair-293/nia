package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
class PlanUnit {
  fun u(t:String,vararg f:String)=ChatMessage(role=Role.USER,content=t,attachments=f.map{ Attachment(id=it,name="$it.c",size=3) })
  fun ok(t:String,c:String="OUT",after:List<Int> =emptyList())=Piece(title=t,task=t,done=true,started=true,after=after,answer=ChatMessage(role=Role.ASSISTANT,content=c))
  fun bad(t:String)=Piece(title=t,task=t,done=true,answer=ChatMessage(role=Role.ASSISTANT,error="오류 500"))
  @Test fun start(){
    val m=listOf(u("요청","a","b"))
    fun p(tasks:String,goals:String="\"목표\"")=Planner.start("""설명 {"goals":[$goals],"reason":"r","tasks":[$tasks]} 끝""",m)
    val s=p("""{"title":"가","task":"A"},{"title":"나","task":"B","after":[1],"files":["f2"],"messages":[1]}""")!!
    assertEquals(listOf(emptyList(),listOf(0)),s.pieces.map{it.after}); assertEquals(listOf("b"),s.pieces[1].files); assertEquals(listOf(m[0].id),s.pieces[1].messages); assertEquals(listOf("목표"),s.goals.map{it.text}); assertFalse(s.goals[0].met)
    // 뒤에 적은 일을 기다려도 된다. 서로 기다리거나 자신이나 없는 일을 기다리면 안 된다
    assertNotNull(p("""{"task":"A","after":[2]},{"task":"B"}""")); assertNull(p("""{"task":"A","after":[2]},{"task":"B","after":[1]}""")); assertNull(p("""{"task":"A","after":[1]}""")); assertNull(p("""{"task":"A","after":[3]}""")); assertNull(p("""{"task":"A","after":[0]}""")); assertNull(p("""{"task":"A","after":["x"]}"""))
    assertNull(p("""{"task":"A","files":["f9"]}""")); assertNull(p("""{"task":""}""")); assertNull(p("""{"task":"A"}""",goals="")); assertTrue(p("")!!.pieces.isEmpty()); assertNull(Planner.start("아니오",m)); assertNull(Planner.start("""{"goals":["a"]}""",m)); assertNull(p(List(41){"""{"task":"A$it"}"""}.joinToString(",")))
    assertEquals(5,p("""{"task":"A"}""",List(9){"\"g$it\""}.joinToString(","))!!.goals.size)
  }
  @Test fun step(){
    val m=listOf(u("요청","a")); val w=Parallel(goals=listOf(Goal("g1"),Goal("g2")),pieces=listOf(ok("T1"),bad("T2"),Piece(title="T3",task="T3",after=listOf(1)),Piece(title="T4",task="T4")))
    fun s(j:String,started:Set<Int> =emptySet())=Planner.step(j,w,started,m)
    val a=s("""{"goals":[{"number":1,"met":true,"evidence":[1]},{"number":2,"met":true,"evidence":[2]}],"reason":"이유","add":[{"task":"N5","after":[1]},{"task":"N6","after":[5,2]},{"task":"T1"},{"task":"N8","after":[7]},{"task":"N9","after":[99]},{"task":"T2"}],"drop":[3,1,4]}""",setOf(3))!!
    assertTrue(a.goals[0].met); assertFalse("실패한 일은 근거가 아니다",a.goals[1].met); assertEquals(setOf(2),a.dropped); assertFalse(a.done); assertEquals("이유",a.reason)
    assertEquals(listOf("N5","N6","N8","T2"),a.added.map{it.task}); assertEquals(listOf(listOf(0),listOf(4),listOf(0),emptyList()),a.added.map{it.after})
    assertNull(s("음")); val e=s("{}")!!; assertTrue(e.added.isEmpty()&&!e.done&&e.dropped.isEmpty()&&e.goals==w.goals); assertTrue(s("""{"done":true}""")!!.done)
    // 근거 없이 이뤘다고 하면 믿지 않는다. 이뤘다고 했던 것을 되돌릴 수 있다
    assertFalse(s("""{"goals":[{"number":1,"met":true,"evidence":[]}]}""")!!.goals[0].met)
    val full=w.copy(pieces=List(39){ok("K$it")}); assertEquals(1,Planner.step("""{"add":[{"task":"x"},{"task":"y"}]}""",full,emptySet(),m)!!.added.size)
  }
  @Test fun texts(){
    val m=listOf(u("예전"),ChatMessage(role=Role.ASSISTANT,content="답"),u("요청 REQ","a")); val w=Parallel(goals=listOf(Goal("g1")),pieces=listOf(ok("T1","R1 "+"가".repeat(90000)),ok("T2","R2"),bad("T3"),Piece(title="T4",task="할일4",after=listOf(0)),Piece(title="T5",task="T5",done=true,skipped=true)))
    val r=Planner.report(m,w,setOf(3)); println(r.take(200)); assertTrue("message 3, file f1: a.c" in r); assertTrue("[Task 4: T4] running" in r && "[Task 3: T3] failed: 오류 500" in r && "[Task 5: T5] dropped" in r); assertTrue("number 6" in r && "at most 35" in r); assertTrue("${r.length}",r.length<20000)
    assertTrue("waiting for 1" in Planner.report(m,w,emptySet()))
    val t=Planner.message(w.pieces[3],3,w,m)!!.content; assertTrue("(Task 1: T1)" in t && "- Task 2, T2: R2" in t && "- g1" in t && t.endsWith("[Your task]\n할일4")); assertFalse("T3" in t||"T5" in t); assertTrue(t.length<42000)
    assertNull(Planner.message(Piece(task="x",messages=listOf("none")),4,w,m)); assertTrue(Planner.message(Piece(task="x",messages=listOf(m[0].id)),4,w,m)!!.content.let{ "예전" in it && it.endsWith("[Your task]\nx") })
    // 합치기: 뺀 조각은 넣지 않고, 빠진 값은 문제로 보지 않되 지어낸 값은 찾는다
    val req=Pieces.mergeRequest("q",w.pieces,w.goals); assertTrue("[Goals]\n1. g1" in req && "[Result 3" in req); assertFalse("[Result 5" in req); assertFalse("### [5]" in Pieces.join(w.pieces))
    val p=listOf(ok("A","주소 0x401136 값 77123"),ok("B","0x401200"),w.pieces[4]); val c=MergeCheck.check("답은 0x401136 [1]",p,"q",all=false); assertEquals(0,c.problems); assertTrue(c.lost.isEmpty()&&c.unmentioned.isEmpty()); assertTrue(MergeCheck.check("답은 0x401136 [1]",p,"q").problems>0); assertEquals(listOf("0xdeadbeef"),MergeCheck.check("답은 0xdeadbeef [1]",p,"q",all=false).added)
  }
  @Test fun effort(){ val all=ModelInfo(id="a",reasoning=ReasoningSupport(efforts=listOf("low","medium","high"))); val sw=ModelInfo(id="b",reasoning=ReasoningSupport()); val L=ReasoningEffort.LOW; val N=ReasoningEffort.NONE
    assertEquals(L,quickEffort(all,ReasoningEffort.HIGH,true)); assertEquals(N,quickEffort(all,ReasoningEffort.HIGH,false)); assertEquals(L,quickEffort(all,ReasoningEffort.AUTO,true)); assertEquals(N,quickEffort(sw,ReasoningEffort.AUTO,true)); assertEquals(N,quickEffort(all,N,true)); assertEquals(ReasoningEffort.MINIMAL,quickEffort(all,ReasoningEffort.MINIMAL,true)); assertEquals(N,quickEffort(null,ReasoningEffort.MAX,true)) }
}
abstract class PlanBase:WorkBase() {
  fun task(t:String,after:String="",title:String=t.substringBefore(' '))="""{"title":"$title","task":"$t","after":[$after],"messages":[],"files":[]}"""
  fun first(key:String,vararg t:String)="PLAN:"+"""{"goals":["목표하나 $key"],"reason":"처음 계획","tasks":["""+t.joinToString(",")+"]}§"
  fun step(n:Int,add:List<String> =emptyList(),drop:String="",done:Boolean=false,met:Boolean=false,ev:String="",why:String="이유$n")="STEP$n:"+"""{"goals":[{"number":1,"met":$met,"evidence":[$ev]}],"reason":"$why","add":["""+add.joinToString(",")+"""],"drop":[$drop],"done":$done}§"""
  fun open(limit:Int=3){ ready(); ui{ vm.updateSettings{ it.copy(parallel=true,parallelPlan=true,parallelAll=false,parallelLimit=limit,budgetLock=false,primaryModel="openai/gpt-4o-mini") } } }
  fun wk(from:Int)=kinds(from,"[Worker]"); fun rp(from:Int)=kinds(from,"You lead several AI workers")
  fun begin2(t:String,b:String="시작"){ draft(t); r.onNodeWithText(b).performClick(); wait{ vm.busy } }
  /** 앱의 기다림(2초 모으기, 다시 보내기)이 실제 시간과 비슷하게 흐르게 한다. STEPn은 n개가 끝났을 때 Planner가 하는 답이다. */
  fun flow(ms:Long=60000,c:()->Boolean){ val end=System.currentTimeMillis()+ms; while(!c()){ check(System.currentTimeMillis()<end){ "시간 초과" }; org.robolectric.shadows.ShadowLooper.idleMainLooper(50,java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(40) }; r.waitForIdle() }
  fun fin(){ flow{ vm.current.messages.lastOrNull()?.parallel!=null && !vm.busy }; quiet() }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class PlanA:PlanBase() {
  @Test fun flow(){ open()
    // 처음 둘은 동시에, 셋째는 첫째 뒤에. 첫 결과를 보고 넷째를 더하고, 마지막에 끝낸다
    val n=posts().size
    draft("먼저 찾고 그 결과로 KEYa1 "+first("k",task("IDa PSLEEP1 PVAL0x401136"),task("IDb PSLEEP3"),task("IDc 앞의 결과로","1"))+step(1,listOf(task("IDd 확인","1,3")))+step(4,done=true,met=true,ev="4"))
    val d=vm.parallelDraft!!; assertTrue(d.planned); assertEquals(listOf(emptyList(),emptyList(),listOf(0)),d.pieces.map{it.after}); shot("P1draft"); r.onNodeWithText("이 계획으로 시작할까요?").assertExists(); r.onNodeWithText("조각 1 다음에 시작").assertExists(); r.onNodeWithText("호출 수는 정해져 있지 않습니다",substring=true).assertExists()
    r.onNodeWithText("시작").performClick(); wait{ vm.busy }; flow{ work().pieces.count{it.started}>=2 }; assertFalse(work().pieces[2].started); shot("P2run"); fin(); show()
    val w=work(); assertEquals(4,w.pieces.size); assertTrue(w.pieces.all{it.ok}); assertTrue(w.merged); assertTrue(w.goals[0].met); assertEquals(listOf(3),w.goals[0].evidence); assertFalse(w.planning); println("PLANS "+w.plans.map{it.content}+" req=${w.requests}")
    val p=wk(n); assertEquals(4,p.size); val c=p.single{"IDc 앞의" in it.substringAfterLast("[Your task]")}; assertTrue("앞 일의 결과를 받는다","0x401136" in c && "Results your task builds on" in c); assertFalse("[SSH]" in c||"Autonomous" in c)
    assertEquals(posts().size-n,w.requests); assertEquals(w.requests*0.01,w.cost,1e-9); assertTrue(rp(n).size in 2..4); shot("P3done"); r.onNodeWithText("Planner가 달성으로 판단",substring=true).assertExists(); r.onNodeWithText("이어서 계획하기").assertExists(); assertNull(vm.alert)
    val s=vm.current; assertEquals(s.messages.last().parallel,Backup.importJson(Backup.exportJson(listOf(s),Personalization())).sessions.single().messages.last().parallel)
  }
  @Test fun fails(){ open(2)
    // 실패한 일을 다른 방법으로 다시 맡긴다. 실패한 일을 기다리던 것은 뺀다
    var n=posts().size; begin2("KEYf1 "+first("k",task("IDa PFAIL"),task("IDb 뒤","1"))+"STEP0:"+step(1,listOf(task("IDc 다른 방법")),drop="2").removePrefix("STEP1:")+step(1,done=true,met=true,ev="3")); fin(); show()
    assertEquals(listOf(false,false,true),work().pieces.map{it.ok}); assertTrue(work().pieces[1].skipped); assertTrue(work().merged); assertTrue(work().goals[0].met); shot("P4fail"); r.onNodeWithText("못 끝낸 조각 1개부터 이어서 하기").assertExists()
    // Planner가 답하지 못하면 하던 일은 끝내고, 시작하지 못한 것은 이유를 적는다
    n=posts().size; begin2("KEYf2 RFAIL "+first("k",task("IDa PFAIL"),task("IDb 뒤","1"),task("IDc PSLEEP1.5"),task("IDd 그다음","3"))); fin(); show(); assertEquals(listOf(false,false,true,true),work().pieces.map{it.ok}); assertTrue("앞 일이" in work().pieces[1].answer.error!!); assertEquals(2,work().plans.size); assertTrue(work().plans.all{it.error!=null}); assertTrue(work().merged); shot("P5noplan"); r.onNodeWithText("다시 계획하지 못해",substring=true).assertExists()
    // 읽을 수 없는 계획과 나눌 필요 없는 일은 평소처럼 보낸다
    ui{ vm.newChat() }; r.waitForIdle(); type("PLAN:말이 안 됨§"); r.onNodeWithContentDescription("병렬 작업").performClick(); quiet(); assertNull(vm.parallelDraft); assertTrue(vm.current.messages.any{"계획을 읽을 수 없습니다" in it.content}); assertNull(vm.current.messages.last().parallel)
    // 한 번 읽을 수 없어도 다시 물어 이어 간다
    begin2("KEYf4 RONCE "+first("k",task("IDa 바로"))+step(1,done=true,met=true,ev="1")); fin(); assertEquals(listOf(true,false),work().plans.map{it.error!=null}); assertTrue(work().goals[0].met)
    // 모두 실패하면 합치지 않는다
    begin2("KEYf3 "+first("k",task("IDa PFAIL"))+step(1,done=true)); fin(); assertNull(work().merge); assertFalse(work().goals[0].met)
  }
  @Test fun stop(){ open(2)
    // 중단하면 새로 시작하는 것도, 다시 계획하는 것도 없다. 이어서 하면 못 끝낸 것부터 한다
    val n=posts().size; begin2("KEYs1 "+first("k",task("IDa 바로"),task("IDb PSLEEP4"),task("IDc PSLEEP2","1"),task("IDd 뒤","3"))+step(1)+step(4,done=true,met=true,ev="4")); flow{ work().pieces[0].ok && work().pieces[2].started }
    r.onNodeWithContentDescription("중단").performClick(); quiet(); val k=posts().size; Thread.sleep(4500); quiet(); assertEquals(k,posts().size); assertEquals(listOf(true,false,false,false),work().pieces.map{it.ok}); assertFalse(work().pieces[3].started); assertFalse(work().planning); assertNull(work().merge); assertNull(vm.alert); shot("P6stop")
    r.onNodeWithText("못 끝낸 조각 3개부터 이어서 하기").performScrollTo().performClick(); wait{ vm.parallelDraft!=null }; assertEquals(listOf(1,2,3),vm.parallelDraft!!.indexes); assertEquals(listOf(2),vm.parallelDraft!!.pieces[2].after); shot("P7again"); r.onNodeWithText("시작").performClick(); wait{ vm.busy }; fin(); show(); assertTrue(work().pieces.all{it.ok}); assertEquals(4,work().pieces.size); assertTrue(work().merged); assertTrue(work().goals[0].met)
    // 다 끝난 뒤에는 다음 계획부터 받는다
    val c=work().cost; val before=posts().size; r.onNodeWithText("이어서 계획하기").performScrollTo().performClick(); wait{ vm.parallelDraft!=null }; assertTrue(vm.parallelDraft!!.pieces.isEmpty()); shot("P8more"); r.onNodeWithText("시작").performClick(); wait{ vm.busy }; fin(); assertEquals(1,rp(before).size); assertTrue(work().merged); assertTrue(work().cost>c)
  }
  @Test fun keep(){ open(2)
    // 끝났다고 해도 돌고 있는 조각은 끝까지 둔다. 아직 시작하지 않은 것만 뺀다
    begin2("KEYk1 "+first("k",task("IDa 바로"),task("IDb PSLEEP6"),task("IDc 뒤","2"))+step(1,done=true,met=true,ev="1")); fin(); show(); assertEquals(listOf(true,true,false),work().pieces.map{it.ok}); assertTrue(work().pieces[2].skipped); assertNull(work().pieces[1].answer.error); assertEquals(1,work().plans.size)
    // 결과에 든 비밀은 묻지 않고 가려서 넘긴다. 화면의 원본은 그대로다
    val n=posts().size; begin2("KEYk2 "+first("k",task("IDa PSECRET"),task("IDb 뒤","1"))+step(1)+step(2,done=true)); fin(); assertNull(vm.secretQuestion); val key="ghp_"+"a1B2".repeat(9); assertTrue(key in work().pieces[0].answer.content); assertTrue(posts().drop(n).none{ key in it }); assertTrue(wk(n).any{"REDACTED" in it})
  }
  @Test fun busy(){ open(2)
    // 붐벼서 거절당하면 기다렸다가 다시 보낸다
    val n=posts().size; begin2("KEYb1 RBUSY "+first("k",task("IDa 바로"))+step(1,done=true,met=true,ev="1")); fin(); assertEquals(2,rp(n).size); assertNull(work().plans.single().error); assertTrue(work().goals[0].met); assertTrue(work().merged)
    // 앱이 죽어도 끝난 것은 남는다
    val s=vm.current.messages.last(); val half=s.copy(parallel=s.parallel!!.copy(planning=true,merge=null,pieces=s.parallel!!.pieces+Piece(title="x",task="x",after=listOf(0)))); val settled=Pieces.settle(half,"끊김").parallel!!; assertFalse(settled.planning); assertEquals("끊김",settled.pieces[1].answer.error) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class PlanB:PlanBase() { override val user="nui17"
  @Test fun shell(){ open(3); ui{ vm.setSshEnabled(false); vm.updateSettings{ it.copy(ssh=null) } }; quiet()
    // 매우 위험은 항상 보이고, 서버가 없으면 켤 수 없다
    ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNode(tg1).performScrollTo().assertIsNotEnabled().assertIsOff(); r.onNodeWithText("본인 서버를 등록하면 켤 수 있습니다",substring=true).assertExists(); shot("P9danger")
    register(); r.waitForIdle(); r.onNode(tg1).performScrollTo().assertIsEnabled(); r.onNodeWithText("본인 서버를 등록하면 켤 수 있습니다",substring=true).assertDoesNotExist(); ui{ vm.screen=Screen.CHAT }; autoOn()
    val n=posts().size; val t="KEYz1 "+first("k",task("IDa WCMD{{echo sa >> ../auto.txt; sleep 1; echo PORT2201|||echo a2 >> ../auto.txt}}"),task("IDb WCMD{{echo sb >> ../auto.txt; sleep 1}}"),task("IDc WCMD{{echo sc >> ../auto.txt; tail -n 3 ../auto.txt}}","1"))+step(1)+step(3,listOf(task("IDe WCMD{{echo se >> ../auto.txt; ss -ltn | head -3}}","3")))+step(4,done=true,met=true,ev="4")
    draft(t); assertNotNull(vm.parallelDraft!!.server); shot("P10warn"); r.onNodeWithText("앱이 막지는 않습니다",substring=true).assertExists(); assertEquals("",f()); begin3(); fin(); show(); println(f())
    assertTrue(work().pieces.all{it.ok}); assertTrue(work().merged); val l=f().lines(); assertTrue(l.indexOf("a2")<l.indexOf("sc")); assertEquals(setOf("sa","sb"),l.take(2).toSet()); assertTrue(work().pieces.all{ it.ran().isNotEmpty() })
    val w=wk(n); assertTrue(w.all{"[Autonomous worker]" in it && "Stay on this server" in it && "You may read the files" in it}); assertTrue(rp(n).all{"The work covers this server only" in it}); assertTrue("run shell commands" in kinds(n,"You plan work for several").single())
    assertEquals(posts().size-n,work().requests); shot("P11done")
  }
  fun begin3(){ r.onNodeWithText("위험을 알고 실행").performClick(); wait{ vm.busy } }
  @Test fun stopResume(){ open(2); register(); ui{ vm.screen=Screen.CHAT }; autoOn()
    draft("KEYz2 "+first("k",task("IDa WCMD{{echo a1 >> ../auto.txt|||sleep 44; echo a2 >> ../auto.txt}}"),task("IDb WCMD{{echo b1 >> ../auto.txt}}","1"))+step(1)+step(2,done=true,met=true,ev="2")); begin3(); flow{ work().pieces[0].turns.size>=4 && sh("ps -o args= -u $user | grep 'sleep 44' | grep -v grep")!="" }
    r.onNodeWithContentDescription("중단").performClick(); quiet(); Thread.sleep(1500); assertEquals("",sh("ps -o stat=,args= -u $user | grep -v ^Z | grep 'sleep 44'")); assertEquals("a1",f()); val turns=work().pieces[0].turns.size
    r.onNodeWithText("못 끝낸 조각 2개부터 이어서 하기").performScrollTo().performClick(); wait{ vm.parallelDraft!=null }; assertEquals(turns,vm.parallelDraft!!.pieces[0].turns.size); begin3(); fin(); show(); assertTrue(work().pieces.all{it.ok}); assertEquals("a1만 한 번",1,f().lines().count{it=="a1"}); assertTrue("b1" in f()) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class PlanC:PlanBase() { override val user="nui18"
  @Test fun off(){ open(2); register(); ui{ vm.screen=Screen.CHAT }; autoOn()
    // 도는 사이 자동 실행을 끄면 새 일을 시작하지도, 더 계획하지도 않는다
    val n=posts().size; draft("KEYo1 "+first("k",task("IDa WCMD{{echo a1 >> ../auto.txt; sleep 2|||echo a2 >> ../auto.txt}}"),task("IDb 뒤","1"),task("IDc WCMD{{echo c1 >> ../auto.txt; sleep 2|||echo c2 >> ../auto.txt}}"),task("IDd WCMD{{echo d1 >> ../auto.txt}}"))+"STEP0:"+step(1,listOf(task("IDe WCMD{{echo e1 >> ../auto.txt}}"))).removePrefix("STEP1:")); r.onNodeWithText("위험을 알고 실행").performClick(); wait{ vm.busy }; flow{ f().lines().size==2 }; ui{ vm.changeLock{ it.copy(autoRun=false) } }; fin(); show()
    assertEquals(setOf("a1","c1"),f().lines().toSet()); assertEquals(0,rp(n).size); assertEquals(4,work().pieces.size); assertTrue(work().pieces.all{ !it.ok && "꺼져" in it.answer.error!! }); assertNull(work().merge); shot("P15off") }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class PlanTab:PlanBase() { override val user="nui18"
  @Test fun looks(){ open(3); ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("결과를 보고 이어서 계획").performScrollTo(); shot("P12set"); r.onNodeWithText("계획할 모델 (Planner)").assertExists(); ui{ vm.screen=Screen.CHAT }
    begin2("KEYt1 "+first("k",task("IDa 포트 확인"),task("IDb 설정 확인"),task("IDc 정리","1,2"))+step(1)+step(3,done=true,met=true,ev="3")); fin(); shot("P13tab"); assertTrue(work().merged)
    ui{ vm.updateSettings{ it.copy(language="EN") } }; r.waitForIdle(); shot("P14en"); assertTrue(r.onAllNodes(hasText("Goals")).fetchSemanticsNodes().isNotEmpty()) }
}
