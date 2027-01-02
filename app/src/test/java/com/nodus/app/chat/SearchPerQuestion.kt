package com.nodus.app
import com.google.gson.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class QuestA:ArtBase() { override val user="nui23"
  fun online(l:String)=":online" in l; fun tools(l:String)=Regex("\"openrouter:web_search\"").containsMatchIn(l)
  @Test fun search(){ all(); val none=vm.catalog.first{ it.chat && !it.tools && !it.restricted }.id
    fun run(mode:String,model:String,q:String):List<String>{ clear(); ui{ vm.updateSettings{ it.copy(webSearch=mode,primaryModel=model,fallbackModel="") } }; val n=posts().size; say(q); return posts().drop(n).filter{ "\"stream\"" in it } }
    val a=run("ALWAYS","openai/gpt-4o-mini","AUTOC:echo b >> auto.txt; echo OUTB"); println("Q1 "+a.map{ online(it) to tools(it) }); assertEquals(listOf(true to false,false to true),a.map{ online(it) to tools(it) }); assertTrue("OUTB" in a.last()); assertNull(vm.alert)
    val again=posts().size; ui{ vm.regenerate() }; quiet(); posts().drop(again).filter{ "\"stream\"" in it }.let{ println("Q2 "+it.map{ online(it) to tools(it) }); assertEquals(listOf(false to true),it.map{ online(it) to tools(it) }) }
    run("ALWAYS",none,"AUTOC:echo b >> auto.txt; echo OUTB").let{ println("Q3 $none "+it.map{ online(it) to tools(it) }); assertEquals(listOf(true to false,false to false),it.map{ online(it) to tools(it) }) }
    run("AUTO",none,"AUTOC:echo b >> auto.txt; echo OUTB").let{ assertEquals(listOf(true to false,false to false),it.map{ online(it) to tools(it) }) }
    run("AUTO","openai/gpt-4o-mini","AUTOC:echo b >> auto.txt; echo OUTB").let{ assertEquals(listOf(false to true,false to true),it.map{ online(it) to tools(it) }) }
    run("OFF","openai/gpt-4o-mini","AUTOC:echo b >> auto.txt; echo OUTB").let{ assertTrue(it.none{ online(it)||tools(it) }) }
    // 도구를 거부해도 출력으로는 검색하지 않는다
    run("AUTO","openai/gpt-4o-mini","AUTOC:echo b >> auto.txt; echo NOTOOL").let{ println("Q4 "+it.map{ online(it) to tools(it) }); assertFalse(online(it.last())); assertFalse(tools(it.last())) }
    // 이어서 생성
    ui{ vm.updateSettings{ it.copy(webSearch="ALWAYS") } }; val s=vm.current; assertTrue(WebSearch.asked(listOf(ChatMessage(content="q")),false)); assertFalse(WebSearch.asked(listOf(ChatMessage(content="q")),true)); assertFalse(WebSearch.asked(listOf(ChatMessage(content="q"),ChatMessage(content="> /ssh ls\nx")),false)); assertTrue(WebSearch.asked(listOf(ChatMessage(content="> /ssh ls\nx"),ChatMessage(content="q")),false)) }
  /** 새 질문은 전처럼 질문마다 검색한다 */
  @Test fun asks(){ ready(); ui{ vm.setSshEnabled(false) }; ui{ vm.updateSettings{ it.copy(webSearch="ALWAYS",primaryModel="openai/gpt-4o-mini",budgetLock=false) } }; repeat(2){ val n=posts().size; ui{ vm.input="질문"; vm.send() }; quiet(); assertTrue(online(posts().drop(n).last{ "\"stream\"" in it })) } }
}
