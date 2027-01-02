package com.nodus.app
import com.google.gson.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.*
import androidx.compose.ui.test.*
import java.net.InetAddress
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

private fun chunk(d:String,fin:String?=null,extra:String="")="{\"id\":\"c1\",\"model\":\"m\",\"choices\":[{\"delta\":$d${if(fin!=null) ",\"finish_reason\":\"$fin\"" else ""}}]$extra}"
private fun sse(vararg d:String)=MockResponse().setHeader("Content-Type","text/event-stream").setBody(d.joinToString(""){ "data: $it\n\n" }+"data: [DONE]\n\n")
private const val USAGE="{\"id\":\"c1\",\"choices\":[],\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":7}}"

class Fix59Unit {
  val server=MockWebServer(); @Before fun up(){ server.start(java.net.InetAddress.getByName("127.0.0.1"),0) }; @After fun down()=server.shutdown()
  fun ep(url:String=server.url("/v1").toString(),key:String="",free:Boolean=true)=Endpoint("pc",url,key,free)
  fun body(vararg m:Pair<String,String>,f:JsonObject.()->Unit={})=JsonObject().apply{ addProperty("model","@pc/qwen3:8b"); add("messages",JsonArray().apply{ m.forEach{ (r,c)-> add(JsonObject().apply{ addProperty("role",r); addProperty("content",c) }) } }); f() }
  fun run(c:DirectClient,e:Endpoint,b:JsonObject=body("user" to "q"))=runBlocking{ c.stream(Registered(e),"",  "@pc/qwen3:8b",DirectRequest.from(Registered(e),b)).toList() }
  fun sent()=JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
  fun text(l:List<StreamEvent>)=l.filterIsInstance<StreamEvent.Text>().joinToString(""){ it.delta }
  fun thought(l:List<StreamEvent>)=l.filterIsInstance<StreamEvent.Reasoning>().joinToString(""){ it.delta }

  @Test fun addresses(){ fun n(s:String)=EndpointRules.normalize(s)
    assertEquals("http://192.168.0.2:11434/v1",n("192.168.0.2:11434")); assertEquals("http://localhost:1234/v1",n(" localhost:1234/ ")); assertEquals("https://example.com/v1",n("example.com")); assertEquals("http://pc.local:8000/v1",n("pc.local:8000"))
    assertEquals("https://api.groq.com/openai/v1",n("https://api.groq.com/openai/v1/chat/completions")); assertEquals("https://generativelanguage.googleapis.com/v1beta/openai",n("https://generativelanguage.googleapis.com/v1beta/openai/")); assertEquals("https://a.b/v1",n("HTTPS://A.b/v1/models"))
    assertEquals("http://100.100.1.2:8000/v1",n("100.100.1.2:8000")); assertEquals("https://8.8.8.8/v1",n("8.8.8.8")); assertEquals("http://[fd7a:115c:a1e0::1]:11434/v1",n("http://[fd7a:115c:a1e0::1]:11434"))
    for(bad in listOf("","  ","ftp://a.b","file:///etc/passwd","https://u:p@a.b/v1","https://a.b/v1?key=1","a b.com","http://","https://a.b:99999","javascript:alert(1)")) assertNull(bad,n(bad)) 
    for(p in EndpointPreset.entries.filter{ it.url.isNotEmpty() }){ assertEquals(p.url,n(p.url)); assertNull(EndpointRules.nameProblem(p.slug,emptyList())) } }
  @Test fun privacy(){ fun p(s:String)=EndpointRules.isPrivate(InetAddress.getByName(s))
    for(a in listOf("127.0.0.1","10.1.2.3","172.16.0.1","172.31.9.9","192.168.1.1","100.64.0.1","100.127.255.255","169.254.1.1","::1","fd7a:115c:a1e0::1","fe80::1","::ffff:192.168.0.1")) assertTrue(a,p(a))
    for(a in listOf("8.8.8.8","172.32.0.1","172.15.0.1","100.63.0.1","100.128.0.1","1.1.1.1","2001:4860:4860::8888","::ffff:8.8.8.8","192.169.0.1")) assertFalse(a,p(a)) }
  @Test fun names(){ val l=listOf(Endpoint("a","https://x/v1",models=listOf(EndpointModel("m1",8192))),Endpoint("ab","https://y/v1",free=true))
    assertEquals("a",l.of("@a/m1")!!.name); assertEquals("ab",l.of("@ab/org/m:tag")!!.name); assertEquals("org/m:tag",l.of("@ab/org/m:tag")!!.modelId("@ab/org/m:tag")); for(x in listOf("a/m1","@b/m","@a","@a/","@A/m1","")) assertNull(x,l.of(x))
    assertEquals(8192,l.info("@a/m1")!!.contextLength); assertNull(l.info("@a/m1")!!.rate(0)); assertTrue(l.info("@ab/new")!!.isFree); assertNull(l.info("@zz/m"))
    assertFalse(sameModel("@a/q:8b","@a/q:30b")); assertTrue(sameModel("@a/q:8b","@a/q:8b")); assertFalse(sameModel("a/q","@a/q"))
    for(x in listOf("","a b","한글","a/b","@a","-a","a".repeat(25))) assertNotNull(x,EndpointRules.nameProblem(x,emptyList())); assertNotNull(EndpointRules.nameProblem("PC",listOf("pc"))) }
  @Test fun lists(){ val g=parseEndpointModels("""{"object":"list","data":[{"id":"models/gemini-3-pro"},{"id":"models/text-embedding-004"},{"id":"whisper-large-v3"},{"id":"Qwen/Qwen3-8B","providers":[{"context_length":1000},{"context_length":32000}],"architecture":{"input_modalities":["text"],"output_modalities":["text"]}},{"id":"nomic-embed-text:latest"},{"id":"img","architecture":{"output_modalities":["image"]}},{"id":"llama","context_window":131072,"created":5},{"x":1},{"id":""},7,{"id":"llama"}]}""")!!
    assertEquals(listOf("gemini-3-pro","Qwen/Qwen3-8B","llama"),g.map{ it.id }); assertEquals(listOf(0,32000,131072),g.map{ it.context }); assertEquals(listOf(true,false,true),g.map{ it.vision })
    assertEquals(1,parseEndpointModels("""[{"id":"a"}]""")!!.size); assertNull(parseEndpointModels("<html>")); assertNull(parseEndpointModels("{}")); assertNull(parseEndpointModels("")); assertEquals(0,parseEndpointModels("""{"data":[]}""")!!.size)
    for(ok in listOf("gemma3:27b","deepseek-r1:8b","meta/llama-3.3-70b-instruct","qwen2.5-coder","gpt-oss-120b","phi-4","mistralai/codestral","kimi-k2","claude-e5x")) assertTrue(ok,EndpointRules.isChat(ok)); for(no in listOf("bge-m3","mxbai-embed-large","nvidia/nv-embedqa-e5-v5","snowflake-arctic-embed2","distil-whisper-large-v3-en","jina-reranker-v2","gemini-embedding-001","imagen-4.0-generate","veo-3")) assertFalse(no,EndpointRules.isChat(no)) }
  /** 태그가 어디에서 잘려 와도 같은 결과가 나온다 */
  @Test fun think(){ fun go(parts:List<String>):Pair<String,String>{ val t=ThinkTags(); val e=parts.flatMap(t::split)+listOfNotNull(t.rest()); return thought(e) to text(e) }
    for((s,want) in listOf("<think>\nab<c</thin k\n</think>\n\nAnswer </think> <think>x" to ("\nab<c</thin k\n" to "Answer </think> <think>x"), "plain <think>no" to ("" to "plain <think>no"), "  <think>a</think>b" to ("a" to "b"), "<thin" to ("" to "<thin"), "<think>never ends</th" to ("never ends</th" to ""), "<b>x" to ("" to "<b>x"), "" to ("" to ""))) {
      assertEquals(want,go(listOf(s))); assertEquals(want,go(s.map{ it.toString() })); for(i in 0..s.length) for(j in i..s.length step 3) assertEquals("$i $j $s",want,go(listOf(s.take(i),s.substring(i,j),s.substring(j)))) } }
  @Test fun shape(){ server.enqueue(sse(chunk("{\"reasoning_content\":\"생각\"}"),chunk("{\"content\":\"답\"}"),chunk("{}","stop"),USAGE)); val e=ep(key="K1")
    val b=body("system" to "sys","user" to "a","user" to "b","assistant" to " ","assistant" to "c"){ addProperty("temperature",.7); addProperty("max_tokens",100); add("reasoning",JsonParser.parseString("{\"effort\":\"high\"}")); addProperty("session_id","s"); add("provider",JsonObject()); add("cache_control",JsonObject()); add("tools",JsonArray())
      getAsJsonArray("messages").add(JsonParser.parseString("""{"role":"user","content":[{"type":"text","text":"x"},{"type":"text","text":"y"}]}""")); getAsJsonArray("messages").add(JsonParser.parseString("""{"role":"user","content":[{"type":"image_url","image_url":{"url":"data:image/png;base64,AA=="}}]}""")) }
    val l=run(DirectClient(),e,b); assertEquals("생각" to "답",thought(l) to text(l)); assertEquals("@pc/qwen3:8b",l.filterIsInstance<StreamEvent.Meta>().single().model); assertEquals(11,l.filterIsInstance<StreamEvent.Usage>().single().promptTokens)
    val q=server.takeRequest(); assertEquals("/v1/chat/completions",q.path); assertEquals("Bearer K1",q.getHeader("Authorization")); val j=JsonParser.parseString(q.body.readUtf8()).asJsonObject; println(j)
    assertEquals(setOf("model","messages","stream","stream_options","temperature","max_tokens","reasoning_effort"),j.keySet()); assertEquals("qwen3:8b",j["model"].asString); assertEquals(listOf("system:\"sys\"","user:\"a\\n\\nb\"","assistant:\"c\"","user:\"x\\n\\ny\""),j.getAsJsonArray("messages").take(4).map{ it.asJsonObject.let{ m-> m["role"].asString+":"+m["content"] } }); assertTrue(j.getAsJsonArray("messages")[4].asJsonObject["content"].isJsonArray) }
  /** 서버가 거부한 항목만 빼서 다시 보내고, 다음부터는 처음부터 뺀다. */
  @Test fun refused(){ fun no(m:String,c:Int=400):MockResponse { return MockResponse().setResponseCode(c).setBody("{\"error\":{\"message\":\"" + m + "\"}}") }; val c=DirectClient(); val ok=arrayOf(chunk("{\"content\":\"답\"}"),chunk("{}","stop"))
    val b=body("user" to "a"){ addProperty("temperature",.1); addProperty("max_tokens",9); add("reasoning",JsonParser.parseString("{\"effort\":\"none\"}")) }
    server.enqueue(no("\\\"qwen3:8b\\\" does not support thinking")); server.enqueue(no("Extra inputs are not permitted: stream_options",422)); server.enqueue(no("Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead.")); server.enqueue(sse(*ok))
    assertEquals("답",text(run(c,ep(),b))); val s=List(4){ sent() }; assertFalse(s[1].has("reasoning_effort")); assertTrue(s[1].has("stream_options")); assertFalse(s[2].has("stream_options")); assertEquals(9,s[3]["max_completion_tokens"].asInt); assertFalse(s[3].has("max_tokens")); assertTrue(s[3].has("temperature"))
    server.enqueue(sse(*ok)); run(c,ep(),b); val n=sent(); assertEquals(s[3],n)
    b.add("reasoning",JsonParser.parseString("{\"effort\":\"high\"}")); server.enqueue(sse(*ok)); run(c,ep(),b); assertEquals("거부한 강도만 뺀다","high",sent()["reasoning_effort"].asString)
    // 같은 이유로 계속 거부하면 멈춘다. 길이 초과는 다시 보내지 않는다.
    val n0=server.requestCount; server.enqueue(no("max_tokens is too large: 9. This model's maximum context length is 4")); assertThrows(ApiException::class.java){ run(DirectClient(),ep(),b) }; assertEquals(n0+1,server.requestCount) }
  @Test fun errors(){ server.enqueue(MockResponse().setResponseCode(429).setBody("""[{"error":{"code":429,"message":"You exceeded your current quota","details":[{"@type":"x","violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier"}]}]}}]""")); val e=assertThrows(ApiException::class.java){ run(DirectClient(),ep()) }; assertEquals(429,e.code); println(e.message); assertTrue("quota" in e.message!! && "PerDay" in e.message!!)
    server.enqueue(MockResponse().setResponseCode(500).setBody("[]")); assertEquals(500,assertThrows(ApiException::class.java){ run(DirectClient(),ep()) }.code)
    server.enqueue(MockResponse().setBody("<html>login</html>")); assertThrows(java.io.IOException::class.java){ run(DirectClient(),ep()) }
    server.enqueue(MockResponse().setHeader("Content-Type","text/event-stream").setBody("data: ${chunk("{\"content\":\"반\"}")}\n\n")); assertThrows(java.io.IOException::class.java){ run(DirectClient(),ep()) } }
  /** http는 인터넷 주소로 보내지 않고, 다른 주소로 넘어가지도 않는다. */
  @Test fun exposed(){ for(u in listOf("http://8.8.8.8/v1","http://[2001:4860:4860::8888]/v1")){ val e=assertThrows(ApiException::class.java){ run(DirectClient(),ep(u,"KEY")) }; assertTrue(e.message!!,"http" in e.message!!) }
    val other=MockWebServer(); other.start(); server.enqueue(MockResponse().setResponseCode(302).setHeader("Location",other.url("/x"))); assertEquals(302,assertThrows(ApiException::class.java){ run(DirectClient(),ep(key="KEY")) }.code); assertEquals(0,other.requestCount); other.shutdown()
    server.enqueue(sse(chunk("{\"content\":\"답\"}"),chunk("{}","stop"))); assertEquals("이름으로 찾은 사설 주소",  "답",text(run(DirectClient(),ep("http://localhost:${server.port}/v1")))) }
  /** 지운 서버의 모델은 OpenRouter로 나가지 않는다. */
  @Test fun gone(){ val c=OpenRouterClient(server.url("/api/v1/").toString()); for(b in listOf("""{"model":"@pc/a"}""","""{"models":["openai/x","@pc/a"]}""")) assertThrows(ApiException::class.java){ runBlocking{ c.stream("K",JsonParser.parseString(b).asJsonObject).toList() } }; assertEquals(0,server.requestCount) }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Fix59Ui:PlanBase() {
  val server=MockWebServer(); val got=java.util.Collections.synchronizedList(mutableListOf<Pair<String,String>>()); @Volatile var chat:()->MockResponse={ sse(chunk("{\"content\":\"<think>음</think>로컬 답\"}"),chunk("{}","stop"),USAGE) }; @Volatile var list=MockResponse().setBody("""{"data":[{"id":"qwen3:8b"},{"id":"gemma3:4b"},{"id":"nomic-embed-text"}]}""")
  @Before fun up(){ ui{ vm.updateSettings{ it.copy(webSearch="OFF",budgetLock=false,fallbackModel="") } }; ui{ vm.settings.endpoints.forEach{ e-> println("LEFT "+e.name); vm.endpoints.remove(e.name) } }; server.dispatcher=object:Dispatcher(){ override fun dispatch(q:RecordedRequest):MockResponse{ got+=(q.path!! to q.body.readUtf8()); return if(q.path=="/v1/models") list.clone() else if(q.path=="/v1/chat/completions") chat() else MockResponse().setResponseCode(404) } }; server.start(InetAddress.getByName("127.0.0.1"),0) }; @After fun down()=server.shutdown()
  fun open(){ ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle() }
  fun field(l:String)=r.onNode(hasSetTextAction() and hasText(l,substring=true))
  fun chats()=got.filter{ it.first=="/v1/chat/completions" }
  fun add(name:String="pc",free:Boolean=true){ var done=false; ui{ vm.endpoints.save(null,name,"127.0.0.1:${server.port}","",free,""){ done=true } }; wait{ done } }
  /** 화면에서 등록하고, 주력 모델로 골라 대화한다. */
  @Test fun flow(){ ready(); open(); r.onNodeWithText("서버 추가").performScrollTo().performClick(); r.waitForIdle(); shot("E1form"); r.onNodeWithText("내 PC (Ollama)").performScrollTo().performClick(); r.waitForIdle(); shot("E2ollama"); field("192.168.0.2:11434").performTextReplacement("127.0.0.1:1"); r.onNodeWithText("연결 확인 후 저장").performScrollTo().performClick(); wait{ vm.endpoints.error!=null }; println("DOWN ${vm.endpoints.error}"); assertTrue("같은 Wi-Fi" in vm.endpoints.error!!); assertTrue(vm.settings.endpoints.isEmpty()); shot("E3down")
    field("127.0.0.1:1").performTextReplacement("127.0.0.1:${server.port}"); r.onNodeWithText("연결 확인 후 저장").performScrollTo().performClick(); wait{ vm.settings.endpoints.size==1 }; r.waitForIdle(); shot("E4card"); val e=vm.settings.endpoints[0]; assertEquals(listOf("ollama","http://127.0.0.1:${server.port}/v1",true),listOf(e.name,e.url,e.free)); assertEquals(listOf("qwen3:8b","gemma3:4b"),e.models.map{ it.id })
    r.onNodeWithText("주력 모델 고르기").performScrollTo().performClick(); r.waitForIdle(); shot("E5pick"); r.onNodeWithText("@ollama/qwen3:8b").performClick(); r.waitForIdle(); assertEquals("@ollama/qwen3:8b",vm.settings.primaryModel); shot("E6set"); ui{ vm.screen=Screen.CHAT }; r.waitForIdle()
    val n=posts().size; val spent=vm.usage.total; send("안녕"); wait{ !vm.busy && vm.current.messages.size>=2 }; val m=vm.current.messages.last(); println("MSG $m"); assertEquals("로컬 답",m.content); assertEquals("음",m.reasoning); assertNull(m.error); assertEquals("@ollama/qwen3:8b",m.model); assertEquals(11,m.promptTokens); assertEquals(spent,vm.usage.total,0.0); assertEquals("OpenRouter로는 아무것도 가지 않는다",n,posts().size); assertEquals(1,chats().size); shot("E7chat")
    // 저장된 값은 암호화된 곳에만 있다
    val plain=r.activity.getSharedPreferences("nodus",0).getString("settings","")!!; assertFalse("127.0.0.1" in plain); assertEquals(vm.settings.endpoints,com.nodus.app.data.PrefsStore(r.activity).settings.endpoints)
    // 직접 적은 이름
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick(); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("@ollama/other:1b"); r.waitForIdle(); r.onNodeWithText("'@ollama/other:1b' 직접 사용").performClick(); r.waitForIdle(); assertEquals("@ollama/other:1b",vm.settings.primaryModel)
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick(); r.onAllNodes(hasSetTextAction() and hasAnyAncestor(isPopup())).onFirst().performTextReplacement("@nope/x"); r.waitForIdle(); r.onNodeWithText("직접 사용",substring=true).assertDoesNotExist() }
  /** 등록을 지우면 어디로도 보내지 않고, 고칠 때 다른 서버로 바꾸면 키를 보내지 않는다. */
  @Test fun removed(){ ready(); add(); ui{ vm.selectModel("@pc/qwen3:8b") }; ui{ vm.endpoints.remove("pc") }; val n=posts().size; send("비밀 내용"); wait{ vm.alert!=null }; println(vm.alert!!.message); assertTrue("AI 서버" in vm.alert!!.message); assertEquals(n,posts().size); assertEquals(0,chats().size); ui{ vm.alert=null }
    assertEquals("등록을 지운 AI 서버의 모델 · 설정에서 변경",vm.parallelProblem("@pc/qwen3:8b")); open(); r.onNodeWithText("등록을 지운 AI 서버의 모델입니다.",substring=true).performScrollTo().assertExists()
    // 예비 모델이 지운 서버의 것이면 쓰지 않는다
    ui{ vm.updateSettings{ it.copy(primaryModel="openai/gpt-4o-mini",fallbackModel="@pc/qwen3:8b",autoFallback=true) } }; assertEquals(emptyList<String>(),vm.fallbacks)
    var ok=false; ui{ vm.endpoints.save(null,"k","127.0.0.1:${server.port}","SECRET",true,""){ ok=true } }; wait{ ok }; assertEquals("SECRET",vm.settings.endpoints[0].key); ok=false; ui{ vm.endpoints.save("k","","127.0.0.1:${server.port}/v1","",true,"extra"){ ok=true } }; wait{ ok }; vm.settings.endpoints[0].let{ assertEquals("SECRET",it.key); assertEquals(listOf("extra"),it.typed) }
    ok=false; ui{ vm.endpoints.save("k","","localhost:${server.port}","",true,""){ ok=true } }; wait{ ok }; assertEquals("",vm.settings.endpoints[0].key); assertEquals(1,vm.settings.endpoints.size) }
  /** 목록을 주지 않는 서버, 틀린 키, 요금을 모르는 곳의 한도 */
  @Test fun edges(){ ready(); list=MockResponse().setResponseCode(404).setBody("nope"); ui{ vm.endpoints.save(null,"x","127.0.0.1:${server.port}","",false,""){} }; wait{ vm.endpoints.error!=null && !vm.endpoints.checking }; println(vm.endpoints.error); assertTrue("직접 적어" in vm.endpoints.error!!)
    var ok=false; ui{ vm.endpoints.save(null,"x","127.0.0.1:${server.port}","",false,"m1, m2\n@x/m3"){ ok=true } }; wait{ ok }; assertEquals(listOf("@x/m1","@x/m2","@x/m3"),vm.catalog.filter{ it.id.startsWith("@") }.map{ it.id })
    for(bad in listOf(401 to "{}",400 to """[{"error":{"code":400,"message":"API key not valid. Please pass a valid API key."}}]""")){ list=MockResponse().setResponseCode(bad.first).setBody(bad.second); ui{ vm.endpoints.save(null,"y","127.0.0.1:${server.port}","BAD",false,"m"){ fail() } }; wait{ vm.endpoints.error!=null && !vm.endpoints.checking }; println(vm.endpoints.error); assertTrue("유효하지 않은 키" in vm.endpoints.error!!); assertEquals(1,vm.settings.endpoints.size) }
    ui{ vm.updateSettings{ it.copy(primaryModel="@x/m1",budgetLock=true,dailyLimit=5.0,totalLimit=0.0) } }; send("q"); wait{ vm.alert!=null }; println(vm.alert!!.message); assertTrue("요금 없음" in vm.alert!!.message); assertEquals(0,chats().size); ui{ vm.alert=null }; ui{ vm.endpoints.setFree("x",true) }; send("q"); wait{ !vm.busy && vm.current.messages.size>=2 }; assertEquals("로컬 답",vm.current.messages.last().content)
    chat={ MockResponse().setResponseCode(404).setBody("""{"error":{"message":"model 'm1' not found"}}""") }; ui{ vm.newChat() }; send("q2"); wait{ !vm.busy && vm.current.messages.size>=2 }; println(vm.current.messages.last().error); assertTrue("@x" in vm.current.messages.last().error!!)
    ui{ vm.updateSettings{ it.copy(webSearch="ALWAYS") } }; ui{ vm.newChat() }; send("q3"); wait{ vm.alert!=null }; assertTrue("웹 검색" in vm.alert!!.message) ; ui{ vm.alert=null }; assertFalse(vm.reachesWeb("@x/m1")) }
  /** 병렬 작업의 Planner, Worker, 합치기가 모두 등록한 서버로만 간다. OpenRouter 키가 없어도 된다. */
  @Test fun parallel(){ ready(); var ok=false; ui{ vm.endpoints.save(null,"mock","127.0.0.1:${com.nodus.app.net.mockPort}/api/v1","EPKEY",true,""){ ok=true } }; wait{ ok }; val id="@mock/openai/gpt-4o-mini"; assertNotNull(vm.catalog.find(id)); ui{ vm.removeApiKey() }; ui{ vm.updateSettings{ it.copy(parallel=true,parallelPlan=true,parallelAll=true,budgetLock=false,primaryModel=id) } }; assertFalse(vm.keyMissing); assertNull(vm.parallelProblem(id)); assertNotNull(vm.parallelProblem("openai/gpt-4o"))
    val n=posts().size; go59(); val w=work(); println("PIECES "+w.pieces.map{ it.model+"|"+it.answer.content.take(40)+"|"+it.answer.error }); assertTrue(w.merged); assertTrue(w.pieces.size>=2 && w.pieces.all{ it.answer.error==null && it.model==id }); val p=posts().drop(n); assertTrue(p.size>=4); for(b in p.map{ JsonParser.parseString(it.drop(5)).asJsonObject }){ assertEquals("openai/gpt-4o-mini",b["model"].asString); assertFalse(b.has("provider")||b.has("tools")||b.has("reasoning")||b.has("models")||b.has("session_id")) } }
  fun go59(){ begin2("KEYz9 "+first("k",task("IDa"),task("IDb")),"시작"); fin() }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Fix59List:UiBase() {
  /** OpenRouter 목록을 받지 못했을 때 등록한 서버가 있어도 OpenRouter 모델을 없는 모델이라고 하지 않는다. */
  @Test fun unlisted(){ ready(); r.runOnUiThread{ vm.updateSettings{ it.copy(endpoints=listOf(Endpoint("pc","http://127.0.0.1:9/v1",free=true,typed=listOf("m")))) }; val f=ChatViewModel::class.java.getDeclaredField("models").apply{ isAccessible=true }.get(vm); f.javaClass.getDeclaredMethod("setModels",List::class.java).apply{ isAccessible=true }.invoke(f,emptyList<ModelInfo>()) }; r.waitForIdle()
    assertEquals(listOf("@pc/m"),vm.catalog.map{ it.id }); assertFalse(vm.openRouterListed); assertNull(vm.escalationProblem("openai/gpt-4o-mini")); assertNull(vm.parallelProblem("openai/gpt-4o-mini")); assertNull(vm.parallelProblem("@pc/m")); r.runOnUiThread{ vm.updateSettings{ it.copy(endpoints=emptyList()) } } }
}
