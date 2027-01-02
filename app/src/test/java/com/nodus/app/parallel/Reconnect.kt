package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.*
import com.nodus.app.state.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.util.ReflectionHelpers as RH
import java.util.concurrent.TimeUnit
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Fix55Cut:PlanBase() { override val user="nui28"
  fun cuts(from:Int)=java.io.File(MockServer.log).readLines().drop(from).filter{it.startsWith("CUT ")}
  fun logSize()=java.io.File(MockServer.log).readLines().size
  @Before fun clean(){ ready(); ui{ vm.changeLock{ it.copy(autoRun=false) }; vm.updateSettings{ it.copy(parallelRefine=false,parallelJoin=false,parallelTokens=0) } } }
  /** 계획, 다듬기, 조각, 합치기가 모두 끊겨도 이어지고 글이 겹치지 않으며 요금이 빠지지 않는다 */
  @Test fun all(){ open(3); ui{ vm.updateSettings{ it.copy(parallelRefine=true) } }; val n=posts().size; val l=logSize(); val before=vm.usage.total
    begin2("KEYcut1 RCUT2 MCUT1 "+first("k",task("IDa PCUT2a PVAL0x401136"),task("IDb PVAL0x77"))+"REF1:"+"""{"specs":[],"return":[]}§"""+step(2,done=true,met=true,ev="1")); var seen=false; flow{ if(vm.reconnecting && r.onAllNodesWithText("연결이 끊겨 다시 연결하는 중").fetchSemanticsNodes().isNotEmpty()) seen=true; !vm.busy }; quiet(); show()
    repeat(80){ org.robolectric.shadows.ShadowLooper.idleMainLooper(100,TimeUnit.MILLISECONDS); Thread.sleep(20) }
    val w=work(); println("CUTS ${cuts(l)} req=${w.requests} posts=${posts().size-n} cost=${w.cost} usage=${vm.usage.total-before} tokens=${w.tokens}"); println(vm.current.messages.last().content)
    assertTrue(seen); assertFalse(vm.reconnecting); assertEquals(5,cuts(l).size); assertTrue(w.pieces.all{it.ok}); assertTrue(w.merged); assertTrue(w.goals[0].met); assertFalse("HALF" in vm.current.messages.last().content); assertFalse(w.pieces.any{"HALF" in it.answer.content})
    assertEquals(posts().size-n,w.requests); val good=w.requests-5; assertEquals("작업에 적힌 요금",good*0.01+5*0.02,w.cost,1e-9); assertEquals("전체 사용액",w.cost,vm.usage.total-before,1e-9); assertTrue(w.tokens>good*150L); assertNull(vm.alert) }
  /** 계속 끊기면 정한 만큼만 다시 보내고 멈춘다 */
  @Test fun giveUp(){ open(2); val n=posts().size; begin2("KEYcut2 "+first("k",task("IDa PCUT9b"),task("IDb 바로"))+step(1,done=true,met=true,ev="2")); fin(); show(); val a=wk(n).count{"IDa" in it.substringAfterLast("[Your task]")}; assertEquals(6,a); assertTrue(work().pieces[0].answer.error!!,"끊겼" in work().pieces[0].answer.error!!); assertTrue(work().pieces[1].ok) }
  /** 나누기만 하는 작업은 화면에 알린 호출 수를 지킨다 */
  @Test fun fixedCalls(){ on(); ui{ vm.updateSettings{ it.copy(parallelPlan=false) } }; val n=posts().size; draft("둘 "+plan("IDa PCUT1c","IDb 하기")); r.onNodeWithText("병렬 실행").performClick(); done(); assertEquals(2,posts(n).count{"[Independent part]" in it}); assertFalse(work().pieces[0].ok); assertTrue(work().pieces[1].ok) }
  fun posts(n:Int)=posts().drop(n); fun on(){ ui{ vm.updateSettings{ it.copy(parallel=true,parallelLimit=3,budgetLock=false,primaryModel="openai/gpt-4o-mini") } } }
  /** 명령을 실행하는 조각은 끊겨도 같은 명령을 두 번 실행하지 않는다 */
  @Test fun shell(){ begin(3); autoOn(); ui{ vm.updateSettings{ it.copy(parallelPlan=false) } }; clear(); start("둘 "+plan("IDa PCUT1d WCMD{{echo a1 >> ../auto.txt|||echo a2 >> ../auto.txt}}","IDb WCMD{{echo b1 >> ../auto.txt}}")); flow{ !vm.busy }; quiet(); show(); assertEquals(listOf("a1","a2","b1"),f().lines().sorted()); assertTrue(work().pieces.all{it.ok}) }
  fun call(port:Int):ModelCall{ val p=RH.getField<ParallelWork>(vm,"parallel"); val c=RH.getField<ParallelTools>(p,"tools").call; return ModelCall(OpenRouterClient("http://127.0.0.1:$port/api/v1/"),RH.getField(c,"config"),RH.getField(c,"catalog"),RH.getField(c,"files"),RH.getField(c,"tokens"),RH.getField(c,"spending")) }
  fun req(sec:Int,retries:Int)=ModelCall.Request("openai/gpt-4o-mini","sys",listOf(ChatMessage(role=Role.USER,content="hi")),vm.settings,SpendPlanner.Plan.Send(null,false),sec,retries=retries)
  /** 서버에 닿지 못하면 제한 시간까지 기다리고, 돌아오면 이어진다. 닿지 못한 요청은 세지 않는다 */
  @Test fun offline(){ val web=MockWebServer(); web.start(); val port=web.port; web.shutdown(); val c=call(port); var got:ChatMessage?=null; var sends=0
    ui{ CoroutineScope(Dispatchers.Main).launch{ got=c.run("x",req(600,5),{sends++},{}) } }
    fun roll(ms:Long){ repeat((ms/250).toInt()){ org.robolectric.shadows.ShadowLooper.idleMainLooper(250,TimeUnit.MILLISECONDS); Thread.sleep(6) } }
    roll(150_000); assertNull(got); assertTrue(c.reconnecting in 0..1); val back=MockWebServer(); back.enqueue(MockResponse().setHeader("Content-Type","text/event-stream").setBody("data: {\"id\":\"g\",\"model\":\"openai/gpt-4o-mini\",\"choices\":[{\"delta\":{\"content\":\"돌아옴\"}}]}\n\ndata: {\"id\":\"g\",\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: {\"id\":\"g\",\"choices\":[],\"usage\":{\"cost\":0.01,\"prompt_tokens\":10,\"completion_tokens\":5}}\n\ndata: [DONE]\n\n")); back.start(port); roll(35_000); assertEquals("돌아옴",got?.content); assertNull(got!!.error); assertEquals(1,sends); assertEquals(0,c.reconnecting); assertEquals(1,back.requestCount); back.shutdown()
    // 끝내 닿지 못하면 시간이 아니라 연결을 이유로 알린다
    got=null; sends=0; ui{ CoroutineScope(Dispatchers.Main).launch{ got=c.run("y",req(60,5),{sends++},{}) } }; roll(62_000); println("OFFLINE ${got?.error}"); assertNotNull(got); assertFalse("제한 시간" in got!!.error!!); assertEquals(1,sends); assertEquals(0,c.reconnecting)
    // 다시 보내지 않는 요청은 바로 실패하고, 중단하면 기다림도 끝난다
    got=null; ui{ CoroutineScope(Dispatchers.Main).launch{ got=c.run("z",req(60,0),{},{}) } }; roll(1000); assertNotNull(got!!.error)
    var j:Job?=null; ui{ j=CoroutineScope(Dispatchers.Main).launch{ c.run("w",req(600,5),{},{}){ got=it } } }; roll(3000); ui{ j!!.cancel() }; roll(500); assertTrue(j!!.isCompleted); assertEquals(0,c.reconnecting); assertEquals(ChatMessage.STOPPED,got!!.error) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Fix55Cve:SecBase() { override val user="nui27"
  @Test fun stop(){ ready(); val web=MockWebServer(); var slow=true; val hits=java.util.concurrent.atomic.AtomicInteger()
    web.dispatcher=object:Dispatcher(){ override fun dispatch(q:RecordedRequest):MockResponse{ hits.incrementAndGet(); val m=if("querybatch" in q.path!!) MockResponse().setBody("""{"results":[{"vulns":[{"id":"G"}]}]}""") else MockResponse().setBody("""{"vulns":[{"id":"CVE-2024-1","summary":"s"}]}"""); return if(slow) m.setHeadersDelay(20,TimeUnit.SECONDS) else m } }; web.start()
    val c=CveState(MainScope(),OsvClient(web.url("/").toString())); RH.setField(vm,"cve",c); ui{ c.input="jinja2==3.1.2"; vm.screen=Screen.CVE }; r.waitForIdle(); r.onNodeWithText("조회").performClick(); wait{ hits.get()==1 }; assertTrue(c.scanning); shot("C1scan"); r.onNodeWithText("지우기").assertDoesNotExist()
    r.onNodeWithText("중단").performScrollTo().performClick(); r.waitForIdle(); assertFalse(c.scanning); assertEquals("jinja2==3.1.2",c.input); assertNull(c.error); val http=RH.getField<okhttp3.OkHttpClient>(RH.getField(c,"client"),"http"); wait{ http.dispatcher.runningCallsCount()==0 }
    slow=false; r.onNodeWithText("조회").performClick(); wait{ c.findings!=null }; assertEquals(1,c.findings!!.size); assertFalse(c.scanning); repeat(20){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(20) }; assertNull(c.error); assertEquals(1,c.findings!!.size); r.onNodeWithText("지우기").performScrollTo().performClick(); assertNull(c.findings); runCatching{ web.shutdown() } }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Fix55Key:FixBase() { override val user="nui4"
  /** 키를 바꾸는 중에 중단해도 서버에 쓰지 않는 키가 남지 않는다 */
  @Test fun litter(){ ready(); register(); for(d in listOf(60,100,140,180,220,260,320)) { never(true); calm(); go("echo a"); calm(); testAuth.pass=false; never(false); calm(); testAuth.pass=true; ui{ vm.lock.screenOff(); vm.lock.lock() }; ui{ vm.alert=null; ssh("sleep 0.6",false) }; val until=System.nanoTime()+d*1_000_000L; while(System.nanoTime()<until){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(5) }; ui{ vm.stop() }; calm(); Thread.sleep(700); println("STOP $d ${state()}"); go("echo again$d"); calm(); assertTrue(state()+last(),"again$d" in last()); assertEquals("$d ${state()}","1",auth(user)) } }
}
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34])
class Fix55Save {
  @Test fun rest(){ val app=RuntimeEnvironment.getApplication(); val dir=java.io.File(app.filesDir,"sessions"); val st=SessionStore(app); val big=ChatMessage(role=Role.ASSISTANT,content="가".repeat(6_000_000)); val s=ChatSession(title="t0",messages=listOf(big))
    fun title(id:String)=java.io.File(dir,"$id.json").takeIf{it.exists()}?.let{ Backup.decodeSession(it.readText())?.title }
    fun until(c:()->Boolean){ val e=System.currentTimeMillis()+15000; while(!c()&&System.currentTimeMillis()<e) Thread.sleep(20); assertTrue(c()) }
    var writes=0; var stamp=0L; val f=java.io.File(dir,"${s.id}.json"); val end=System.currentTimeMillis()+8000; var i=0; while(System.currentTimeMillis()<end){ if(i%5==0) st.save(s.copy(title="t${i/5}")); i++; Thread.sleep(20); if(f.lastModified()!=stamp){ stamp=f.lastModified(); writes++ } }
    println("WRITES $writes / ${i/5}"); assertTrue(writes in 2..14); val last="t${(i-1)/5}"; until{ title(s.id)==last }
    st.save(s.copy(title="u")); st.save(s.copy(title="v")); Thread.sleep(400); st.save(s.copy(title="w")); val t=System.nanoTime(); st.flush(); until{ title(s.id)=="w" }; println("FLUSH ${(System.nanoTime()-t)/1000000} ms")
    st.save(s.copy(title="y")); st.save(s.copy(title="z")); st.delete(s.id); Thread.sleep(4000); assertNull(title(s.id)); val again=SessionStore(app); st.save(ChatSession(title="small")); until{ kotlinx.coroutines.runBlocking{ again.loadAll() }.any{it.title=="small"} } }
}
class Fix55Tokens { @Test fun cache(){ TokenCounter.install(Bpe(java.io.File("src/main/assets/o200k_base.bin").readBytes())); val r=java.util.Random(1); fun txt()=buildString{ repeat(900){ append(Integer.toHexString(r.nextInt())); append(' ') } }
    val all=List(1500){ txt() }; val first=all.map(::estimateTokens); val t=System.nanoTime(); assertEquals(first,all.map(::estimateTokens)); val ms=(System.nanoTime()-t)/1e6; println("SECOND $ms chars=${all.sumOf{it.length}} held=${RH.getField<Int>(TokenCounter,"cachedChars")}")
    repeat(3){ (0 until 9000).forEach{ estimateTokens("작은 글 $it") } }; val map=RH.getField<Map<String,Int>>(TokenCounter,"cache"); val held=RH.getField<Int>(TokenCounter,"cachedChars"); assertEquals(map.keys.sumOf{it.length},held); assertTrue(map.size<=8192 && held<=16_000_000); val huge="가 ".repeat(8_500_000); estimateTokens(huge); assertEquals(1,map.size); estimateTokens("다음"); assertEquals(map.keys.sumOf{it.length},RH.getField<Int>(TokenCounter,"cachedChars")); assertTrue(ms<500); TokenCounter.install(null) } }
