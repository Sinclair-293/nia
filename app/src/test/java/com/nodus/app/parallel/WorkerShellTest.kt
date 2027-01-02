package com.nodus.app
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
abstract class WorkBase:AutoBase() {
  fun workers(from:Int)=posts().drop(from).filter{"[Independent part]" in it}
  fun kinds(from:Int,k:String)=posts().drop(from).filter{k in it}
  fun plan(vararg t:String)="JUDGE:"+"""{"split":true,"reason":"독립된 작업","parts":["""+t.mapIndexed{i,x->"""{"title":"조각이름$i","task":"$x","messages":[],"files":[],"needs":[]}"""}.joinToString(",")+"]}§"
  fun begin(limit:Int=3){ ready(); ui{ vm.updateSettings{ it.copy(parallel=true,parallelLimit=limit,budgetLock=false,primaryModel="openai/gpt-4o-mini") } }; register(); ui{ vm.screen=Screen.CHAT } }
  fun draft(t:String){ ui{ vm.newChat() }; r.waitForIdle(); type(t); r.onNodeWithContentDescription("병렬 작업").performClick(); try{ wait{ vm.parallelDraft!=null } }catch(e:Throwable){ throw AssertionError("DRAFT 알림=${vm.alert?.message} 오늘=${vm.usage.today} 잔액=${vm.balance?.remaining}",e) } }
  /** 아주 빨리 끝난 작업도 시작한 것으로 본다 */
  fun begun()=vm.busy || vm.parallelDraft==null && vm.current.messages.lastOrNull()?.parallel!=null
  fun start(t:String){ draft(t); r.onNodeWithText("위험을 알고 실행").performClick(); try{ wait{ begun() } }catch(e:Throwable){ throw AssertionError("START 알림=${vm.alert?.message} 창=${vm.parallelDraft!=null} 질문=${vm.secretQuestion!=null} 결과=${vm.current.messages.lastOrNull()?.parallel?.pieces?.map{it.answer.error}} 잔액=${vm.balance?.remaining}",e) } }
  fun long(ms:Long=60000,c:()->Boolean){ r.waitUntil(ms){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); c() }; r.waitForIdle() }
  fun done(){ long{ vm.current.messages.lastOrNull()?.parallel!=null && !vm.busy }; quiet() }
  fun work()=vm.current.messages.last().parallel!!
  fun home()="/home/$user/nodus"
  fun Piece.ran()=turns.filter{ it.content.startsWith("> /ssh ") }
  fun show(){ work().pieces.forEach{ p-> println("  ${p.title} done=${p.done} err=${p.answer.error} turns=${p.turns.map{ it.role.take(1)+":"+it.content.replace('\n','/').take(90) }} ans=${p.answer.content.take(120)}") } }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class WorkA:WorkBase() { override val user="nui12"
  @Test fun flow(){ begin()
    // 자동 실행이 꺼져 있으면 조각은 명령을 모르고, 써도 실행하지 않는다
    var n=posts().size; draft("둘 "+plan("IDa WCMD{{echo no >> ../auto.txt}}","IDb PCODE")); assertNull(vm.parallelDraft!!.server); assertFalse("run shell commands" in kinds(n,"You decide whether").single()); r.onNodeWithText("병렬 실행").performClick(); done(); show(); assertEquals("",f()); assertFalse(workers(n).any{"[SSH]" in it||"Autonomous" in it}); assertTrue(work().pieces.all{it.turns.isEmpty()}); assertEquals(0,vm.sshLog.entries.size)
    autoOn(); val asked=testAuth.asked.size; val acc=accepted()
    n=posts().size; val steps={x:String->"ID$x WCMD{{echo s$x >> ../auto.txt; sleep 1.5; echo e$x >> ../auto.txt; echo OUT$x|||pwd; echo 0x4011a$x|||echo c$x >> ../auto.txt; false}}"}
    draft("셋 "+plan(steps("a"),steps("b"),steps("c"))); assertTrue("run shell commands" in kinds(n,"You decide whether").single()); assertEquals("",f()); shot("Z1plan"); r.onNodeWithText("AI 3개가 서로 모른 채",substring=true).assertExists(); r.onNodeWithText("횟수 제한이 없고",substring=true).assertExists(); r.onNodeWithText("4개 이상이 나갑니다",substring=true).assertExists()
    r.onNodeWithText("위험을 알고 실행").performClick(); wait{ vm.busy }; long{ f().lines().size>=3 }; assertEquals("동시에 셋",setOf("sa","sb","sc"),f().lines().take(3).toSet()); shot("Z2run"); done(); show()
    assertEquals(9,f().lines().size); assertTrue(work().merged); assertTrue(work().pieces.all{ it.ok && it.ran().size==3 && it.turns.size==6 }); listOf("a","b","c").forEachIndexed{ i,x-> val p=work().pieces[i]; assertTrue("OUT$x" in p.turns[1].content && "nodus-ssh" in p.turns[0].content && "종료 코드 1" in p.turns[5].content); assertTrue("result of ID$x" in vm.current.messages.last().content) }
    assertEquals(asked,testAuth.asked.size); assertEquals(acc,accepted()); assertEquals(9,vm.sshLog.entries.count{it.auto}); val w=workers(n); assertEquals(12,w.size); assertEquals(14,posts().size-n); assertEquals(14,work().requests); assertEquals(0.14,work().cost,1e-9)
    assertEquals(3,w.map{ Regex("part[1-3]-[0-9a-f]{4}").find(it)!!.value }.toSet().size); assertTrue(w.all{"[Autonomous worker]" in it}); assertTrue(w.any{"OUTa" in it}); assertFalse("다른 조각의 출력이 섞임",w.filter{"IDa " in it}.any{"OUTb" in it||"OUTc" in it}); assertFalse(kinds(n,"Parts of the user").any{"[SSH]" in it})
    r.onNodeWithText("[1] 조각이름0").performScrollTo(); shot("Z3done"); r.onNodeWithText("[1] 조각이름0").performClick(); r.waitForIdle(); shot("Z4open"); assertTrue(r.onAllNodesWithText("종료 코드",substring=true).fetchSemanticsNodes().isNotEmpty())
    val s=vm.current; assertEquals(s.messages.last().parallel,Backup.importJson(Backup.exportJson(listOf(s),Personalization())).sessions.single().messages.last().parallel)
    // 명령이 든 조각이 있으면 캡처를 막고, 잠기면 가린다
    fun secure()=r.activity.window.attributes.flags and FLAG_SECURE!=0
    ui{ vm.changeLock{ it.copy(blockCapture=true) } }; quiet(); assertTrue(secure()); ui{ vm.lock.lock() }; r.waitForIdle(); assertTrue(r.onAllNodesWithText("종료 코드",substring=true).fetchSemanticsNodes().isEmpty()); assertTrue(r.onAllNodesWithText("echo sa",substring=true).fetchSemanticsNodes().size==2); shot("Z5locked"); ui{ vm.newChat() }; r.waitForIdle(); assertFalse(secure()); ui{ vm.unlock() }; quiet()
    // 저장된 뒤에도 과정이 남는다
    ui{ vm.openSession(s.id) }; r.waitForIdle(); assertEquals(9,work().pieces.sumOf{it.ran().size})
  }
  @Test fun stop(){ begin(4); autoOn()
    // 횟수 제한 없이 되풀이하다가 중단하면 모두 멈추고 서버의 프로그램도 죽는다
    start("넷 "+plan("IDa WLOOP{{echo a >> ../auto.txt}}","IDb WLOOP{{echo b >> ../auto.txt}}","IDc WLOOP{{echo c >> ../auto.txt; sleep 41}}","IDd WLOOP{{echo d >> ../auto.txt; sleep 42}}"))
    long{ f().lines().let{ l-> l.count{it=="a"}>=12 && l.count{it=="b"}>=12 && "c" in l && "d" in l } }; assertTrue(work().pieces[2].toString().take(200),work().pieces[2].seconds>=1.0||f().lines().size<40); shot("Z6loop"); r.onNodeWithContentDescription("중단").performClick(); quiet(); Thread.sleep(1200); val k=f(); assertEquals("",sh("ps -o stat=,args= -u $user | grep -v ^Z | grep -E 'sleep 4[12]'")); Thread.sleep(1500); quiet(); assertEquals(k,f()); show(); assertTrue("오류",work().pieces.all{ it.done && it.answer.error==ChatMessage.STOPPED }); assertNull("합치기",work().merge); assertNull("알림 ${vm.alert?.message}",vm.alert); assertTrue("진행 중",work().pieces.none{ p-> p.turns.any{ it.content.endsWith("[진행 중]") } }); assertEquals("연결 하나가 남는다","1",sh("pgrep -fc '^sshd: $user .priv'")); shot("Z7stopped")
    // 바로 다시 쓸 수 있다
    ui{ vm.changeLock{ it.copy(autoRun=false) } }; quiet(); go("echo again"); assertTrue(last().let{"again" in it}) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class WorkB:WorkBase() { override val user="nui13"
  @Test fun off(){ begin(2); autoOn()
    // 도는 사이 끄면 새 명령을 실행하지 않고, 이미 돌던 명령의 출력도 보내지 않는다
    start("둘 "+plan("IDa WCMD{{echo a1 >> ../auto.txt; sleep 2; echo LATE|||echo a2 >> ../auto.txt}}","IDb WCMD{{echo b1 >> ../auto.txt; sleep 2|||echo b2 >> ../auto.txt}}")); long{ f().lines().size==2 }; val n=posts().size; ui{ vm.changeLock{ it.copy(autoRun=false) } }; done(); show(); assertEquals(setOf("a1","b1"),f().lines().toSet()); assertEquals(n,posts().size); assertTrue(work().pieces.all{ !it.ok && "꺼져" in it.answer.error!! && it.turns.size==2 }); assertTrue("LATE" in work().pieces[0].turns[1].content); shot("Z8off")
    // 다시 켜고 실패한 조각을 실행하면 하던 데서 이어서 한다
    val c=work().cost; autoOn(); r.onNodeWithText("실패한 조각 2개 다시 실행").performScrollTo().performClick(); wait{ vm.parallelDraft!=null }; shot("Z9retry"); r.onNodeWithText("위험을 알고 실행").performClick(); done(); show(); assertEquals(setOf("a1","b1","a2","b2"),f().lines().toSet()); assertEquals(4,f().lines().size); assertTrue(work().merged); assertTrue(work().pieces.all{it.turns.size==4}); assertTrue(work().cost>c); println("cost $c ${work().cost}"); assertEquals(0.01*8,work().cost,1e-9)
    // SSH를 끄면 바로 모두 멈춘다
    clear(); start("둘 "+plan("IDa WCMD{{echo a1 >> ../auto.txt; sleep 43}}","IDb WCMD{{echo b1 >> ../auto.txt; sleep 43}}")); long{ f().lines().size==2 }; ui{ vm.setSshEnabled(false) }; quiet(); Thread.sleep(1200); assertEquals("",sh("ps -o stat=,args= -u $user | grep -v ^Z | grep 'sleep 43'")); assertFalse(vm.lock.rules.autoRun) }
  @Test fun away(){ begin(2); autoOn()
    // 잠기지 않았으면 채팅을 벗어나도 계속하고, 벗어난 사이 잠겼으면 기다렸다가 돌아와서 이어서 한다
    fun check(name:String,leave:()->Unit,back:()->Unit){ clear(); start("둘 "+plan("IDa WCMD{{echo a1 >> ../auto.txt; sleep 1|||echo a2 >> ../auto.txt}}","IDb WCMD{{echo b1 >> ../auto.txt; sleep 1|||echo b2 >> ../auto.txt}}")); long{ f().lines().size==2 }; ui{ leave() }; repeat(60){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(50) }; assertEquals(name,2,f().lines().size); assertTrue(name,vm.busy); ui{ back() }; done(); assertEquals(name,4,f().lines().size); assertTrue(name,work().merged) }
    fun on(name:String,leave:()->Unit,back:()->Unit){ clear(); start("둘 "+plan("IDa WCMD{{echo a1 >> ../auto.txt; sleep 1|||echo a2 >> ../auto.txt}}","IDb WCMD{{echo b1 >> ../auto.txt; sleep 1|||echo b2 >> ../auto.txt}}")); long{ f().lines().size==2 }; ui{ leave() }; long{ f().lines().size==4 }; ui{ back() }; done(); assertTrue(name,work().merged) }
    on("설정",{ vm.screen=Screen.SETTINGS },{ vm.screen=Screen.CHAT }); on("앱을 벗어남",{ vm.visible=false },{ vm.visible=true }); var id=""; on("다른 대화",{ id=vm.current.id; vm.newChat() },{ vm.openSession(id) }); check("잠김",{ vm.visible=false; vm.lock.lock() },{ vm.visible=true })
    // 기다리는 중에도 멈출 수 있다
    clear(); start("둘 "+plan("IDa WCMD{{echo a1 >> ../auto.txt}}","IDb WCMD{{echo b1 >> ../auto.txt}}")); ui{ vm.screen=Screen.SETTINGS }; repeat(30){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(50) }; ui{ vm.stop(); vm.screen=Screen.CHAT }; quiet(); Thread.sleep(500); quiet(); val x=f(); assertTrue(x,x.lines().size<=2); assertFalse(vm.busy) }
  @Test fun lock(){ begin(3); autoOn(); ui{ vm.changeLock{ it.copy(autoRun=true) } }; quiet()
    // 도는 사이 잠기면 돌던 명령은 끝나고, 다음 명령 앞에서 인증을 한 번만 받는다
    val t=plan("IDa WCMD{{echo a1 >> ../auto.txt; sleep 1.5|||echo a2 >> ../auto.txt}}","IDb WCMD{{echo b1 >> ../auto.txt; sleep 1.5|||echo b2 >> ../auto.txt}}","IDc WCMD{{echo c1 >> ../auto.txt; sleep 1.5|||echo c2 >> ../auto.txt}}")
    start("셋 $t"); long{ f().lines().size==3 }; var a=testAuth.asked.size; ui{ vm.lock.lock() }; done(); show(); assertEquals(a+1,testAuth.asked.size); assertEquals(6,f().lines().size); assertTrue(work().merged); assertEquals(0,GuardedSpi.refused)
    // 인증을 거절하면 다른 조각이 또 묻지 않는다
    clear(); start("셋 $t"); long{ f().lines().size==3 }; a=testAuth.asked.size; testAuth.pass=false; ui{ vm.lock.lock() }; done(); show(); assertEquals("한 번만 묻는다",a+1,testAuth.asked.size); assertEquals(3,f().lines().size); assertTrue(work().pieces.all{ !it.ok && "취소" in it.answer.error!! && it.turns.size==2 && "nodus-ssh" in it.answer.content }); ui{ vm.lock.lock() }; r.waitForIdle(); assertTrue("잠겼는데 명령이 보임",r.onAllNodesWithText("nodus-ssh",substring=true).fetchSemanticsNodes().isEmpty()); shot("Z13locked"); testAuth.pass=true; ui{ vm.unlock() }; quiet()
    testAuth.pass=true; r.onNodeWithText("실패한 조각 3개 다시 실행").performScrollTo().performClick(); wait{ vm.parallelDraft!=null }; r.onNodeWithText("위험을 알고 실행").performClick(); done(); show(); assertEquals(6,f().lines().size); assertTrue(work().merged) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class WorkC:WorkBase() { override val user="nui14"
  val tok="ghp_"+"a1B2".repeat(9)
  @Test fun secrets(){ begin(2); autoOn(); val leak="printf 'ghp_%s' a1B2a1B2a1B2a1B2a1B2a1B2a1B2a1B2a1B2; echo"
    // 둘 다 비밀을 내면 차례로 묻고, 답하기 전에는 보내지 않는다
    var n=posts().size; start("둘 "+plan("IDa WCMD{{$leak a}}","IDb WCMD{{$leak b}}")); long{ vm.secretQuestion!=null }; shot("Z10secret"); repeat(20){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(40) }; assertEquals(2,workers(n).size); r.onNodeWithText("대화에도 가린 채로",substring=true).assertExists(); var q=vm.secretQuestion; r.onNodeWithText("가리고 보내기").performClick(); long{ vm.secretQuestion!=null && vm.secretQuestion!==q }; r.onNodeWithText("가리고 보내기").performClick(); done(); show(); assertFalse(posts().drop(n).any{ tok in it }); assertTrue(work().merged); assertFalse(tok in vm.current.messages.toString()); assertTrue(vm.sshLog.entries.none{ tok in it.command })
    // 취소하면 그 조각만 멈추고, 나머지는 끝까지 한다
    n=posts().size; start("둘 "+plan("IDa WCMD{{$leak a}}","IDb WCMD{{echo fine}}")); long{ vm.secretQuestion!=null }; r.onNodeWithText("취소").performClick(); done(); show(); assertFalse(work().pieces[0].ok); assertTrue("비밀" in work().pieces[0].answer.error!!); assertTrue(work().pieces[1].ok); assertFalse(posts().drop(n).any{ tok in it })
    // 다시 실행해도 보내지 않은 출력을 묻지 않고 보내지 않는다
    r.onNodeWithText("실패한 조각 1개 다시 실행").performScrollTo().performClick(); wait{ vm.parallelDraft!=null }; r.onNodeWithText("위험을 알고 실행").performClick(); long{ vm.secretQuestion!=null }; assertFalse(posts().drop(n).any{ tok in it }); r.onNodeWithText("그대로 보내기").performClick(); q=null; long{ vm.secretQuestion!=null }; assertTrue(vm.secretQuestion!!.found.toString(),"합칠" in vm.secretQuestion!!.found.toString()); r.onNodeWithText("그대로 보내기").performClick(); done(); show(); assertTrue(work().pieces.all{it.ok}); assertTrue(posts().drop(n).any{ tok in it }) }
  @Test fun failures(){ begin(3); autoOn()
    // 잘못된 요청은 이유를 돌려주고, 세 번 이어지면 그 조각만 그만둔다. 요청이 실패하면 하던 데서 이어서 한다
    var n=posts().size; start("셋 "+plan("IDx WCMD{{BAD!|||echo ok >> ../auto.txt}}","IDy WLOOP{{BAD}}","IDz${System.nanoTime()} WCMD{{echo z1 >> ../auto.txt|||500!|||echo z2 >> ../auto.txt}}").replace("WLOOP{{BAD}}","WCMD{{BAD!|||BAD!|||BAD!|||BAD!}}")); done(); show(); assertEquals(setOf("ok","z1"),f().lines().toSet()); val p=work().pieces; assertTrue(p[0].ok); assertTrue("Send exactly" in posts().drop(n).joinToString()||"실행하지 않았습니다" in posts().drop(n).joinToString()); assertTrue("3번" in p[1].answer.error!!); assertEquals(3,workers(n).count{"IDy" in it}); assertFalse(p[2].ok); assertEquals(2,p[2].turns.size); assertNull(work().merge); shot("Z11fail"); r.onAllNodesWithText("[2] 조각이름1")[1].performScrollTo().performClick(); shot("Z12bad")
    ui{ vm.retryParallel(vm.current.messages.last()) }; wait{ vm.parallelDraft!=null }; assertEquals(listOf(1,2),vm.parallelDraft!!.indexes); ui{ vm.cancelParallel() }
    // 임시 대화의 명령은 기록에 남기지 않는다
    val logs=vm.sshLog.entries.size; clear(); ui{ vm.newChat(true) }; type("둘 "+plan("IDa WCMD{{echo t1 >> ../auto.txt}}","IDb WCMD{{echo t2 >> ../auto.txt}}")); r.onNodeWithContentDescription("병렬 작업").performClick(); wait{ vm.parallelDraft!=null }; r.onNodeWithText("위험을 알고 실행").performClick(); done(); assertEquals(2,f().lines().size); assertEquals(logs,vm.sshLog.entries.size) }
}
/** 한 연결에서 명령을 하나만 허용하는 서버 */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class WorkD:WorkBase() { override val user="nui15"; override val port="2208"
  @Test fun sessions(){ begin(2); autoOn(); start("둘 "+plan("IDa WCMD{{echo a >> ../auto.txt; sleep 2; echo ENDA}}","IDb WCMD{{echo b >> ../auto.txt; sleep 2; echo ENDB|||echo x|||echo y|||echo z}}")); done(); show(); val all=work().pieces.flatMap{it.turns}.joinToString{it.content}; assertTrue(all,"MaxSessions" in all||"MaxSessions" in work().pieces.joinToString{it.answer.error.orEmpty()}); assertTrue("거절당한 쪽 때문에 돌던 명령이 끊김","ENDA" in all||"ENDB" in all); assertFalse("연결이 끊어" in all) }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class WorkE:WorkBase() { override val user="nui16"
  @Test fun long(){ begin(2); autoOn()
    // 모델이 읽을 수 있는 길이에 가까워지면 오래된 출력부터 줄이고, 마지막 출력은 그대로 보낸다
    val small=vm.catalog.filter{ it.contextLength in 8000..33000 && it.chat }.minByOrNull{ it.contextLength }!!; println("모델 ${small.id} ${small.contextLength}"); ui{ vm.updateSettings{ it.copy(parallelModel=small.id,parallelMerge="openai/gpt-4o-mini",parallelJudge="openai/gpt-4o-mini",maxTokens=500) } }
    val n=posts().size; start("둘 "+plan("IDa WCMD{{"+(1..12).joinToString("|||"){ "echo BEGIN$it; seq ${it}00000 ${it}00900; echo TAIL$it" }+"}}","IDb WCMD{{echo fine}}")); done(); show(); assertTrue(work().pieces[0].answer.error.toString(),work().pieces[0].ok); assertEquals(12,work().pieces[0].ran().size)
    val w=workers(n).filter{"IDa" in it}; println(w.map{it.length}); assertEquals(13,w.size); assertTrue(w.last().contains("characters left out")); assertTrue("TAIL12" in w.last() && "TAIL1" in w.last()); w.forEach{ assertTrue("${it.length}",it.length<small.contextLength*4) }; assertTrue("저장된 것은 줄이지 않는다",work().pieces[0].ran().all{ it.content.length>5000 }) }
  @Test fun budget(){ begin(2); autoOn()
    // 한도에 닿으면 새 요청을 보내지 않는다
    ui{ vm.updateSettings{ it.copy(budgetLock=true,dailyLimit=0.12,totalLimit=0.0) } }; val n=posts().size; start("둘 "+plan("IDa WLOOP{{echo a >> ../auto.txt}}","IDb WLOOP{{echo b >> ../auto.txt}}")); done(); show(); println("요청 ${posts().size-n} 사용 ${vm.usage.total} ${vm.alert?.message}"); assertTrue(work().pieces.all{ !it.ok && it.answer.error!=null }); assertTrue(posts().size-n<=16); val k=f(); Thread.sleep(800); quiet(); assertEquals(k,f()) }
  @Test fun files(){
    val run=Piece("t","x",turns=listOf(ChatMessage(role=Role.ASSISTANT,content="a",cost=0.1),ChatMessage(role=Role.NOTICE,content=Ssh.started("ls"))),started=true,answer=ChatMessage(role=Role.ASSISTANT,cost=0.2))
    val m=ChatMessage(role=Role.ASSISTANT,parallel=Parallel(listOf(run,run.copy(done=true))))
    val s=Pieces.settle(m,"앱 종료").parallel!!; assertTrue(s.pieces[0].turns[1].content.endsWith("오류: 앱 종료")); assertEquals("앱 종료",s.pieces[0].answer.error); assertEquals(0.6,s.cost,1e-9)
    val id=run.turns[0].id; assertTrue(m.has(id)); assertEquals(0.5,m.update(id){ it.copy(cost=0.5) }.parallel!!.pieces[0].turns[0].cost!!,1e-9)
    // 과정이 없는 예전 파일도 읽는다
    val j=Backup.exportJson(listOf(ChatSession(title="x",messages=listOf(m))),Personalization()); val old=j.replace(Regex("(?s)\"turns\": *\\[.*?\\],\\s*\"answer\""),"\"answer\""); assertNotEquals(j,old); assertEquals(emptyList<ChatMessage>(),Backup.importJson(old).sessions[0].messages[0].parallel!!.pieces[0].turns) }
}

/** 도는 중에 아무 때나 중단해도 서버에 남는 프로그램이 없다 */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class WorkF:WorkBase() { override val user="nui16"
  @Test fun stops()=stops(0..3)
  @Test fun stops2()=stops(4..7)
  @Test fun stops3()=stops(8..11)
  fun stops(x:IntRange){ begin(4); autoOn(); val a=accepted()
    x.forEach{ i-> println("SPENT $i ${vm.usage.today} ${vm.balance?.remaining}"); clear(); start("넷 "+plan("IDa WLOOP{{echo a >> ../auto.txt}}","IDb WLOOP{{echo b >> ../auto.txt}}","IDc WCMD{{echo c >> ../auto.txt; sleep 71}}","IDd WCMD{{echo d >> ../auto.txt; sleep 72}}")); long{ f().lines().let{ l-> "c" in l && "d" in l } }; Thread.sleep(i*23L); ui{ vm.stop() }; quiet(); var t=0; while(sh("ps -o stat=,args= -u $user | grep -v ^Z | grep -E 'sleep 7[12]'")!=""&&t++<25) Thread.sleep(100); assertEquals("$i","",sh("ps -o stat=,args= -u $user | grep -v ^Z | grep -E 'sleep 7[12]'")); val k=f(); Thread.sleep(300); assertEquals(k,f()) }
    assertEquals("중단해도 연결은 그대로다",a,accepted()) }
}
