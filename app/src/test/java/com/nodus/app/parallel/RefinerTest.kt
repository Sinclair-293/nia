package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

class RefUnit {
  fun p(t:String,vararg a:Int)=Piece(t,t,after=a.toList(),messages=listOf("m"),files=listOf("f"),from=listOf(0))
  fun read(r:String,t:List<Piece>,offset:Int=2,room:Int=40,ret:Boolean=true,start:Boolean=false,given:String="seen 0x401136 10.0.0.5")=Refiner.read(r,t,offset,room,ret,start,given)
  fun spec(n:Int,t:String,x:String="")="""{"number":$n,"task":"$t","success":"성공$n","failure":"실패$n","stop":"멈춤$n"$x}"""
  @Test fun refine(){ val r=read("""설명 {"specs":[${spec(4,"둘째 자세히",",\"title\":\"새 제목\"")}],"return":[]} 끝""",listOf(p("첫째",0),p("둘째",2)))!!
    assertEquals(listOf("첫째","둘째 자세히"),r.pieces.map{it.task}); assertEquals(listOf(listOf(0),listOf(2)),r.pieces.map{it.after}); assertEquals("",r.pieces[0].asked); assertTrue(r.pieces[0].criteria.isEmpty); assertEquals("둘째",r.pieces[1].asked); assertEquals("새 제목",r.pieces[1].title); assertEquals(Criteria("성공4","실패4","멈춤4"),r.pieces[1].criteria); assertEquals(listOf("m"),r.pieces[1].messages); assertEquals(listOf(0),r.pieces[1].from); assertEquals(1,r.refined) }
  /** 여럿으로 나누면 뒤의 일은 나뉜 것이 모두 끝나야 시작한다 */
  @Test fun split(){ val t=listOf(p("가",1),p("나",2),p("다")); val r=read("""{"specs":[${spec(3,"가1")},${spec(3,"가2")},${spec(3,"가3",",\"follows\":true")},${spec(4,"나나",",\"follows\":true")}]}""",t)!!
    assertEquals(listOf("가1","가2","가3","나나","다"),r.pieces.map{it.task}); assertEquals(listOf(listOf(1),listOf(1),listOf(1,3),listOf(2,3,4),emptyList()),r.pieces.map{it.after})
    // 자리가 모자라면 그 일은 나누지 않는다
    val s=read("""{"specs":[${spec(3,"가1")},${spec(3,"가2")},${spec(3,"가3")}]}""",t,room=4)!!; assertEquals(listOf("가","나","다"),s.pieces.map{it.task}); assertEquals(4,read("""{"specs":[${spec(3,"가1")},${spec(3,"가2")}]}""",t,room=4)!!.pieces.size)
    val many=read("""{"specs":[${(1..9).joinToString(","){ spec(3,"조각$it") }}]}""",listOf(p("가")))!!; assertEquals(4,many.pieces.size) }
  @Test fun sentBack(){ val t=listOf(p("가"),p("나",2),p("다",3),p("라")); val back="""{"specs":[${spec(3,"가가")}],"return":[{"number":3,"reason":"틀린 사실에 기댐"},{"number":6},{"number":99,"reason":"x"}]}"""
    val r=read(back,t)!!; assertEquals(listOf("라"),r.pieces.map{it.task}); assertEquals(3,r.returned.size); assertEquals("가: 틀린 사실에 기댐",r.returned[0]); assertTrue(r.returned[1].startsWith("나: "))
    val no=read(back,t,ret=false)!!; assertEquals(listOf("가가","나","다","라"),no.pieces.map{it.task}); assertTrue(no.returned.isEmpty())
    val all="""{"return":[{"number":3,"reason":"a"}]}"""; assertTrue(read(all,t.take(1))!!.pieces.isEmpty()); val first=read(all,t.take(1),start=true)!!; assertEquals(1,first.pieces.size); assertTrue(first.returned.isEmpty()) }
  @Test fun bad(){ val t=listOf(p("가")); assertNull(read("없음",t)); assertNull(read("{\"x\":1}",t)); assertNull(read("{잘린",t))
    listOf(spec(3,"0xdeadbeef를 봐라"),spec(3,"10.0.0.9에 접속"),spec(3,""),spec(3,"a".repeat(8001)),spec(1,"딴 번호"),spec(7,"없는 번호"),"3","null","""{"number":"x","task":"y"}""").forEach{ val r=read("""{"specs":[$it]}""",t)!!; assertEquals(it.take(40),listOf("가"),r.pieces.map{p->p.task}); assertEquals(0,r.refined) }
    assertEquals("0x401136과 127.0.0.1, 10.0.0.5",read("""{"specs":[${spec(3,"0x401136과 127.0.0.1, 10.0.0.5")}]}""",t)!!.pieces[0].task); assertEquals("",read("""{"specs":[{"number":3,"task":"줄\n바꿈","success":["x"]}]}""",t)!!.pieces[0].criteria.success) }
  @Test fun texts(){ val ok=ChatMessage(role=Role.ASSISTANT,content="결과 0x401136"); val w=Parallel(pieces=listOf(Piece("a","a",answer=ok,done=true),Piece("b","b")),goals=listOf(Goal("목표")),facts=listOf(Fact(0,"사실")),findings=listOf(Finding(0,"발견",verdict=Verdict.REFUTED)),returned=listOf("뺀 일: 이유"),fixes=listOf(Correction(Correction.Kind.FACT,0,"사실","맞음",listOf(0))))
    val q=Refiner.request("질문",w,listOf(p("새 일",0)),listOf(Asset("port","22/tcp"))); listOf("질문","- 목표","사실 [WRONG","REFUTED","22/tcp","Task 1, a: finished","Task 2, b: running or waiting","[Result of task 1, shortened]","0x401136","Task 3, starts after 1").forEach{ assertTrue(it+q,it in q) }
    val c=Criteria("셸이 뜸","","10분"); val msgs=listOf(ChatMessage(role=Role.USER,content="q")); val x=w.copy(pieces=w.pieces+Piece("c","다듬은 글",asked="원래 글",criteria=c)); val m=Planner.message(x.pieces[2],2,x,msgs)!!.content; assertTrue(m,"[How your task is judged]\nSuccess: 셸이 뜸\nStop trying when: 10분" in m && "Failure" !in m && "다듬은 글" in m); assertFalse("How your task" in Planner.message(x.pieces[1],1,x,msgs)!!.content)
    val rep=Planner.report(msgs,x,emptySet()); assertTrue(rep,"원래 글\nSuccess: 셸이 뜸" in rep && "다듬은 글" !in rep && "Sent back by the refiner, not started]\n- 뺀 일: 이유" in rep); val two=Planner.report(msgs,x.copy(pieces=x.pieces+x.pieces[2].copy(task="둘째 글")),emptySet()); assertTrue(two,"다듬은 글" in two && "둘째 글" in two)
    assertEquals("같은 일을 다시 맡기지 않는다",0,Planner.step("""{"goals":[],"add":[{"title":"c","task":"원래 글"}]}""",x,emptySet(),msgs)!!.added.size)
    val s=ChatSession(messages=listOf(ChatMessage(role=Role.ASSISTANT,parallel=x.copy(refines=listOf(ChatMessage(role=Role.ASSISTANT,content="돌려보냄",cost=0.01)))))); assertEquals(s.messages[0].parallel,Backup.importJson(Backup.exportJson(listOf(s),Personalization())).sessions.single().messages[0].parallel); assertEquals(0.01,s.messages[0].parallel!!.cost,1e-9) }
  /** 둘이 같은 자산을 다르게 적으면 알리고, 편드는 조각이 있거나 자세히 적은 것뿐이면 알리지 않는다 */
  @Test fun clash(){ fun a(n:String,k:String="port",x:String="80/tcp")=listOf(Asset(k,x,note=n))
    var r=Evidence.report(emptyMap(),0,a("open")); assertTrue(Evidence.clashes(r).isEmpty()); r=Evidence.report(r,0,a("closed")); assertTrue("한 조각이 고쳐 적음",Evidence.clashes(r).isEmpty())
    val c=Evidence.report(r,1,a("open")); assertEquals(1,Evidence.clashes(c).size); assertTrue(Evidence.clashes(c)[0],"""port 80/tcp: task 1 said "closed"; task 2 later said "open"""+'"' in Evidence.clashes(c)[0]); assertTrue(Evidence.clashes(Evidence.report(c,2,a("Open, nginx"))).isEmpty()); assertEquals(1,Evidence.clashes(Evidence.report(c,2,a("filtered"))).size)
    assertTrue(Evidence.clashes(Evidence.report(r,1,a(""))).isEmpty()); assertTrue(Evidence.clashes(Evidence.report(r,1,a("open","service"))).isEmpty()); assertTrue(Evidence.settled(c,listOf(Correction(Correction.Kind.ASSET,-1,"Port 80/tcp","x",listOf(0)))).isEmpty())
    assertTrue("Workers reported these" in Planner.report(listOf(ChatMessage(content="q")),Parallel(goals=listOf(Goal("g"))),emptySet(),clashes=Evidence.clashes(c))) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class RefA:PlanBase() {
  fun rf(n:Int)=kinds(n,"You stand between a planner")
  fun on(limit:Int=3,model:String="openai/gpt-4o"){ open(limit); ui{ vm.updateSettings{ it.copy(parallelRefine=true,parallelRefiner=model) } } }
  fun spec(n:Int,t:String,x:String="")="""{"number":$n,"title":"${t.substringBefore(' ')}","task":"$t","success":"성공기준$n","failure":"실패기준$n","stop":"멈춤기준$n"$x}"""
  fun ref(n:Int,vararg s:String,back:String="")="REF$n:"+"""{"specs":[${s.joinToString(",")}],"return":[$back]}§"""
  /** 처음 계획과 이어지는 계획을 한 번씩 다듬고, 기준이 Worker와 Planner에게 간다 */
  @Test fun flow(){ on(); val n=posts().size
    draft("KEYx1 "+first("k",task("IDa 대충"),task("IDb 대충","1"))+ref(1,spec(1,"IDa1 자세히"),spec(1,"IDa2 자세히"))+step(3,listOf(task("IDc 대충"),task("IDd 분명함")))+ref(2,spec(4,"IDc1 자세히"))+step(5,done=true,met=true,ev="4"))
    val d=vm.parallelDraft!!; assertEquals(listOf("IDa1 자세히","IDa2 자세히","IDb 대충"),d.pieces.map{it.task}); assertEquals(listOf(emptyList(),emptyList(),listOf(0,1)),d.pieces.map{it.after}); r.onNodeWithText("Refiner: 일 2개를 다듬음").assertExists(); r.onAllNodesWithText("성공: 성공기준1")[0].performScrollTo(); shot("Y1draft"); assertEquals(1,rf(n).size); assertTrue("openai/gpt-4o\"" in rf(n)[0])
    r.onNodeWithText("시작").performClick(); wait{ vm.busy }; fin(); show(); val w=work(); println("REF "+w.pieces.map{it.title to it.after}+" "+w.refines.map{it.model to it.error}+" req=${w.requests}/${posts().size-n} tok=${w.tokens}")
    assertEquals(listOf("IDa1","IDa2","IDb","IDc1","IDd"),w.pieces.map{it.title}); assertTrue(w.pieces.all{it.ok}); assertTrue(w.merged); assertEquals(2,w.refines.size); assertEquals(2,rf(n).size); assertEquals(posts().size-n,w.requests); assertEquals(w.requests*0.01,w.cost,1e-9); assertFalse(w.refining||w.planning)
    assertEquals(3,wk(n).count{ "[How your task is judged]" in it }); assertTrue(rp(n).last().let{ "성공기준4" in it && "IDc 대충" in it && "satisfy the success criteria" in it }); assertTrue(posts().drop(n).first().contains("A refiner turns your tasks")); assertNull(vm.alert)
    r.onNodeWithText("Refiner: 일 3개를 다듬음").performScrollTo(); shot("Y2done"); r.onNodeWithText("[4] IDc1").performScrollTo().performClick(); r.waitForIdle(); r.onNodeWithText("성공: 성공기준4").performScrollTo(); shot("Y3open")
    val s=vm.current; assertEquals(s.messages.last().parallel,Backup.importJson(Backup.exportJson(listOf(s),Personalization())).sessions.single().messages.last().parallel) }
  /** 돌려보내면 Planner가 이유를 보고 고치고, 고친 것은 다시 돌려보내지 못한다 */
  @Test fun back(){ on(); val n=posts().size; val t=task("IDz 틀린 가설")
    begin2("KEYx2 "+first("k",task("IDa"))+ref(1)+"STEP1:"+"""{"goals":[],"reason":"둘째","add":[$t],"done":false}§"""+ref(2,back="""{"number":2,"reason":"이미 틀렸음"}""")+ref(3,back="""{"number":2,"reason":"또 싫음"}""")+step(2,done=true,met=true,ev="2")); fin(); show(); val w=work()
    println("BACK "+w.pieces.map{it.title}+" ref=${rf(n).size} plan=${rp(n).size} "+w.refines.map{it.content}); assertEquals(listOf("IDa","IDz"),w.pieces.map{it.title}); assertTrue(w.merged); assertEquals(3,rf(n).size); assertTrue("이미 틀렸음" in rp(n)[1]); assertFalse("이미 틀렸음" in rp(n).last().substringAfter("[Goals]")); assertTrue("Send it back" in rf(n)[1]); assertFalse("Send it back" in rf(n)[2]); assertTrue(w.returned.isEmpty())
    r.onNodeWithText("Planner에게 돌려보냄 · IDz: 이미 틀렸음").performScrollTo(); shot("Y4back") }
  /** 다듬지 못하면 원래 일을 그대로 맡긴다 */
  @Test fun fails(){ on(); var n=posts().size; begin2("KEYx3 FJUNK "+first("k",task("IDa"),task("IDb"))+step(1,listOf(task("IDc")))+step(3,done=true,met=true,ev="1")); fin(); show(); assertEquals(3,work().pieces.count{it.ok}); assertTrue(work().merged); assertTrue(rf(n).size>=2); r.onNodeWithText("다듬지 못해 Planner가 적은 그대로 맡겼습니다",substring=true).performScrollTo(); shot("Y5fail")
    clear(); n=posts().size; begin2("KEYx4 FFAIL "+first("k",task("IDa"))+step(1,done=true,met=true,ev="1")); fin(); assertTrue(work().merged); assertNotNull(work().refines[0].error)
    // 쓸 수 없는 모델이면 보내지도 않는다
    clear(); ui{ vm.updateSettings{ it.copy(parallelRefiner="anthropic/claude-mythos-5.2") } }; n=posts().size; begin2("KEYx5 "+first("k",task("IDa"))+step(1,done=true,met=true,ev="1")); fin(); println("NOMODEL ref=${rf(n).size} "+work().refines.map{it.error}); assertTrue(work().merged)
    // 끄면 아무것도 달라지지 않는다
    clear(); ui{ vm.updateSettings{ it.copy(parallelRefine=false) } }; n=posts().size; begin2("KEYx6 "+first("k",task("IDa"))+step(1,done=true,met=true,ev="1")); fin(); assertEquals(0,rf(n).size); assertTrue(work().refines.isEmpty()); assertTrue(posts().drop(n).none{ "refiner" in it }) }
  /** 다듬는 중에 중단하고 이어서 한다. 다시 하는 조각은 판정 기준을 잃지 않는다 */
  @Test fun stop(){ on(); val n=posts().size; begin2("KEYx7 "+first("k",task("IDa"),task("IDb PFAIL"))+ref(1,spec(2,"IDb PFAIL 자세히"))+step(1,listOf(task("IDc FSLOW")))+ref(2,spec(3,"IDc1 자세히"))+step(3,done=true,met=true,ev="1")); flow{ work().refining }; r.waitForIdle(); r.onNodeWithText("새 일을 다듬는 중").assertExists(); shot("Y6ref"); ui{ vm.stop() }; flow{ !vm.busy }; quiet(); show()
    assertFalse(work().refining||work().planning); assertEquals(2,work().pieces.size); println("STOP "+work().refines.map{it.error}); r.onNodeWithText("이어서 하기",substring=true).performScrollTo().performClick(); r.waitForIdle(); assertEquals(Criteria("성공기준2","실패기준2","멈춤기준2"),vm.parallelDraft!!.pieces.single().criteria); assertEquals("IDb PFAIL",vm.parallelDraft!!.pieces.single().asked); ui{ vm.cancelParallel() } }
  /** 40개를 한 번에 다듬는다 */
  @Test fun many(){ open(); ui{ vm.updateSettings{ it.copy(parallelAll=true,parallelRefine=true) } }; val n=posts().size; val t=System.currentTimeMillis()
    begin2("KEYx8 "+first("k",*(1..40).map{ task("ID$it") }.toTypedArray())+ref(1,*(1..5).map{ spec(it,"IDr$it") }.toTypedArray())+step(40,done=true,met=true,ev="1")); fin(); println("MANY ${System.currentTimeMillis()-t}ms ref=${rf(n).size} req=${posts().size-n} len=${rf(n)[0].length}"); assertEquals(40,work().pieces.count{it.ok}); assertEquals(1,rf(n).size); assertEquals(5,work().pieces.count{!it.criteria.isEmpty}) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1205dp-h753dp-land-xhdpi")
class RefTab:ArtBase() { override val user="nui23"
  @Test fun settings(){ ready(); ui{ vm.updateSettings{ it.copy(parallel=true,parallelPlan=true) } }; ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); val sw=isToggleable() and hasAnySibling(hasText("일을 다듬어서 맡기기 (Refiner)")); r.onNodeWithText("Planner가 정한 새 일을",substring=true).performScrollTo(); println("SW "+r.onAllNodes(sw).fetchSemanticsNodes().size); assertFalse(AppSettings().parallelRefine)
    ui{ vm.updateSettings{ it.copy(parallelRefine=true) } }; r.waitForIdle(); r.onNodeWithText("다듬을 모델 (Refiner)").performScrollTo(); shot("Y7tab"); ui{ vm.updateSettings{ it.copy(language="EN",parallelRefiner="openai/gpt-4o") } }; r.waitForIdle(); r.onNodeWithText("Use the planning model as refiner").performScrollTo(); shot("Y8tab") }
  /** 명령을 실행하는 Worker가 서로 다르게 적은 자산을 Planner가 본다 */
  @Test fun clash(){ all(); ui{ vm.serverMap.clear() }; ui{ vm.updateSettings{ it.copy(parallelRetest=false,parallelRefine=true) } }; val n=posts().size; go("KEYx9 "+first("k",task("IDa WCMD{{seq 7001 7002}} WA{{port | 80/tcp | - | open}}"),task("IDb WCMD{{seq 7001 7002}} WA{{port | 80/tcp | - | closed}}"))+step(2,done=true,met=true,ev="1")); fin()
    assertTrue(rp(n).last().let{ "Workers reported these parts" in it && "port 80/tcp: task" in it }); assertEquals(1,vm.serverMap.of(vm.settings.ssh!!).count{it.kind=="port"}); assertTrue(posts().drop(n).any{ "You stand between" in it && "runs shell commands on the user's own Linux server" in it }) }
}
