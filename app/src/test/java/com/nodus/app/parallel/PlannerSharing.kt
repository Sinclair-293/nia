package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34])
class ShareUnit {
  fun ok(t:String,x:String,turns:List<ChatMessage> =emptyList())=Piece(title=t,task=t,done=true,started=true,turns=turns,answer=ChatMessage(role=Role.ASSISTANT,content=x))
  @Test fun facts(){ val w=Parallel(pieces=listOf(Piece(title="a"),Piece(title="b")),goals=listOf(Goal("g")),facts=listOf(Fact(1,"포트 22 열림")))
    val a="찾았습니다.\nFACT: 0x401136에 win\n- **FACT:** canary 없음  \n FACT:   포트  22 열림\nFACT:\n본문 FACT: 아님\n```nodus-ssh\necho 'x'\nFACT: 코드 안\n```\n> FACT: 0x401136에  win"
    assertEquals(listOf(Fact(0,"0x401136에 win"),Fact(0,"canary 없음")),Planner.facts(a,0,w)); assertTrue(Planner.facts("FACT: x\n```\nFACT: 닫지 않음",0,w).map{it.text}==listOf("x"))
    assertEquals(400,Planner.facts("FACT: "+"a".repeat(9999),0,w).single().text.length); assertEquals(0,Planner.facts("FACT: 새것",0,w.copy(facts=List(200){Fact(0,"$it")})).size)
    assertNull(Planner.news(w,1,0,emptySet())); assertNull(Planner.news(w,0,1,emptySet())); assertTrue("- Task 2: 포트 22 열림" in Planner.news(w,0,0,emptySet())!!)
    val d=w.copy(pieces=listOf(w.pieces[0],ok("b","끝난 결과"))); assertTrue("Task 2, b, finished: 끝난 결과" in Planner.news(d,0,1,emptySet())!!); assertNull(Planner.news(d,0,1,setOf(1)))
    val r=Planner.report(listOf(ChatMessage(role=Role.USER,content="q")),w.copy(todo=listOf("나중에 볼 것"),limit=40),setOf(0)); assertTrue("[Your todo list]\n- 나중에 볼 것" in r && "[Facts reported so far]\n1. Task 2: 포트 22 열림" in r && "Every task without \"after\" starts at once." in r); assertTrue("At most 3 tasks" in Planner.report(listOf(ChatMessage(role=Role.USER,content="q")),w.copy(limit=3),setOf(0)))
    val many=w.copy(facts=List(200){Fact(0,"$it "+"z".repeat(390))}); val big=Planner.report(listOf(ChatMessage(role=Role.USER,content="q")),many,setOf()); assertTrue(big.length<14000); assertTrue("Task 1: 199 " in big); assertFalse("Task 1: 3 " in big)
  }
  @Test fun trace(){ val cmd=ChatMessage(role=Role.NOTICE,content="> /ssh ls\nflag_here.txt\nother"); val w=Parallel(pieces=listOf(Piece(title="me",turns=listOf(cmd)),ok("b","끝",listOf(ChatMessage(role=Role.ASSISTANT,content="본다"),cmd)),Piece(title="c")))
    assertEquals("2",Planner.traceQuery("보자\nTRACE: 2")); assertEquals("flag",Planner.traceQuery("**TRACE:** `flag`")); assertNull(Planner.traceQuery("TRACE: 2\n결론")); assertNull(Planner.traceQuery("끝 TRACE: 2")); assertNull(Planner.traceQuery(""))
    assertTrue("flag_here" in Planner.trace("2",w,0)!!); assertTrue(Planner.trace("Task 2",w,0)!!.startsWith("[Task 2, b]")); assertEquals("[Lines with \"FLAG\" from other workers]\nTask 2: flag_here.txt\n",Planner.trace("FLAG",w,0)); assertNull(Planner.trace("없는말",w,0)); assertNull(Planner.trace("3",w,0)); assertNull(Planner.trace("1",w,0)) }
  @Test fun settings(){ val s=AppSettings(primaryModel="m",parallelLimit=3,parallelMore=listOf("b","","d","")); assertEquals(3,s.workers); assertEquals(3,s.modelSlots); val u=s.copy(parallelPlan=true); assertEquals(40,u.workers); assertEquals(4,u.modelSlots); assertEquals(listOf("m","b","m","d","m","b"),List(6,u::pieceModel)); assertEquals(1,u.copy(parallelMore=emptyList()).modelSlots); assertEquals(3,u.copy(parallelAll=false).workers)
    assertTrue(com.google.gson.Gson().fromJson("{}",AppSettings::class.java).parallelAll)
    val st=Planner.start("""{"goals":["g"],"reason":"r","tasks":[{"title":"a","task":"a"}],"todo":["x",3,{}," "]}""",listOf(ChatMessage(role=Role.USER,content="q")))!!; assertEquals(listOf("x","3"),st.todo)
    val w=Parallel(pieces=st.pieces,goals=st.goals,todo=st.todo); assertEquals(st.todo,Planner.step("{}",w,setOf(),emptyList())!!.todo); assertEquals(emptyList<String>(),Planner.step("""{"todo":[]}""",w,setOf(),emptyList())!!.todo) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class PlanE:PlanBase() {
  fun all(){ open(3); ui{ vm.updateSettings{ it.copy(parallelAll=true) } } }
  @Test fun many(){ all()
    val n=posts().size; draft("KEYm1 "+first("k",*Array(12){ task("ID$it PSLEEP4") })+step(1)+step(12,done=true,met=true,ev="1")); r.onNodeWithText("시작할 수 있는 조각은 모두 동시에 실행하고",substring=true).assertExists(); shot("P20many"); r.onNodeWithText("시작").performClick(); wait{ vm.busy }; flow{ work().pieces.count{ it.started }==12 }; assertTrue("12개가 함께 돈다",work().pieces.count{ it.started && !it.done }==12); val t=System.currentTimeMillis(); flow{ work().pieces.all{it.done} }; val took=System.currentTimeMillis()-t; println("TOOK $took"); assertTrue(took<12000); fin(); show(); assertEquals(40,work().limit); assertTrue(work().merged); assertEquals(12,wk(n).size); r.onNodeWithText("동시 제한 없음",substring=true).assertExists()
    ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("시작할 수 있는 조각을 모두 동시에 실행합니다",substring=true).performScrollTo(); shot("P21set"); r.onNodeWithText("조각 2 담당 모델").assertExists(); r.onNodeWithText("조각 3 담당 모델").assertDoesNotExist(); ui{ vm.updateSettings{ it.copy(parallelMore=listOf("m/b")) } }; r.waitForIdle(); r.onNodeWithText("조각 3 담당 모델").assertExists()
    r.onNodeWithText("5").performScrollTo().performClick(); r.waitForIdle(); assertFalse(vm.settings.parallelAll); assertEquals(5,vm.settings.workers) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class PlanF:PlanBase() { override val user="nui19"
  fun go(t:String){ draft(t); r.onNodeWithText("위험을 알고 실행").performClick(); wait{ vm.busy } }
  fun all(){ open(3); register(); ui{ vm.screen=Screen.CHAT; vm.updateSettings{ it.copy(parallelAll=true) } }; autoOn() }
  @Test fun share(){ all()
    // 첫째가 알린 사실이 도는 둘째에게 가고, 아무것도 끝나기 전에 Planner가 깨어 새 일을 더한다. 셋째는 첫째의 과정을 찾아본다
    val n=posts().size; go("KEYh1 "+first("k",task("IDa WCMD{{echo a1 >> ../auto.txt|||값은 0x77aa~~sleep 14|||sleep 14|||sleep 14; echo a2 >> ../auto.txt}}"),task("IDb WCMD{{sleep 5|||sleep 5|||echo b1 >> ../auto.txt; sleep 25}}"),task("IDc WCMD{{sleep 4|||TRACE:1|||TRACE:a1 >>|||echo c1 >> ../auto.txt; sleep 25}}"))+"STEPF:"+step(1,listOf(task("IDd WCMD{{echo d1 >> ../auto.txt}}"))).removePrefix("STEP1:")+step(4,done=true,met=true,ev="4"))
    flow(90000){ work().pieces.size==4 }; assertTrue("끝난 것 없이 계획했다",work().pieces.take(2).none{it.done}); assertEquals(listOf(Fact(0,"값은 0x77aa")),work().facts); fin(); show(); println(work().pieces.map{ p-> p.turns.map{ it.role+":"+it.content.take(80).replace("\n","/") } })
    assertTrue(work().pieces.all{it.ok}); val w=wk(n); val b=w.last{ "IDb" in it.substringAfter("[Your task]").take(60) }; assertTrue("- Task 1: 값은 0x77aa" in b); assertEquals("한 번만 알린다",1,Regex("- Task 1: 값은 0x77aa").findAll(b).count()); assertTrue(w.any{ "[Facts other workers reported]" in it && "IDd" in it }); assertTrue(rp(n).any{ "[Facts reported so far]" in it })
    val c=work().pieces[2].turns.map{it.content}; assertTrue(c.any{ it.startsWith("[Task 1, IDa]") && "echo a1" in it }); assertTrue(c.any{ it.startsWith("[Lines with \"a1 >>\"") }); assertTrue("d1" in f()); r.onNodeWithText("서로 알린 사실 1개 펼치기").performScrollTo().performClick(); r.waitForIdle(); r.onNodeWithText("[1] 값은 0x77aa").assertExists(); shot("P22facts")
    // 메시지는 사용자와 AI가 번갈아 온다
    w.forEach{ p-> val roles=com.google.gson.JsonParser.parseString(p.substring(5)).asJsonObject.getAsJsonArray("messages").map{ it.asJsonObject["role"].asString }; assertTrue(roles.zipWithNext().none{ it.first==it.second }) }
    val s=vm.current; assertEquals(s.messages.last().parallel,Backup.importJson(Backup.exportJson(listOf(s),Personalization())).sessions.single().messages.last().parallel) }
  @Test fun sessions(){ all()
    // 연결 하나의 세션 한도(10)보다 많은 14개가 명령을 내도 거절되지 않고 모두 끝난다
    go("KEYh2 "+first("k",*Array(14){ task("ID$it WCMD{{echo s$it >> ../auto.txt; sleep 2|||echo t$it >> ../auto.txt}}") })+step(1)+step(14,done=true,met=true,ev="1")); fin(); assertTrue(work().pieces.map{it.answer.error}.toString(),work().pieces.all{it.ok}); assertEquals(28,f().lines().size); assertTrue(work().merged) }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class FreeA:PlanBase() { override val user="nui20"
  @Test fun minute(){ open(3); register(); ui{ vm.screen=Screen.CHAT; vm.updateSettings{ it.copy(parallelAll=true) } }; autoOn()
    // 60초를 넘기고 1MB를 넘겨도 끊지 않는다. 버튼으로 실행하는 규칙은 그대로다
    clear(); val n=posts().size; draft("KEYq1 "+first("k",task("IDa WCMD{{sleep 66; echo long >> ../auto.txt}}"),task("IDb WCMD{{seq 1 700000; echo big >> ../auto.txt}}"))+step(2,done=true,met=true,ev="1")); r.onNodeWithText("위험을 알고 실행").performClick(); wait{ vm.busy }; flow(150000){ !vm.busy }; quiet(); show(); println("FREE "+work().pieces.map{ p-> p.answer.error.toString()+" | "+p.turns.map{ it.content.take(60)+" ~~ "+it.content.takeLast(120) } }); println("FREEOK "+work().pieces.map{ it.ok }+" cut="+work().pieces.map{ p-> p.turns.map{ "생략" in it.content } }+" lim="+wk(n).map{ ("There is no time limit" in it) to ("at most 60 seconds" in it) }+" len="+wk(n).map{ it.take(3000) }); assertEquals(setOf("long","big"),f().lines().toSet()); assertTrue(work().pieces.all{it.ok}); val out=work().pieces.map{ p-> p.turns.first{ it.content.startsWith("> /ssh") }.content }; assertTrue(out[0].takeLast(60),Regex("종료 코드 0 · 6[6-9]").containsMatchIn(out[0])); assertTrue("생략" in out[1] && "종료 코드 0" in out[1]); assertTrue(wk(n).all{ "There is no time limit" in it && "at most 60 seconds" !in it }) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class FreeB:PlanBase() { override val user="nui21"
  @Test fun stops(){ open(3); register(); ui{ vm.screen=Screen.CHAT; vm.updateSettings{ it.copy(parallelAll=true) } }; autoOn()
    // 시간 제한이 없어도 중단하면 서버의 프로그램까지 멈춘다. TERM을 무시하는 것도
    draft("KEYq2 "+first("k",task("IDa WCMD{{echo x1 >> ../auto.txt; sleep 3601}}"),task("IDb WCMD{{trap '' TERM; echo x2 >> ../auto.txt; sleep 3602}}"))); r.onNodeWithText("위험을 알고 실행").performClick(); wait{ vm.busy }; flow{ f().lines().size==2 }; r.onNodeWithContentDescription("중단").performClick(); quiet(); Thread.sleep(7000); assertEquals("",sh("ps -o stat=,args= -u $user | grep -v ^Z | grep 'sleep 360'")); assertFalse(vm.busy)
    // 사람이 누를 때의 규칙에는 60초가 그대로 있다
    ui{ vm.changeLock{ it.copy(autoRun=false) } }; val n=posts().size; ui{ vm.newChat(); vm.input="안녕"; vm.send() }; quiet(); assertTrue("at most 60 seconds" in posts().drop(n).first()); assertTrue(com.nodus.app.logic.Ssh.runScript(60).contains("timeout -k 5 60 ")) }
  @Test fun poor(){ open(3); ui{ vm.updateSettings{ it.copy(parallelAll=true) } }; quiet()
    // 잔액이 적으면 답변이 너무 짧아지지 않는 만큼만 동시에 돌린다
    val left=vm.balance!!.remaining!!; val price=vm.catalog.find("openai/gpt-4o-mini"); println("BALANCE $left $price"); draft("KEYq3 "+first("k",task("IDa 바로"))+step(1,done=true,met=true,ev="1")); r.onNodeWithText("시작").performClick(); wait{ vm.busy }; fin(); println("LIMIT ${work().limit}"); assertTrue(work().merged)
    val pricey=vm.catalog.filter{ it.chat && !it.restricted && !it.special && it.sampling && (it.rate(100)?.second ?: 0.0)>=10e-6 }.maxByOrNull{ it.rate(100)!!.second }; println("PRICEY $pricey"); if(pricey!=null){ ui{ vm.updateSettings{ it.copy(primaryModel=pricey.id) } }; draft("KEYq4 "+first("k",task("IDa 바로"))+step(1,done=true,met=true,ev="1")); r.onNodeWithText("시작").performClick(); wait{ vm.busy || vm.alert!=null }; assertNull(vm.alert?.message,vm.alert); fin(); println("LIMIT2 ${work().limit}"); assertTrue(work().limit<40) } }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class FreeC:AutoBase() { override val user="nui22"
  @Test fun background(){ ready(); ui{ vm.updateSettings{ it.copy(budgetLock=false,notifyDone=true) } }; ui{ vm.setSshEnabled(true) }; register(); autoOn(); ui{ vm.screen=Screen.CHAT }
    val app=org.robolectric.Shadows.shadowOf(r.activity.application); fun started(){ while(app.nextStartedService!=null){}; while(app.nextStoppedService!=null){} }
    val nm=org.robolectric.Shadows.shadowOf(r.activity.getSystemService(android.app.NotificationManager::class.java))
    // 앱을 벗어나도 이어지고, 명령 사이에 서비스를 끄지 않으며, 끝날 때 한 번만 알린다
    clear(); started(); ui{ vm.newChat(); vm.input="AUTOC:echo AUTOLOOP0 >> auto.txt; echo AUTOLOOP"; vm.send(); vm.visible=false }; r.waitUntil(60000){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); f().lines().size>=6 }
    assertNotNull(app.nextStartedService); assertNull("명령 사이에 서비스를 다시 켬",app.nextStartedService); assertNull("명령 사이에 서비스를 끔",app.nextStoppedService); assertNull("끝나지 않았는데 알림",nm.getNotification(2))
    ui{ vm.stop() }; quiet(); org.robolectric.shadows.ShadowLooper.idleMainLooper(6,java.util.concurrent.TimeUnit.SECONDS); assertNotNull(app.nextStoppedService); ui{ vm.visible=true }
    clear(); say("AUTOC:echo one >> auto.txt"){ vm.visible=false }; assertEquals("one",f()); assertNotNull("끝났는데 알림이 없음",nm.getNotification(2)); ui{ vm.visible=true }
    // 인증 창이 떠 있는 사이 앱을 벗어나 거절되면, 돌아왔을 때 다시 묻는다
    clear(); ui{ vm.lock.lock() }; val g=kotlinx.coroutines.CompletableDeferred<Boolean>(); testAuth.gate=g; val k=testAuth.asked.size; ui{ vm.newChat(); vm.input="AUTOC:echo p1 >> auto.txt"; vm.send() }; wait{ testAuth.asked.size==k+1 }; ui{ vm.visible=false }; testAuth.pass=false; g.complete(false); quiet(); assertEquals("",f()); assertNull(vm.alert); testAuth.gate=null; testAuth.pass=true; ui{ vm.visible=true }; wait{ f()=="p1" }; quiet(); assertEquals(k+2,testAuth.asked.size)
    // 앱을 보면서 거절하면 되풀이해 묻지 않는다
    clear(); ui{ vm.lock.lock() }; testAuth.pass=false; val n=testAuth.asked.size; say("AUTOC:echo p2 >> auto.txt"); Thread.sleep(500); quiet(); assertEquals(n+1,testAuth.asked.size); assertEquals("",f()); ui{ vm.alert=null }; testAuth.pass=true
    // 잠그지 않음: 키를 바꾸기 전에는 기다리고, 바꾼 뒤에는 앱을 보지 않아도 실행한다
    ui{ vm.changeLock{ it.copy(sshNever=true) } }; wait{ vm.lock.rules.sshNever }; quiet(); clear(); say("AUTOC:echo q1 >> auto.txt"){ vm.visible=false }; assertEquals("인증이 필요한 키인데 뒤에서 인증을 띄움","",f()); ui{ vm.visible=true }; wait{ f()=="q1" }; quiet(); clear(); val z=testAuth.asked.size; ui{ vm.lock.screenOff() }; say("AUTOC:echo q2 >> auto.txt"){ vm.visible=false }; assertEquals("q2",f()); assertEquals(z,testAuth.asked.size); ui{ vm.visible=true } }
}
