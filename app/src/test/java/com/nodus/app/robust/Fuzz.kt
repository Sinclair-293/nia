package com.nodus.app
import com.google.gson.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.*
import com.nodus.app.ui.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
class FuzzTest {
  val bits=listOf("```","````","~~~","`","``","**","*","_","[","]","(",")","https://a.b/c","\\","\\(","\\)","\\[","\\]","$","$$","{","}","\\frac","\\sqrt","^","_","\\text","|","|---|","\n","\n\n","\r\n","\r"," ","    ","\t","#","## ","- ","1. ","> ","가나","0x10","😀","\uD83D","\u0000","\uE002","python","c","asm","\"","'","\"\"\"","//","/*","*/","<!--","-->","401000:","55","push","/hex ","/offset ","/nc ","/기억해 ","1","99999999999999999999999","-","[[1]]","\\x9","\\x90","NaN","null","true","~~","!","1e999","<main+4>","@","%","\u202E","\u200B","İ","ß")
  fun text(r:Random,n:Int=40)=buildString{ repeat(r.nextInt(n)){ append(if(r.nextInt(6)==0) r.nextInt(32,0x3000).toChar() else bits[r.nextInt(bits.size)]) } }
  val seed0=System.nanoTime()
  fun loop(name:String,ms:Long=4000,add:Long=0,f:(Random)->Unit){ val end=System.currentTimeMillis()+ms; var n=0L; val seen=mutableSetOf<String>(); while(System.currentTimeMillis()<end){ val seed=seed0+add+n++; val t=System.nanoTime(); try{ f(Random(seed)) }catch(e:Throwable){ val at=e.stackTrace.firstOrNull{it.className.startsWith("com.nodus")}; val k="${e.javaClass.simpleName} $at"; if(seen.add(k)&&seen.size<6) println("FUZZ $name seed=$seed $k :: ${e.message?.take(400)}") }; val d=(System.nanoTime()-t)/1000000; if(d>400 && n>50) println("FUZZ $name seed=$seed SLOW ${d}ms") }; println("FUZZ $name runs=$n distinct=${seen.size}") }
  @Test fun textFunctions(){
    loop("markdown"){ val s=text(it).replace(Regex("\uD83D(?!\uDE00)"),""); parseSegments(s); renderMath(s); inlineText(s); FollowUp.join(s,text(it)); headingText(s); isTableSeparator(s); makeTitle(s).let{ t-> assertFalse("lone surrogate: $t", s.none{c->c=='\uD83D' && false} && t.length>32 && t.dropLast(1).lastOrNull()?.isHighSurrogate()==true && !s.contains(t.dropLast(1)+"…") && Character.isHighSurrogate(t[t.length-2])) } }
    loop("fence"){ val s=text(it).trimEnd('\r'); val f=fencedAs(s,"c"); val seg=parseSegments(f); assertEquals(1,seg.size); assertEquals(s.replace("\r\n","\n"),(seg[0] as Segment.Code).code) }
    loop("compress"){ val s=text(it); val t=Compression.tidy(s); assertEquals(t,Compression.tidy(t)); Compression.mask(t)?.let{ m-> m.restore(m.text)?.let{ x-> assertEquals(t,x) }; m.restore(text(it)) } }
  }
  @Test fun commands(){
    loop("nc"){ val s="/nc "+text(it,8); val c=Netcat.parse(s); val b=it.nextBytes(it.nextInt(80)); val p=Netcat.printable(b); Netcat.hexDump(b); Netcat.report(s,"x",b,b,"끝"); if(c is NcCommand.Request) assertTrue(c.port in 1..65535)
      val esc=b.joinToString(""){ x->"\\x%02x".format(x) }; assertArrayEquals(b,Netcat.unescape(esc)) }
    loop("local"){ runLocalCommand((if(it.nextBoolean())"/hex " else "/offset ")+text(it,6)); parseMemoryCommand(text(it,5)) }
    loop("repo"){ val s=text(it,8); normalizeRepo(s)?.let{ n-> val u=okhttp3.HttpUrl.Builder().scheme("https").host("api.github.com").addPathSegment("repos").addPathSegments(n).build(); assertEquals(3,u.pathSize); assertEquals("repos",u.pathSegments[0]) }; if(isRepoPath(s)&&s.none{c->c.isSurrogate()}){ val u=okhttp3.HttpUrl.Builder().scheme("https").host("h").addPathSegments("repos/o/r/contents").apply{ s.split('/').forEach{ addPathSegment(it) } }.build(); assertEquals(4+s.split('/').size,u.pathSize); assertEquals(s.split('/'),u.pathSegments.drop(4)) }; languageOf(s); extensionFor(s); sameLanguage(s,text(it,4)); searchPaths(listOf(s),text(it,3)) }
    loop("ocr"){ layoutOcr(List(it.nextInt(12)){ _-> val f={ when(it.nextInt(12)){0->0f;1->-1f;2->1e9f;else->it.nextFloat()*3000} }
 OcrLine(text(it,6),f(),f(),f(),f(),f()) }).let{ s-> assertTrue(s.length<200000) } }
    TokenCounter.install(Bpe(java.io.File("src/main/assets/o200k_base.bin").readBytes())); loop("tokens"){ val a=text(it); estimateTokens(a); sameModel(a,text(it,5)); calibrate(null,it.nextInt(1000),it.nextInt(1000)) }
    loop("history"){ var t=0L; val h=EditHistory(EditSnapshot("",0,0)); val states=mutableListOf(""); repeat(30){ _-> val cur=h.current; when(it.nextInt(5)){0->h.undo();1->h.redo();else->{ val n=cur.insert(text(it,3)); t+=it.nextLong(1500); h.record(n,t,it.nextBoolean()) }} }; while(h.canUndo) h.undo(); assertEquals("",h.current.text) }
  }
  @Test fun highlightAll(){
    val langs="c cpp rust python bash asm json yaml sql lua html diff verilog css php powershell ruby cmake haskell ada lisp erlang latex matlab ocaml pascal fortran vb batch java javascript toml ini dockerfile makefile julia".split(" ")
    loop("highlight",8000){ val l=langs[it.nextInt(langs.size)]; val s=text(it,60); val h=highlightLines(expandTabs(s,l),l); assertEquals(expandTabs(s,l),h.joinToString("\n"){x->x.text}); val c=codeLines(s,true); hasMachineCode(s) }
  }
  fun json(r:Random,d:Int=0):JsonElement = when(r.nextInt(if(d>3)6 else 9)){0->JsonNull.INSTANCE;1->JsonPrimitive(text(r,4));2->JsonPrimitive(listOf("NaN","Infinity","-1","1e999","1e30","0x10","true","").random(r));3->JsonPrimitive(r.nextInt());4->JsonPrimitive(r.nextBoolean());5->JsonPrimitive(r.nextDouble()*1e20);6,7->JsonObject().apply{ repeat(r.nextInt(5)){ add(keys.random(r),json(r,d+1)) } };else->JsonArray().apply{ repeat(r.nextInt(4)){ add(json(r,d+1)) } } }
  val keys="id role content cost messages versions versionIndex attachments citations url title error seconds outputTokens promptTokens updatedAt createdAt pinned tokens size mime isPdf name data pricing prompt completion context_length endpoints architecture input_modalities top_provider reasoning supported_efforts mandatory overrides utc_days utc_start expiration_date created description choices delta finish_reason usage annotations url_citation message metadata raw code type item response model".split(" ")
  fun mutate(r:Random,e:JsonElement):JsonElement = if(r.nextInt(12)==0) json(r) else when{ e.isJsonObject->JsonObject().apply{ e.asJsonObject.entrySet().forEach{(k,v)-> if(r.nextInt(20)!=0) add(k,mutate(r,v)) } }; e.isJsonArray->JsonArray().apply{ e.asJsonArray.forEach{ add(mutate(r,it)) } }; else->e }
  @Test fun formats(){
    val v=ChatMessage(id="v1",role=Role.ASSISTANT,content="b",cost=0.1); val s=ChatSession(id="abc",title="t",messages=listOf(ChatMessage(id="m1",content="x",attachments=listOf(Attachment(id="a",name="n",mime="image/jpeg"))),ChatMessage(id="m2",role=Role.ASSISTANT,content="y",cost=0.2,seconds=1.0,versions=listOf(v),citations=listOf(Citation("t","https://x"))),ChatMessage(id="m3",role=Role.ASSISTANT,content="z",versions=listOf(v.copy(id="v2")))))
    val base=JsonParser.parseString(Backup.exportJson(listOf(s),Personalization(memories=listOf(MemoryItem(text="k")))))
    loop("backup",12000){ r-> val m=mutate(r,base).toString(); val d=try{ Backup.importJson(m) }catch(e:IllegalArgumentException){ return@loop }
      d.sessions.forEach{ x-> val back=Backup.decodeSession(Backup.encodeSession(x)); assertEquals(x,back); val ids=x.messages.flatMap{ q->q.pages.map{ p->p.id } }; assertEquals("dup ids",ids.size,ids.toSet().size); assertTrue("neg tokens",x.messages.all{q->q.attachments.all{a->a.tokens>=0&&a.size>=0}}); x.messages.forEach{ q-> telemetry(q); q.pages.indices.forEach{ i->q.showing(i) } } }; Backup.exportMarkdown(d.sessions); Gson().toJson(d.personalization) }
    val model=JsonParser.parseString(MockServer.models()).asJsonObject.getAsJsonArray("data").toList()
    loop("models",12000){ r-> val o=JsonObject().apply{ add("data",JsonArray().apply{ repeat(3){ add(mutate(r,model.random(r))) } }) }; parseModels(o.toString()).forEach{ m-> Gson().toJson(m); priceLabel(m); priceRuleLabel(m); contextLabel(m.contextLength); reasoningOptions(m); reasoningLabel(m,ReasoningEffort.HIGH); m.cost(1000,10,5,5)?.let{c->assertTrue("cost $c",c.isFinite()&&c>=0)}; SpendPlanner.plan(1000,listOf(m),100,1.0) } }
    loop("errors"){ r-> apiError(400,mutate(r,JsonParser.parseString("""{"error":{"message":"x","code":400,"metadata":{"raw":"r"}}}""")).toString()) }
  }

  @Test fun streams(){
    val or=listOf("""{"id":"g","model":"m","choices":[{"delta":{"content":"a","reasoning":"r","annotations":[{"url_citation":{"url":"u","title":"t"}}]}}]}""","""{"id":"g","choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"cost":0.1,"prompt_tokens":3,"completion_tokens":4,"completion_tokens_details":{"reasoning_tokens":2},"prompt_tokens_details":{"cached_tokens":1}}}""")
    val an=listOf("""{"type":"message_start","message":{"id":"m","usage":{"input_tokens":1,"output_tokens":1}}}""","""{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"x","thinking":"y"}}""","""{"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":3,"output_tokens_details":{"thinking_tokens":1}}}""","""{"type":"message_stop"}""")
    val oa=listOf("""{"type":"response.created","response":{"id":"r"}}""","""{"type":"response.output_text.delta","delta":"x"}""","""{"type":"response.completed","response":{"usage":{"input_tokens":3,"output_tokens":3,"input_tokens_details":{"cached_tokens":1}},"incomplete_details":{"reason":"x"}}}""")
    val server=okhttp3.mockwebserver.MockWebServer(); server.start(); val url=server.url("/").toString(); val a=OpenRouterClient(url); val d=DirectClient(url,url)
    fun run(name:String,src:List<String>,f:()->kotlinx.coroutines.flow.Flow<StreamEvent>)=(1..12).map{ k-> kotlin.concurrent.thread{ loop("$name$k",12000,k*1000000007L){ r-> val b=buildString{ src.forEach{ x-> if(r.nextInt(8)!=0){ append("data: ").append(mutate(r,JsonParser.parseString(x))).append("\n\n") }; if(r.nextInt(9)==0) append(text(r,5)).append("\n") }; if(r.nextBoolean()) append("data: [DONE]\n\n") }
      server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(b)); try{ kotlinx.coroutines.runBlocking{ f().collect{ e-> if(e is StreamEvent.Usage) assertTrue("$e",(e.cost?:0.0).let{it>=0&&it.isFinite()}&&(e.outputTokens?:0)>=0&&(e.promptTokens?:0)>=0&&e.reasoningTokens>=0&&(e.cachedTokens?:0)>=0) } } }catch(e:java.io.IOException){ if(e.message!!.startsWith("응답을 해석")) throw AssertionError("parser threw",e) } } } }.forEach{ it.join() }
    run("sse-or",or){ a.stream("k",JsonObject()) }; run("sse-an",an){ d.stream(Provider.ANTHROPIC,"k","s",JsonObject()) }; run("sse-oa",oa){ d.stream(Provider.OPENAI,"k","s",JsonObject()) }
  }
}
