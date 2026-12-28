package com.nodus.app
import androidx.compose.ui.test.*
import com.google.gson.*
import com.nodus.app.logic.*
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestSearch:UiBase() {
  fun posts()=File(MockServer.log).readLines().filter{it.startsWith("POST")}.map{ JsonParser.parseString(it.drop(5)).asJsonObject }
  fun ask(t:String):List<JsonObject>{ val n=posts().size; r.runOnUiThread{ vm.newChat() }; send(t); wait{ !vm.busy && vm.current.messages.size>=2 }; return posts().drop(n) }
  fun mode(label:String){ r.onNodeWithContentDescription("웹 검색 ",substring=true).performClick(); if(label=="자동") shot("W1menu"); r.onNode(hasText("웹 검색 $label") and hasClickAction()).performClick(); r.waitForIdle() }
  @Test fun t(){
    ready(); r.runOnUiThread{ vm.updateSettings{ it.copy(primaryModel="anthropic/claude-sonnet-4.6".takeIf{ m-> vm.modelInfo(m)!=null } ?: "openai/gpt-4o-mini", fallbackModel="openai/gpt-4o-mini") } }; r.waitForIdle(); println("TOOLS ${vm.catalog.count{it.tools}}/${vm.catalog.size} ${vm.settings.primaryModel}")
    ask("SRCH off")[0].let{ assertFalse(it.has("tools")); assertFalse(":online" in it.toString()) }
    mode("자동"); assertEquals(SearchMode.AUTO,vm.settings.searchMode); r.onNodeWithContentDescription("웹 검색 자동").assertExists(); shot("W2auto"); assertTrue(vm.searchesByTool)
    val a=ask("SRCH q"); println("BODY "+a[0].deepCopy().apply{remove("messages")}); assertEquals(1,a.size); assertFalse(":online" in a[0].toString()); assertEquals("exa",a[0].getAsJsonArray("tools")[0].asJsonObject.getAsJsonObject("parameters")["engine"].asString); assertTrue("[Web search]" in a[0].getAsJsonArray("messages")[0].toString())
    val m=vm.current.messages.last(); println("MSG ${m.content} err=${m.error} cites=${m.citations}"); assertEquals("찾아보겠습니다.\n\nglibc 2.42",m.content); assertNull(m.error); assertEquals(1,m.citations.size); shot("W3answer")
    ask("SRCH CUT"); println("CUT err=${vm.current.messages.last().error}"); assertNotNull(vm.current.messages.last().error)
    val f=ask("SRCH NOTOOL"); assertEquals(2,f.size); assertTrue(f[0].has("tools")); assertFalse(f[1].has("tools")||f[1].has("cache_control")||f[1].has("stop_server_tools_when")); assertTrue(":online" in f[1].toString()); assertNull(vm.current.messages.last().error)
    val l=ask("SRCH LOCKED"); assertEquals("관리자 정책은 우회하지 않음",1,l.size); println("LOCKED ${vm.current.messages.last().error}"); assertNotNull(vm.current.messages.last().error)
    val plain=vm.catalog.first{ it.chat && !it.tools && !it.restricted }.id
    r.runOnUiThread{ vm.updateSettings{ it.copy(fallbackModel=plain) } }; assertFalse(vm.searchesByTool); ask("SRCH mix")[0].let{ assertFalse(it.has("tools")); assertEquals(2,Regex(":online").findAll(it["models"].toString()).count()) }
    r.onNodeWithContentDescription("설정").performClick(); r.onNodeWithText("지금 고른 주력",substring=true).performScrollTo().assertExists(); shot("W4settings"); r.onNodeWithContentDescription("뒤로").performClick()
    r.runOnUiThread{ vm.updateSettings{ it.copy(fallbackModel="openai/gpt-4o-mini") } }
    mode("항상"); ask("SRCH a")[0].let{ assertFalse(it.has("tools")); assertTrue(":online" in it.toString()) }
    r.runOnUiThread{ vm.updateSettings{ it.copy(budgetLock=true,dailyLimit=2.0,webSearch="AUTO") } }; ask("SRCH b")[0].let{ println("STOP "+it["stop_server_tools_when"]); assertEquals(2,it.getAsJsonArray("stop_server_tools_when").size()) }
    r.runOnUiThread{ vm.updateSettings{ it.copy(webSearch="ALWAYS") } }
    // 1.17.0이 저장한 설정
    val p=r.activity.getSharedPreferences("nodus",0); for((o,e) in listOf("true" to SearchMode.ALWAYS,"false" to SearchMode.OFF)){ val j=JsonParser.parseString(p.getString("settings","{}")).asJsonObject; j.add("webSearch",JsonParser.parseString(o)); p.edit().putString("settings",j.toString()).commit(); val s=com.nodus.app.data.PrefsStore(r.activity).settings; assertEquals(e,s.searchMode); assertEquals("openai/gpt-4o-mini",s.fallbackModel) }
  }
}
