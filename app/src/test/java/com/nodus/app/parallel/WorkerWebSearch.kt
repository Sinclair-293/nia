package com.nodus.app
import androidx.compose.ui.test.*
import com.google.gson.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.ChatRequest
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

class WebUnit {
  fun body(budget:Double?,pages:Int?,mode:SearchMode=SearchMode.OFF)=ChatRequest.build(AppSettings(webSearch=mode.name),"a/b",emptyList(),"s",listOf(ChatMessage(content="q")),10,searchTool=true,pageTokens=pages,budget=budget)
  fun types(o:JsonObject)=o["tools"].asJsonArray.map{ it.asJsonObject["type"].asString.substringAfter(':') }
  @Test fun request(){ val b=body(1.0,20000); assertEquals("a/b",b["model"].asString); assertEquals(listOf("web_search","web_fetch"),types(b)); val f=b["tools"].asJsonArray[1].asJsonObject["parameters"].asJsonObject; assertEquals("exa",f["engine"].asString); assertEquals(4,f["max_uses"].asInt); assertEquals(20000,f["max_content_tokens"].asInt)
    val stop=b["stop_server_tools_when"].asJsonArray.map{it.asJsonObject}; assertEquals(6,stop[0]["step_count"].asInt); assertEquals(0.5,stop[1]["max_cost_in_dollars"].asDouble,1e-9)
    val z=body(0.0,20000); assertEquals(listOf("web_fetch"),types(z)); assertEquals("openrouter",z["tools"].asJsonArray[0].asJsonObject["parameters"].asJsonObject["engine"].asString); assertEquals(1,z["stop_server_tools_when"].asJsonArray.size())
    val chat=body(null,null,SearchMode.AUTO); assertEquals(listOf("web_search"),types(chat)); assertEquals(4,chat["stop_server_tools_when"].asJsonArray[0].asJsonObject["step_count"].asInt); assertFalse("0원이면 채팅도 검색하지 않는다",body(0.0,null,SearchMode.AUTO).has("tools")); assertEquals(1,body(0.02,null,SearchMode.AUTO)["tools"].asJsonArray[0].asJsonObject["parameters"].asJsonObject["max_uses"].asInt) }
  @Test fun size(){ assertEquals(20000,WebSearch.pageTokens(null)); assertEquals(20000,WebSearch.pageTokens(0)); assertEquals(4096,WebSearch.pageTokens(32768)); assertEquals(1000,WebSearch.pageTokens(4000)); assertEquals(20000,WebSearch.pageTokens(1000000)); assertTrue("search the web and read" in WebSearch.workerRule(true)); assertFalse("search the web" in WebSearch.workerRule(false)) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class WebA:ArtBase() { override val user="nui23"
  fun json(l:String)=JsonParser.parseString(l.drop(5)).asJsonObject
  fun sys(l:String)=json(l)["messages"].asJsonArray[0].asJsonObject["content"].asString
  fun tools(l:String)=json(l)["tools"]?.asJsonArray?.map{ it.asJsonObject["type"].asString.substringAfter(':') }.orEmpty()
  /** 명령을 실행하는 Worker: 명령마다 도구를 주고, 재검증·Planner·합치기에는 주지 않는다 */
  @Test fun shell(){ all(); ui{ vm.serverMap.clear() }; ui{ vm.updateSettings{ it.copy(webSearch="ALWAYS",parallelRetest=true) } }; val n=posts().size
    go("KEYw1 "+first("k",task("IDa WCMD{{seq 7001 7004}} WF{{참 RT<<seq 7000 7003>> RV<<CONFIRMED::7001 7002>>##7002}}"))+step(1)+step(2,done=true,met=true,ev="1")); fin()
    val w=wk(n); val (re,own)=w.partition{ "Re-check" in it || "re-check" in sys(it) || tools(it).isEmpty() }; println("WEBA own=${own.size} re=${re.size} pieces=${work().pieces.map{it.retest to it.answer.error}}"); assertTrue(own.size>=2); assertTrue(re.isNotEmpty())
    own.forEach{ assertEquals(listOf("web_search","web_fetch"),tools(it)); assertEquals(1,Regex("\\[Web\\]").findAll(sys(it)).count()) }; re.forEach{ assertFalse("[Web]" in sys(it)) }
    assertTrue("질문마다 검색하는 방식을 쓰지 않는다",posts().drop(n).none{ ":online" in it }); assertTrue(rp(n).all{ tools(it).isEmpty() && "Workers can search the web" in sys(it) }); assertTrue(posts().drop(n).any{ "You plan work for several" in it && "Workers can search the web" in it }); assertTrue(posts().last{ "turns the results of several workers" in it }.let{ tools(it).isEmpty() }); assertTrue(work().merged)
    ui{ vm.updateSettings{ it.copy(webSearch="OFF") } }; clear(); val m=posts().size; go("KEYw2 "+first("k",task("IDa WCMD{{seq 7001 7004}}"))+step(1,done=true,met=true,ev="1")); fin(); assertTrue(posts().drop(m).none{ "tools" in json(it).keySet() || "[Web]" in it || "Workers can search the web" in it }) }
  /** 웹 도구를 거절하면 웹 없이 이어 하고, 명령마다 다시 거절당하지 않는다 */
  @Test fun denied(){ all(); ui{ vm.updateSettings{ it.copy(webSearch="AUTO",parallelRetest=false) } }; val n=posts().size
    go("KEYw3 "+first("k",task("IDa WEBDENY WCMD{{seq 7001 7004}}"))+step(1,done=true,met=true,ev="1")); fin(); val w=wk(n); println("DENY "+w.map{tools(it)}+work().pieces.map{it.answer.error}); assertTrue(work().pieces[0].ok); assertEquals(1,w.count{ tools(it).isNotEmpty() }); assertTrue(w.size>=3); assertTrue(w.drop(1).none{ "[Web]" in sys(it) || ":online" in it }); assertTrue(work().merged) }
  val sw=isToggleable() and hasAnySibling(hasText("웹 검색과 문서 읽기"))
  /** 명령 없이 답만 하는 Worker와 설정 화면 */
  @Test fun plain(){ ready(); ui{ vm.setSshEnabled(false) }; ui{ vm.updateSettings{ it.copy(parallel=true,parallelPlan=true,parallelAll=true,budgetLock=false,primaryModel="openai/gpt-4o-mini",webSearch="OFF") } }; ui{ vm.screen=com.nodus.app.Screen.SETTINGS }; r.waitForIdle()
    r.onNodeWithText("Worker가 필요할 때 웹을",substring=true).performScrollTo(); r.onAllNodes(sw)[3].performClick(); r.waitForIdle(); shot("W1toggle"); r.waitForIdle(); assertEquals("AUTO",vm.settings.webSearch); ui{ vm.screen=com.nodus.app.Screen.CHAT }
    val n=posts().size; draft("KEYw4 "+first("k",task("IDa"),task("IDb"))+step(1)+step(2,done=true,met=true,ev="1")); r.onNodeWithText("필요하면 웹을 검색하고 문서를 읽음").performScrollTo(); shot("W2draft"); r.onNodeWithText("시작").performClick(); wait{ vm.busy }; fin(); assertEquals(2,wk(n).size); wk(n).forEach{ assertEquals(listOf("web_search","web_fetch"),tools(it)) }; assertTrue(work().merged)
    ui{ vm.screen=com.nodus.app.Screen.SETTINGS }; r.waitForIdle(); r.onAllNodes(sw)[3].performScrollTo().performClick(); r.waitForIdle(); assertEquals("OFF",vm.settings.webSearch) }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1205dp-h753dp-land-xhdpi")
class WebTab:ArtBase() { override val user="nui23"
  @Test fun english(){ ready(); ui{ vm.updateSettings{ it.copy(language="EN",parallel=true,parallelPlan=true,webSearch="AUTO",parallelRetest=true,parallelMap=true) } }; ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle()
    r.onNodeWithText("Search the web and read documents").performScrollTo(); shot("W3tab"); r.onNodeWithText("Open app info",substring=true).performScrollTo(); shot("W4tab") }
}
