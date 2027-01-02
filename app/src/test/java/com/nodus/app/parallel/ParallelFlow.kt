package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import kotlinx.coroutines.launch
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
abstract class ParBase:UiBase() {
  fun lines()=java.io.File(MockServer.log).readLines()
  fun posts(from:Int=0)=lines().drop(from).filter{it.startsWith("POST ")}
  fun pp(from:Int=0)=posts(from).filter{"[Independent part]" in it}; fun mp(from:Int=0)=posts(from).filter{"Parts of the user" in it}; fun jp(from:Int=0)=posts(from).filter{"You decide whether" in it}
  fun ui(f:()->Unit)=r.runOnUiThread(f)
  fun on(limit:Int=3){ ready(); ui{ vm.updateSettings{ it.copy(parallel=true,parallelLimit=limit,budgetLock=false,primaryModel="openai/gpt-4o-mini") } } }
  fun plan(vararg t:String,m:List<String> =t.map{"[]"},need:String="[]")="JUDGE:"+"""{"split":true,"reason":"독립된 작업","parts":["""+t.mapIndexed{i,x->"""{"title":"조각이름$i","task":"$x","messages":${m[i]},"files":[],"needs":$need}"""}.joinToString(",")+"]}§"
  fun ask(t:String){ type(t); r.onNodeWithContentDescription("병렬 작업").performClick() }
  fun draft(t:String){ ask(t); wait{ vm.parallelDraft!=null } }
  fun go(){ r.onNodeWithText("병렬 실행").performClick() }
  fun done(){ wait{ vm.current.messages.lastOrNull()?.parallel!=null && !vm.busy }; ShadowIdle(); check(!vm.busy){ "끝난 뒤 다시 바쁨" } }
  fun ShadowIdle(){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); r.waitForIdle() }
  fun last()=vm.current.messages.lastOrNull()?:ChatMessage(role=Role.NOTICE); fun work()=last().parallel?:Parallel(pieces=List(8){Piece()})
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ParUiA:ParBase() {
  @Test fun flow(){ ready(); r.onNodeWithContentDescription("병렬 작업").assertDoesNotExist(); assertFalse(vm.settings.parallel); on()
    val z=lines().size; send("앞선 대화 CTXOLD"); wait{ !vm.busy && vm.current.messages.size==2 }; send("쓸 대화 CTXUSE"); wait{ !vm.busy && vm.current.messages.size==4 }
    val n=lines().size; draft("셋을 각각 "+plan("IDa 하기 PSLEEP1.5","IDb 하기 PSLEEP1.5","IDc 하기 PSLEEP1.5",m=listOf("[3]","[]","[]"))); assertEquals(1,jp(n).size); assertEquals(0,pp(n).size); assertEquals(4,vm.current.messages.size); assertTrue("JUDGE" in vm.input); shot("X1plan"); r.onNodeWithText("호출 4개가 나갑니다",substring=true).assertExists()
    go(); wait{ vm.busy }; wait{ work().pieces.count{it.started}==3 }; shot("X2run"); done()
    val top=lines().drop(n).filter{it.startsWith("P+")}.maxOf{ Regex("now=(\\d+)").find(it)!!.groupValues[1].toInt() }; assertEquals("동시에 셋",3,top)
    assertEquals(3,pp(n).size); assertEquals(1,mp(n).size); val a=pp(n).single{"IDa" in it}; assertTrue("CTXUSE" in a); assertFalse("CTXOLD" in a); assertFalse(pp(n).filter{"IDa" !in it}.any{"CTXUSE" in it||"CTXOLD" in it||"JUDGE" in it}); assertFalse(pp(n).any{"[SSH]" in it})
    println(last().content); assertEquals(6,vm.current.messages.size); assertTrue(work().merged); listOf("IDa","IDb","IDc").forEachIndexed{i,x-> assertTrue("result of $x [${i+1}]" in last().content) }; assertEquals("",vm.input); assertEquals(5,work().requests); assertEquals(0.05,work().cost,1e-9); assertTrue(work().seconds<work().pieces.sumOf{it.seconds}); shot("X3done")
    r.onNodeWithText("[2] 조각이름1").performScrollTo().performClick(); r.onNodeWithText("R result of IDb").assertExists(); shot("X4open")
    // 이어지는 질문에는 합친 글이 들어간다
    val k=lines().size; send("다음"); wait{ !vm.busy && vm.current.messages.size==8 }; assertTrue("MERGED" in posts(k).single())
    // 저장했다 읽어도 같다
    val s=vm.current; val back=Backup.importJson(Backup.exportJson(listOf(s),Personalization())); assertEquals(s.messages[5].parallel,back.sessions.single().messages[5].parallel); val md=exportMd(s); assertTrue("R result of IDc" in md && "조각이름2" in md)
  }
  fun exportMd(s:ChatSession)=Backup.exportMarkdown(listOf(s))
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ParUiB:ParBase() {
  /** 가장 중요한 것: 의존 작업은 나누지 않는다 */
  @Test fun dependent(){ on()
    fun one(t:String,judged:Int,why:String){ val n=lines().size; ui{ vm.newChat() }; ask(t); wait{ !vm.busy && vm.current.messages.count{it.role==Role.ASSISTANT}==1 && !vm.preparing }; assertNull(why,vm.parallelDraft); assertEquals(why,judged,jp(n).size); assertEquals(why,0,pp(n).size); assertEquals(why,judged+1,posts(n).size); assertNull(last().parallel); val note=vm.current.messages[0]; assertEquals(Role.NOTICE,note.role); println("$why: ${note.content}"); assertEquals("",vm.input) }
    one("오프셋을 찾고 그 결과로 페이로드 작성 "+plan("IDa","IDb"),0,"말로 밝힌 순서"); shot("X5single")
    one("둘을 해줘 "+plan("IDa","IDb",need="[1]"),1,"needs"); one("둘 "+plan("IDa","조각 1의 답을 정리"),1,"다른 조각"); one("하나 JUDGE:{\"split\":false,\"reason\":\"한 가지 질문\"}§",1,"나누지 않음"); one("이상함 JUDGE:hello§",1,"읽을 수 없음"); one("실패 JFAIL",1,"판단 실패")
    // 확인 창에서 순차로
    val n=lines().size; ui{ vm.newChat() }; draft("둘 "+plan("IDa","IDb")); r.onNodeWithText("순차로 처리").performClick(); wait{ !vm.busy && vm.current.messages.size==2 }; assertEquals(0,pp(n).size); assertNull(last().parallel); assertNull(vm.parallelDraft)
    // 취소하면 아무것도 나가지 않고 글이 남는다
    val k=lines().size; ui{ vm.newChat() }; draft("둘 "+plan("IDa","IDb")); r.onNodeWithText("취소").performClick(); ShadowIdle(); Thread.sleep(400); assertEquals(1,posts(k).size); assertTrue("JUDGE" in vm.input); assertEquals(0,vm.current.messages.size)
    // 판단 중에 멈추기
    val j=lines().size; ask("둘 JSLOW "+plan("IDa","IDb")); wait{ vm.judging }; shot("X6judge"); r.onNodeWithContentDescription("중단").performClick(); wait{ !vm.busy && !vm.preparing }; Thread.sleep(3500); ShadowIdle(); assertNull(vm.parallelDraft); assertEquals(1,posts(j).size); assertEquals(0,vm.current.messages.size); assertTrue("JSLOW" in vm.input)
    // 판단 중에 다른 대화로
    ask("둘 JSLOW "+plan("IDa","IDb")); wait{ vm.judging }; ui{ vm.newChat() }; val m=vm.current.id; send0(); wait{ !vm.busy && !vm.preparing }; ShadowIdle(); assertEquals(0,vm.current.messages.size); assertNull(vm.parallelDraft)
  }
  fun send0(){}
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ParUiC:ParBase() {
  @Test fun failures(){ on(8)
    // 하나가 실패해도 나머지는 남고 실패한 것만 다시 돌린다
    var n=lines().size; draft("셋 "+plan("IDa","IDb PONCE","IDc")); go(); done(); println(last().content); assertEquals(listOf(true,false,true),work().pieces.map{it.ok}); assertEquals(0,mp(n).size); assertTrue("IDa" in last().content && "IDc" in last().content && "실패한 조각" in last().content); assertNull(last().error); r.onNodeWithText("이어서 생성").assertDoesNotExist(); r.onNodeWithText("실패한 조각 1개 다시 실행").performScrollTo(); shot("X7fail")
    r.onNodeWithText("실패한 조각 1개 다시 실행").performClick(); r.waitForIdle(); shot("X8retry"); n=lines().size; r.onNodeWithText("순차로 처리").assertDoesNotExist(); r.onNodeWithText("다시 실행").performClick(); wait{ !vm.busy && work().merged }; assertEquals(1,pp(n).size); assertTrue("IDb" in pp(n)[0]); assertEquals(1,mp(n).size); listOf("IDa","IDb","IDc").forEach{ x-> assertEquals(1,Regex("result of $x").findAll(last().content).count()) }; assertEquals(2,vm.current.messages.size)
    // 있는 결과로 합치기
    ui{ vm.newChat() }; draft("셋 "+plan("IDa","IDb PFAIL","IDc")); go(); done(); n=lines().size; r.onNodeWithText("있는 결과로 합치기 (호출 1~2개)").performScrollTo().performClick(); wait{ !vm.busy && work().merged }; assertTrue("This part failed" in mp(n).single()); assertEquals(0,pp(n).size); shot("X9part"); r.onNodeWithText("실패한 조각 1개 다시 실행").assertExists()
    // 여러 가지 실패
    ui{ vm.newChat() }; draft("여섯 "+plan("ID1 P429","ID2 PDROP","ID3 PJUNK","ID4 PREF","ID5 PLEN","ID6","ID7 P400T","ID8 PFAIL")); go(); done(); work().pieces.forEach{ println("${it.ok} ${it.answer.error} | ${it.answer.content}") }; assertEquals(listOf(false,false,false,false,false,true,true,false),work().pieces.map{it.ok}); assertTrue(work().pieces.filter{!it.ok}.all{!it.answer.error.isNullOrBlank()}); shot("X10many")
    // 전부 실패
    ui{ vm.newChat() }; n=lines().size; draft("둘 "+plan("IDa PFAIL","IDb PFAIL")); go(); done(); assertEquals(0,mp(n).size); assertFalse(work().merged); r.onNodeWithText("있는 결과로",substring=true).assertDoesNotExist(); r.onNodeWithText("실패한 조각 2개 다시 실행").assertExists()
    // 합치기 실패 → 결과를 이어 붙이고 다시 합칠 수 있다
    ui{ vm.newChat() }; draft("MFAIL 둘 "+plan("IDa","IDb")); go(); done(); assertFalse(work().merged); assertNotNull(work().merge!!.error); assertTrue("IDa" in last().content && "IDb" in last().content); r.onNodeWithText("합치기 (호출 1~2개)").performScrollTo(); shot("X11merge")
    // 출처가 빠지면 알린다
    ui{ vm.newChat() }; draft("MNOCITE 둘 "+plan("IDa","IDb")); go(); done(); assertTrue(work().merged); r.onNodeWithText("합친 글에 조각 2의 출처 표시가 없습니다",substring=true).assertExists(); shot("X12cite")
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ParUiD:ParBase() {
  @Test fun capsAgain(){ caps(); repeat(4){ ui{vm.newChat()}; peak2(it) } }
  fun peak2(i:Int){ val l=1+i*2; ui{ vm.newChat(); vm.updateSettings{ it.copy(parallelLimit=l) } }; draft("많이 "+plan(*(1..3).map{"ID$it"}.toTypedArray())); go(); done(); if (!work().merged) println("DBG l=$l busy=${vm.busy} alert=${vm.alert?.message} q=${vm.secretQuestion} w=${work()}"); assertTrue(work().merged) }
  @Test fun caps(){ on(1)
    fun peak(l:Int,c:Int):Int{ ui{ vm.newChat(); vm.updateSettings{ it.copy(parallelLimit=l) } }; val n=lines().size; draft("많이 "+plan(*(1..c).map{"ID$it PSLEEP0.5"}.toTypedArray())); go(); done(); if (!work().merged) println("DBG l=$l c=$c busy=${vm.busy} alert=${vm.alert?.message} q=${vm.secretQuestion} w=${work()}"); assertTrue(work().merged); assertEquals(l,work().limit); (1..c).forEach{ assertTrue("result of ID$it [$it]" in last().content) }; return lines().drop(n).filter{it.startsWith("P+")}.maxOf{ Regex("now=(\\d+)").find(it)!!.groupValues[1].toInt() } }
    assertEquals(1,peak(1,3)); assertEquals(3,peak(3,8)); assertEquals(8,peak(8,8))
  }
  @Test fun cancel(){ on(2); val n=lines().size; draft("넷 "+plan("ID1","ID2 PHANG","ID3 PHANG","ID4 PHANG")); go(); wait{ work().pieces[0].ok && work().pieces.count{it.started}==3 }; r.onNodeWithContentDescription("중단").performClick(); wait{ !vm.busy && !vm.preparing }
    val t=System.currentTimeMillis(); while(lines().last{it.startsWith("P-")||it.startsWith("P+")}.contains("now=0").not() && System.currentTimeMillis()-t<5000) Thread.sleep(50); println("연결 끊김 ${System.currentTimeMillis()-t}ms"); assertTrue(lines().last{it.startsWith("P-")||it.startsWith("P+")}.contains("now=0")); Thread.sleep(500)
    assertEquals(3,pp(n).size); assertEquals(0,mp(n).size); assertEquals(listOf(true,false,false,false),work().pieces.map{it.ok}); assertTrue(work().pieces.drop(1).all{it.answer.error=="중단됨"&&it.done}); assertTrue("ID1" in last().content); shot("X13stop")
    // 합치는 중 멈추기
    ui{ vm.newChat() }; draft("MSLOW 둘 "+plan("IDa","IDb")); go(); wait{ last().parallel?.pieces?.all{it.ok}==true && mp(n).isNotEmpty() }; r.onNodeWithContentDescription("중단").performClick(); wait{ !vm.busy && !vm.preparing }; assertFalse(work().merged); assertTrue("IDa" in last().content && "IDb" in last().content); r.onNodeWithText("합치기 (호출 1~2개)").assertExists()
    // 실행 중 대화를 지우면 모두 멈춘다
    ui{ vm.newChat() }; draft("둘 "+plan("IDa PHANG","IDb PHANG")); go(); wait{ last().parallel?.pieces?.all{it.started}==true }; val id=vm.current.id; ui{ vm.deleteSession(id) }; wait{ !vm.busy && !vm.preparing }; Thread.sleep(700); assertTrue(lines().last{it.startsWith("P-")||it.startsWith("P+")}.contains("now=0")); assertTrue(vm.sessions.none{it.id==id})
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ParUiKill:ParBase() {
  /** 실행 중에 앱이 종료된 것처럼 저장된 것을 다시 읽는다 */
  @Test fun killed(){ on(); draft("셋 "+plan("IDa","IDb PHANG","IDc PHANG")); go(); wait{ work().pieces[0].ok }; Thread.sleep(300); var again:ChatViewModel?=null; ui{ again=ChatViewModel(r.activity.application) }; try{ wait{ again!!.sessions.isNotEmpty() } }catch(e:Throwable){ vm.getApplication<android.app.Application>().filesDir.resolve("sessions").listFiles()!!.forEach{ println("DBG "+it.name+" "+runCatching{ Backup.decodeSession(it.readText())?.messages?.size }) }; val dbg=Thread.getAllStackTraces().filter{ (t,st)-> st.any{"nodus" in it.className} }; dbg.forEach{ (t,st)-> println("DBG T ${t.name} "+st.filter{"nodus" in it.className}.take(4)) }; println("DBG ${again!!.sessions} ${vm.current.temporary} ${vm.busy} ${vm.getApplication<android.app.Application>().filesDir.walkTopDown().toList()}"); throw e }; val m=again!!.sessions.first().messages.last(); println(m.content); assertTrue("IDa" in m.content); assertEquals(listOf(true,false,false),m.parallel!!.pieces.map{it.ok}); assertTrue(m.parallel!!.pieces.all{it.done}); ui{ vm.stop() }; wait{ !vm.busy && !vm.preparing } }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ParUiE:ParBase() {
  val tok="ghp_"+"a1B2".repeat(9)
  @Test fun secrets(){ on()
    // 예전 대화에 있던 비밀이 조각에 실려 나가기 전에 묻는다
    ui{ vm.updateSettings{it} }; send("내 토큰은 $tok 이야"); wait{ vm.secretQuestion!=null }; r.onNodeWithText("그대로 보내기").performClick(); wait{ !vm.busy && vm.current.messages.size==2 }
    var n=lines().size; draft("둘 "+plan("IDa","IDb",m=listOf("[1]","[]"))); go(); wait{ vm.secretQuestion!=null }; shot("X14secret"); assertEquals(0,pp(n).size); assertEquals(listOf("조각 1"),vm.secretQuestion!!.found.map{it.first}); r.onNodeWithText("이번 요청",substring=true); ui{ vm.cancelSecrets() }; ShadowIdle(); Thread.sleep(300); assertEquals(0,pp(n).size); assertNotNull(vm.parallelDraft)
    go(); wait{ vm.secretQuestion!=null }; val q=vm.secretQuestion!!; ui{ vm.answerSecrets(q,true) }; done(); assertEquals(2,pp(n).size); assertFalse(pp(n).any{tok in it}); assertTrue(pp(n).any{"토큰은" in it}); assertTrue(tok in vm.current.messages[0].content)
    // 조각이 낸 비밀은 합치기 전에 묻는다
    ui{ vm.newChat() }; n=lines().size; draft("둘 "+plan("IDa PSECRET","IDb")); go(); wait{ vm.secretQuestion!=null }; assertEquals(0,mp(n).size); assertEquals(listOf("합칠 결과"),vm.secretQuestion!!.found.map{it.first}); ui{ vm.cancelSecrets() }; done(); assertEquals(0,mp(n).size); assertFalse(work().merged); assertTrue("IDb" in last().content)
    r.onNodeWithText("합치기 (호출 1~2개)").performScrollTo().performClick(); wait{ vm.secretQuestion!=null }; val p=vm.secretQuestion!!; ui{ vm.answerSecrets(p,true) }; wait{ !vm.busy && work().merged }; assertFalse(tok in mp(n).single())
  }
  @Test fun models(){ on(); val c=vm.catalog.filter{it.chat}.map{it.id}; val a="google/gemini-2.5-flash".takeIf{it in c}?:c.first{it.startsWith("google/")}; ui{ vm.updateSettings{ it.copy(parallelModel=a,parallelJudge="openai/gpt-4o") } }
    val n=lines().size; draft("둘 "+plan("IDa","IDb")); assertTrue("\"openai/gpt-4o\"" in jp(n).single()); assertTrue(vm.parallelDraft!!.pieces.all{it.model==a}); r.onAllNodesWithText("모델 변경").onFirst().performScrollTo().performClick(); r.waitForIdle(); shot("X15model"); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("gpt 4o mini"); r.onAllNodes(hasText("openai/gpt-4o-mini") and hasClickAction() and hasAnyAncestor(isPopup())).onFirst().performClick(); assertEquals(listOf("openai/gpt-4o-mini",a),vm.parallelDraft!!.pieces.map{it.model}); shot("X16other"); go(); done()
    assertTrue("\"openai/gpt-4o-mini\"" in pp(n).single{"IDa" in it}); assertTrue("\"$a\"" in pp(n).single{"IDb" in it}); assertTrue("\"openai/gpt-4o\"" in mp(n).single()); assertEquals("openai/gpt-4o-mini",vm.settings.primaryModel)
  }
  /** OpenRouter, Anthropic, OpenAI가 섞여도 같은 결과로 모인다 */
  @Test fun providers(){ on(); ui{ vm.updateSettings{ it.copy(anthropicKey="AK",openAiKey="OK") } }; val x="anthropic/claude-mythos-9"; val y="openai/gpt-9-cyber"; assertNotNull(vm.directProvider(x)); assertNotNull(vm.directProvider(y))
    draft("셋 "+plan("IDa","IDb","IDc")); ui{ val d=vm.parallelDraft!!; d.pieces[1]=d.pieces[1].copy(model=x); d.pieces[2]=d.pieces[2].copy(model=y) }; go(); done(); work().pieces.forEach{ println("${it.model} ${it.ok} ${it.answer.content} ${it.answer.cost} ${it.answer.error}") }; assertTrue(work().pieces.all{it.ok}); assertTrue(work().merged)
  }
  @Test fun money(){ ready(); ui{ vm.updateSettings{ it.copy(parallel=true,apiKey="POORKEY",primaryModel="openai/gpt-4o",budgetLock=false) }; vm.refreshBalance() }; wait{ vm.balance!=null && vm.balance!!.remaining!!<0.1 }
    val n=lines().size; draft("둘 "+plan("IDa","IDb")); go(); ShadowIdle(); wait{ vm.alert!=null || !vm.busy }; println(vm.alert?.message); if (vm.alert==null) { done(); val mt=pp(n).map{Regex("max_tokens\": (\\d+)").find(it)?.groupValues?.get(1)?.toInt()}; println("max $mt"); assertTrue(mt.all{it!=null && it*3*0.00001<=0.021}) }
    // 키가 없으면 아무것도 보내지 않는다
    ui{ vm.alert=null; vm.cancelParallel(); vm.newChat(); vm.updateSettings{ it.copy(apiKey="") } }; val k=lines().size; ask("둘 "+plan("IDa","IDb")); wait{ vm.alert!=null }; println(vm.alert!!.message); assertEquals(0,posts(k).size); assertFalse(vm.busy)
  }
  /** 조각이 명령을 요청해도 실행되지 않고 실행 버튼도 없다 */
  @Test fun commands(){ on(); ui{ vm.updateSettings{ it.copy(sshEnabled=true,ssh=SshServer(host="127.0.0.1",port=2201,user="nui",hostKey="x")) } }; draft("둘 "+plan("IDa PCODE","IDb PCODE PFAIL")); go(); done(); assertTrue("nodus-ssh" in last().content); assertNull(vm.approval); assertNull(vm.sshSessionId); r.onNodeWithText("실행하고 AI에게 보내기").assertDoesNotExist(); r.onNodeWithText("실행만").assertDoesNotExist(); assertFalse(pp().any{"nodus-ssh" in it.substringBefore("IDa")}) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1205dp-h753dp-land-xhdpi")
class ParUiF:ParBase() {
  @Test fun tablet(){ on(); ui{ vm.updateSettings{ it.copy(language="EN") } }; ui{ vm.input="two "+plan("IDa","IDb PFAIL") }; shot("X20en"); r.onNodeWithContentDescription("Parallel").performClick(); wait{ vm.parallelDraft!=null }; shot("X21en"); r.onNodeWithText("Run in parallel").performClick(); done(); shot("X22en"); r.onNodeWithContentDescription("Settings").performClick(); r.onNodeWithText("Model that merges the results",substring=true).performScrollTo(); shot("X23en")
    val han=Regex("[가-힣]"); println("KO "+r.onAllNodes(SemanticsMatcher("ko"){ n-> n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text){ emptyList() }.any{ han.containsMatchIn(it.text) } }).fetchSemanticsNodes().map{ it.config[androidx.compose.ui.semantics.SemanticsProperties.Text].toString().take(80) }) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="en-w360dp-h780dp-xhdpi")
class ParUiG:ParBase() {
  @Test fun small(){ on(); type("둘 "+plan("IDa","IDb")); shot("X24ko"); ui{ vm.updateSettings{ it.copy(language="EN") } }; r.waitForIdle(); shot("X25en"); r.onNodeWithContentDescription("Settings").performClick(); r.onNodeWithText("Parts at the same time").performScrollTo(); shot("X26en") }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ParUiStress:ParBase() {
  @Test fun random()=random(21L)
  @Test fun random2()=random(22L)
  fun random(seed:Long){ on(); val rnd=java.util.Random(seed); var merged=0; var stops=0
    repeat(24){ i-> val n=lines().size; val c=2+rnd.nextInt(7); val l=1+rnd.nextInt(8); val fails=(1..c).map{ rnd.nextInt(5)==0 }; val stopAt=if (rnd.nextInt(3)==0) rnd.nextInt(700).toLong() else -1L
      ui{ vm.newChat(); vm.updateSettings{ it.copy(parallelLimit=l) } }; draft("무작위 "+plan(*(1..c).map{ "ID${i}x$it"+(if(fails[it-1])" PFAIL" else " PSLEEP0."+rnd.nextInt(5)) }.toTypedArray())); go()
      if (stopAt>=0) { wait{ vm.busy }; val t=System.currentTimeMillis(); while (System.currentTimeMillis()-t<stopAt) { ShadowIdle(); Thread.sleep(20) }; ui{ vm.stop() }; stops++ }
      done(); val w=work(); val at="#$i c=$c l=$l fails=$fails stop=$stopAt busy=${vm.busy} st=${vm.streamingSessionId} now=${work().pieces.map{ it.done }} alert=${vm.alert?.message} ${w.pieces.map{ "${it.started}/${it.done}/${it.ok}/${it.answer.error}/${it.answer.content}" }}"; assertEquals(at,c,w.pieces.size); assertTrue(at,w.pieces.all{it.done}); assertTrue(at,w.pieces.all{ it.ok || it.answer.error!=null })
      if (stopAt<0) { assertEquals(at,fails.map{!it},w.pieces.map{it.ok}); assertEquals("$at ${vm.alert?.message}",fails.none{it},w.merged); assertEquals(at,c,pp(n).size); assertEquals(at,if (fails.none{it}) 1 else 0,mp(n).size) }
      if (w.merged) merged++; w.pieces.forEachIndexed{ k,p-> if (p.ok) assertEquals("$at ${last().content}",1,Regex("result of ID${i}x${k+1}\\b").findAll(last().content).count()) }
      assertTrue(at,lines().drop(n).filter{it.startsWith("P+")}.all{ Regex("now=(\\d+)").find(it)!!.groupValues[1].toInt()<=l }); assertNull(at,vm.alert); assertNull(vm.streamingSessionId); assertTrue(at,last().content.isNotBlank())
      if (stopAt>=0) { val t=System.currentTimeMillis(); while (!lines().last{it.startsWith("P-")||it.startsWith("P+")}.contains("now=0") && System.currentTimeMillis()-t<4000) Thread.sleep(30) } }
    println("merged $merged stops $stops"); assertTrue(merged>3 && stops>3) }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1205dp-h753dp-land-xhdpi")
class ParUiTime:ParBase() {
  fun <T> get(o:Any,n:String):T{ val f=o.javaClass.getDeclaredField(n); f.isAccessible=true; @Suppress("UNCHECKED_CAST") return f.get(o) as T }
  /** 제한 시간이 지나면 받은 만큼 남기고 연결을 끊는다 */
  @Test fun timeout(){ on(); val call:com.nodus.app.state.ModelCall=get<com.nodus.app.state.ParallelTools>(get<Any>(vm,"parallel"),"tools").call; var got:ChatMessage?=null; var sends=0; val n=lines().size; val t=System.currentTimeMillis()
    ui{ kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { got=call.run("z",com.nodus.app.state.ModelCall.Request("openai/gpt-4o-mini",Pieces.RULE,listOf(ChatMessage(role=Role.USER,content="IDz PHANG")),vm.settings,com.nodus.app.logic.SpendPlanner.Plan.Send(null,false),2),{sends++},{}) } }
    wait{ lines().drop(n).any{it.startsWith("P+")} }; repeat(20){ Thread.sleep(50); org.robolectric.shadows.ShadowLooper.idleMainLooper() }; org.robolectric.shadows.ShadowLooper.idleMainLooper(3,java.util.concurrent.TimeUnit.SECONDS); wait{ got!=null }; println("${System.currentTimeMillis()-t}ms $got"); assertTrue("제한 시간" in got!!.error!!); assertTrue(got!!.content.startsWith("R ...")); assertEquals(1,sends); val u=System.currentTimeMillis(); while(!lines().drop(n).any{it.startsWith("P-")} && System.currentTimeMillis()-u<4000) Thread.sleep(30); assertTrue(lines().drop(n).any{it.startsWith("P-")}) }
  @Test fun wide(){ on(); draft("셋 "+plan("IDa 하기","IDb 하기","IDc 하기")); shot("X30wide"); go(); done(); shot("X31wide"); r.onNodeWithContentDescription("설정").performClick(); shot("X32set"); r.onNodeWithText("동시에 실행할 조각").performScrollTo(); shot("X33set") }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ParUiMerge:ParBase() {
  fun run(t:String,vararg p:String):Int{ val n=lines().size; ui{ vm.newChat() }; draft("$t "+plan(*p)); go(); done(); return n }
  @Test fun verified(){ on()
    var n=run("그대로","IDa PVAL0x401156","IDb PVAL0x401200"); assertEquals(1,mp(n).size); assertEquals(MergeReport(),work().report); assertNull(work().repair); r.onNodeWithText("원본과 대조해 이상이 없습니다",substring=true).assertExists(); assertTrue("meticulous reviewer" in mp(n)[0]); assertEquals(3+1,work().requests+0)
    // 빠뜨리면 한 번 고치게 하고, 고쳐지면 그 글을 쓴다
    n=run("MLOSEONCE","IDa PVAL0x401156","IDb PVAL0x401200"); assertEquals(2,mp(n).size); assertTrue("Missing or changed: [1] 0x401156" in mp(n)[1]); assertEquals(MergeReport(),work().report); assertTrue("0x401156" in last().content && "빠진" !in last().content); assertNotNull(work().repair); assertEquals(0.05,work().cost,1e-9); assertEquals(5,work().requests); r.onNodeWithText("요청 5번",substring=true).assertExists()
    // 고쳐도 빠지면 원본 줄을 붙인다
    n=run("MLOSE","IDa PVAL0x401156","IDb PVAL0x401200"); assertEquals(2,mp(n).size); assertEquals(2,work().report!!.lost); assertTrue(last().content.contains("합치면서 빠진 내용") && "주소는 0x401156" in last().content && "주소는 0x401200" in last().content); assertEquals(last().content,work().merge!!.content); shot("X40lost")
    // 고치는 호출이 실패해도 처음 글이 남는다
    n=run("MLOSE XFAIL","IDa PVAL0x401156","IDb"); assertTrue(work().merged); assertNull(vm.alert); assertTrue("주소는 0x401156" in last().content); assertEquals(1,work().report!!.lost)
    n=run("MADD","IDa","IDb"); assertEquals(2,mp(n).size); assertTrue("In no result: 0xdeadbeef" in mp(n)[1]); assertEquals(MergeReport(),work().report)
    n=run("MADD XFAIL","IDa","IDb"); assertEquals(listOf("0xdeadbeef"),work().report!!.added); r.onNodeWithText("어느 조각에도 없는 값: 0xdeadbeef",substring=true).assertExists(); shot("X41added")
    n=run("MSWAP XFAIL","IDa PVAL0x401156","IDb PVAL0x401200"); assertEquals(2,work().report!!.misplaced.size); r.onNodeWithText("출처가 다른 값",substring=true).assertExists()
    // 백업을 거쳐도 남는다
    val b=Backup.importJson(Backup.exportJson(vm.sessions,Personalization())); assertEquals(vm.current.messages.last().parallel,b.sessions.first().messages.last().parallel) }
  @Test fun short(){ on(); val n=run("MSHORT","IDa PVAL0x401156","IDb"); assertEquals(2,mp(n).size); assertTrue(last().content,last().content.startsWith("MERGED 긴 설명") && "합치면서 빠진" in last().content); val g=parseSegments(last().content); assertTrue(g.filterIsInstance<Segment.Code>().single().let{ it.closed && it.code.trim()=="int x;" }); assertEquals(listOf(2),work().report!!.uncited); shot("X45short") }
  @Test fun stopFix(){ on(); val n=lines().size; draft("MLOSE XSLOW "+plan("IDa PVAL0x401156","IDb")); go(); wait{ mp(n).size==2 }; r.onNodeWithText("원본과 다른 곳을 고치는 중").assertExists(); assertTrue("합치면서 빠진" in last().content); ui{ vm.stop() }; done(); assertTrue(work().merged && "주소는 0x401156" in last().content); assertNull(last().error); assertEquals(1,work().report!!.lost) }
  @Test fun merger(){ on(); val other="google/gemini-2.5-flash"; assertNotNull(vm.catalog.find("anthropic/claude-sonnet-5.6")); val m="anthropic/claude-sonnet-5.6"
    r.onNodeWithContentDescription("설정").performClick(); r.onNodeWithText("결과를 모아 합칠 모델").performScrollTo(); shot("X42set"); ui{ vm.updateSettings{ it.copy(parallelMerge=m) } }; assertEquals("openai/gpt-4o-mini",vm.settings.judgeModel); ui{ vm.screen=Screen.CHAT }
    var n=run("모델","IDa","IDb"); assertTrue(m in mp(n)[0] && "gpt-4o-mini" !in mp(n)[0].take(400)); assertTrue(m !in jp(n)[0].take(300)); assertEquals(m,work().merge!!.model); assertEquals(m,work().merger)
    // 미리보기에서 이번만 바꾼다
    n=lines().size; ui{ vm.newChat() }; draft("MFAIL 이번만 "+plan("IDa","IDb")); ui{ vm.parallelDraft!!.merger="openai/gpt-4o-mini" }; r.waitForIdle(); shot("X43plan"); go(); done(); assertFalse(work().merged); assertTrue("gpt-4o-mini" in mp(n)[0]); assertEquals(m,vm.settings.parallelMerge); shot("X44fail")
    // 실패한 뒤 다른 모델로 다시 합친다
    n=lines().size; ui{ vm.mergeParallel(last(),m) }; done(); assertTrue(m in mp(n)[0]); assertEquals(m,work().merger); ui{ vm.mergeParallel(last(),"openai/none") }; r.waitForIdle(); println(vm.alert?.message) }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class ParUiFails:ParBase() {
  @Test fun many(){ on(2); println(Thread.currentThread().name); println("main "+(Thread.currentThread()===android.os.Looper.getMainLooper().thread)); repeat(60){ i-> ui{ vm.newChat() }; draft("실패 "+plan("IDa PSLEEP0.4","IDb PSLEEP0.2","IDc PFAIL","IDd PSLEEP0.1")); go(); done(); val w=work(); val at="#$i busy=${vm.busy} alert=${vm.alert?.message} ${w.pieces.map{ "${it.started}/${it.done}/${it.ok}/${it.answer.error}/${it.answer.content}" }}"; assertEquals(at,listOf(true,true,false,true),w.pieces.map{it.ok}); assertTrue(at,w.pieces.all{it.done}) } }
}
