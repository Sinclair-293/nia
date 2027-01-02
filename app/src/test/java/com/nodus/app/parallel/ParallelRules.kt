package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
class Par21Unit {
  val q=ChatMessage(id="q",role=Role.USER,content="요청",attachments=listOf(Attachment("a","x.c",size=10)))
  val msgs=listOf(ChatMessage(id="m1",role=Role.USER,content="첫 질문"),ChatMessage(id="n",role=Role.NOTICE,content="알림"),ChatMessage(id="m2",role=Role.ASSISTANT,content="첫 답"),q)
  fun part(t:String="A",k:String="각각 하기 $t",m:String="[]",f:String="[\"f1\"]",n:String=",\"needs\":[]")="""{"title":"$t","task":"$k","messages":$m,"files":$f$n}"""
  fun js(vararg p:String,split:String="true")="""{"split":$split,"reason":"r","parts":[${p.joinToString(",")}]}"""
  fun single(s:String,why:String){ val v=Splitter.parse(s,msgs); assertTrue("$why -> 나뉨",v is Splitter.Verdict.Single); println("$why: ${(v as Splitter.Verdict.Single).reason}") }
  fun split(s:String,ms:List<ChatMessage> =msgs)=(Splitter.parse(s,ms) as? Splitter.Verdict.Split ?: throw AssertionError((Splitter.parse(s,ms) as Splitter.Verdict.Single).reason)).pieces
  @Test fun accepts(){
    val p=split("설명입니다 ```json\n"+js(part("A",m="[1]"),part("B",m="[3, 2, 2]",f="[]"))+"\n``` 끝"); assertEquals(listOf("m1"),p[0].messages); assertEquals(listOf("q","m2"),p[1].messages); assertEquals(listOf("a"),p[0].files)
    assertEquals(8,split(js(*(1..8).map{part("T$it")}.toTypedArray())).size)
  }
  @Test fun rejects(){
    single(js(part("A"),part("B"),split="false"),"split false"); single(js(part("A"),part("B"),split="null"),"null"); single(js(part("A"),part("B"),split="\"maybe\""),"maybe")
    single(js(part("A"),part("B",n=",\"needs\":[1]")),"needs"); single(js(part("A"),part("B",n="")),"needs 빠짐"); single(js(part("A"),part("B",n=",\"needs\":null")),"needs null"); single(js(part("A"),part("B",n=",\"needs\":\"1\"")),"needs 글자"); single(js(part("A"),part("B",n=",\"needs\":{}")),"needs 객체")
    single(js(part("A")),"하나"); single(js(),"없음"); single(js(*(1..9).map{part("T$it")}.toTypedArray()),"아홉")
    single(js(part("A",m="[4]"),part("B")),"없는 메시지"); single(js(part("A",m="[0]"),part("B")),"0번"); single(js(part("A",m="[1.5]"),part("B")),"소수"); single(js(part("A",m="[null]"),part("B")),"null 번호"); single(js(part("A",f="[\"f2\"]"),part("B")),"없는 파일"); single(js(part("A",m="[[1]]"),part("B")),"중첩"); single(js(part("A",m="[1e99]"),part("B")),"큰 수")
    single(js(part("A",k="같은 일"),part("B",k="같은  일")),"중복"); single(js(part("A",f="[]"),part("B",f="[]")),"맡지 않은 첨부")
    single(js(part("A"),part("B",k="조각 1의 내용을 정리")),"다른 조각"); single(js(part("A"),part("B",k="앞의 결과로 정리")),"앞의 결과"); single(js(part("A"),part("B",k="Use the output of part 1")),"part 1"); single(js(part("A"),part("B",k="summarize the other parts")),"other parts")
    single(js(part("A"),part("B",k="")),"빈 지시"); single("","빈 답"); single("{","깨진"); single("나눌 수 없음","글"); single("[]","배열"); single("}{","뒤집힘"); single("""{"split":true}""","parts 없음"); single("""{"split":true,"parts":[1,2]}""","숫자"); single("""{"split":true,"parts":{"a":1}}""","객체")
  }
  @Test fun pasted(){
    val code="int main(){ gets(b); }"; val m=listOf(ChatMessage(id="q",role=Role.USER,content="두 개 해줘\n```c\n$code\n```"))
    val p=split(js(part("A",f="[]"),part("B",k="이것 분석: $code",f="[]")),m); assertEquals(listOf("q"),p[0].messages); assertEquals(emptyList<String>(),p[1].messages)
    val long=listOf(ChatMessage(id="q",role=Role.USER,content="x".repeat(12001))); assertEquals(listOf("q"),split(js(part("A",f="[]"),part("B",f="[]")),long)[0].messages)
  }
  @Test fun words(){
    val dep=listOf("취약점을 찾고 그 결과로 익스플로잇을 짜줘","libc 주소를 구한 다음 one_gadget을 찾아줘","오프셋을 찾고 그걸로 페이로드 만들어줘","먼저 바이너리를 분석하고 다음으로 페이로드 작성","버그를 찾고 찾은 버그를 고쳐줘","분석하고 나서 보고서 써줘","두 함수를 분석하고 결과를 비교해줘","순서대로 해줘","코드를 만들고 이를 바탕으로 테스트 작성","분석한 뒤 패치해줘","Find the offset, then use it in a payload","First leak libc and then compute system","Analyze both and compare the results","Write the report based on the findings","Do A. After that do B","Once you have the address, write the exploit","Summarize the output","do these in order")
    dep.forEach{ assertNotNull("놓침: $it",Splitter.sequential(it)) }
    val ind=listOf("NX, PIE, 카나리를 각각 설명해줘","a.c와 b.c의 취약점을 각각 찾아줘","strcpy와 gets의 위험을 표로 정리해줘","또한 다음 두 함수도 설명해줘","Explain NX, PIE and RELRO separately","Translate these three paragraphs","In order to learn, explain ASLR and DEP","결과를 표로 보여줘: ls 옵션 설명, ps 옵션 설명","코드\n```c\n// first then after that 그 결과\n```\n두 함수를 각각 설명")
    ind.forEach{ assertNull("오탐: $it -> ${Splitter.sequential(it)}",Splitter.sequential(it)) }
    val t=System.nanoTime(); Splitter.sequential("먼저 ".repeat(50000)); Splitter.sequential("first ".repeat(50000)); Splitter.sequential("찾은 ".repeat(50000)); val ms=(System.nanoTime()-t)/1e6; println("regex $ms ms"); assertTrue(ms<500)
  }
  @Test fun transcript(){
    val t=Splitter.transcript(msgs.map{ if(it.id=="m1") it.copy(content="a".repeat(5000)) else it }){ "int x;".toByteArray() }; println(t.takeLast(200)); assertTrue("[3] user (the message to split)" in t); assertTrue("[file f1: x.c, 10 bytes]\nint x;" in t); assertFalse("알림" in t); assertTrue(t.length<2500)
    val many=(1..50).map{ ChatMessage(id="$it",role=Role.USER,content="msg$it.") }; val u=Splitter.transcript(many){null}; assertTrue("(messages 1-20 are not shown)" in u); assertTrue("[21] user:\nmsg21." in u && "[50] user (the message to split):\nmsg50." in u); assertEquals("21",split(js(part("A",m="[21]",f="[]"),part("B",f="[]")),many)[0].messages.single())
  }
  @Test fun message(){
    val m=Pieces.message(Piece(task="할 일",messages=listOf("m2"),files=listOf("a")),msgs)!!; assertTrue("첫 답" in m.content && m.content.endsWith("[Your task]\n할 일")); assertFalse("첫 질문" in m.content || "요청" in m.content); assertEquals(listOf("a"),m.attachments.map{it.id})
    assertEquals("할 일",Pieces.message(Piece(task="할 일"),msgs)!!.content); assertNull(Pieces.message(Piece(task="x",messages=listOf("zz")),msgs)); assertNull(Pieces.message(Piece(task="x",files=listOf("zz")),msgs))
  }
  fun pc(t:String,c:String,e:String?=null)=Piece(title=t,task=t,answer=ChatMessage(role=Role.ASSISTANT,content=c,error=e),done=true,started=true)
  @Test fun joins(){
    val ps=listOf(pc("가","열림\n```c\nint x;","잘림"),pc("나","~~~~py\nprint()"),pc("다","","boom"),pc("라","중간","중단됨"),pc("마","정상\n```c\ny\n```"))
    val j=Pieces.join(ps); println(j); val seg=parseSegments(j); assertEquals(3,seg.filterIsInstance<Segment.Code>().size); assertTrue(seg.filterIsInstance<Segment.Code>().all{it.closed}); (1..5).forEach{ assertTrue("[$it]" in j) }
    assertEquals(5,seg.filterIsInstance<Segment.Text>().joinToString("\n"){it.text}.lines().count{it.startsWith("### [")})
    val r=Pieces.mergeRequest("질문",ps); assertTrue("[Result 3: 다]\n(This part failed" in r && "int x;" !in r && "print()" in r)
    assertEquals(listOf(5),MergeCheck.check("가 [1], 나 [2]\n```\n[5]\n``` `[5]`",ps,"").uncited); assertEquals(emptyList<Int>(),MergeCheck.check("가 [2, 5]",ps,"").uncited)
    val s=Pieces.settle(ChatMessage(role=Role.ASSISTANT,parallel=Parallel(pieces=listOf(pc("가","좋음"),Piece(title="나",started=true,answer=ChatMessage(role=Role.ASSISTANT,content="절반")),Piece(title="다")))),"종료"); assertEquals(listOf(null,"종료","종료"),s.parallel!!.pieces.map{it.answer.error}); assertTrue("좋음" in s.content && "절반" in s.content && s.parallel!!.pieces.all{it.done}); assertEquals(s,Pieces.settle(s,"또"))
  }
  @Test fun late(){
    val p=pc("가","좋음"); val m=ChatMessage(role=Role.ASSISTANT,content="x",parallel=Parallel(pieces=listOf(p,pc("나","n")),judge=ChatMessage(role=Role.ASSISTANT,cost=0.5),earlierCost=1.0)); assertTrue(m.has(p.answer.id)); val n=m.update(p.answer.id){it.copy(cost=0.25)}; assertEquals(1.75,n.parallel!!.cost,1e-9)
    val v=ChatMessage(role=Role.ASSISTANT,content="new",versions=listOf(m)); assertTrue(v.has(p.answer.id)); assertEquals(0.25,v.update(p.answer.id){it.copy(cost=0.25)}.versions[0].parallel!!.pieces[0].answer.cost!!,1e-9)
  }
  @Test fun rules(){
    val a=LockRules(); assertFalse(a.autoRun); assertTrue(a.loosenedBy(a.copy(autoRun=true))); assertFalse(a.copy(autoRun=true).loosenedBy(a))
    val old=com.google.gson.Gson().fromJson("{}",AppSettings::class.java); assertEquals(3,old.parallelLimit); assertFalse(old.parallel); assertEquals("",old.parallelModel); assertFalse(com.google.gson.Gson().fromJson("{\"sshNever\":true}",LockRules::class.java).autoRun)
    assertEquals(old.primaryModel.trim(),old.judgeModel); assertEquals("b",old.copy(parallelModel="b").judgeModel); assertEquals("c",old.copy(parallelModel="b",parallelJudge="c").judgeModel)
  }
  @Test fun requested(){
    assertEquals("ls",Ssh.requested("가\n```nodus-ssh\nls\n```\n```bash\nrm\n```")); assertNull(Ssh.requested("```nodus-ssh\nls")); assertNull(Ssh.requested("```nodus-ssh\nls\n```\n```nodus-ssh\nid\n```")); assertNull(Ssh.requested("```bash\nls\n```")); assertNull(Ssh.requested("```nodus-ssh\n\n```")); assertNull(Ssh.requested("```nodus-ssh\necho \u202ex\n```")); assertNull(Ssh.requested("nodus-ssh ls"))
  }

  fun chk(m:String,vararg p:String,q:String="")=MergeCheck.check(m,p.map{pc("t",it)},q)
  fun clean(m:String,vararg p:String,q:String=""){ val c=chk(m,*p,q=q); assertEquals("$m <- ${p.toList()}: ${c.lostNames} ${c.added} ${c.misplaced} ${c.uncited}",0,c.problems) }
  @Test fun mergeKeeps(){
    clean("오프셋은 72 [1]","1. offset = 0x48"); clean("0x4011a6 [1]","주소 `0x00000000004011A6`"); clean("1,024바이트 [1]","1024 bytes"); clean("glibc 2.35 [1]","glibc 2.35."); clean("cve-2021-42574 [1]","CVE-2021-42574")
    clean("rbp-72 [1] x86-64","rbp-0x48, x86-64"); clean("둘 다 같다 [1][2]","1개 있음","3개 있음"); clean("a [1, 2] 100","100","100"); clean("DH{abc_123} [1]","DH{abc_123}"); clean("요청의 0x1337 [1]","ok",q="0x1337을 봐"); clean("| 72 | [1] |\n|---|\n| 96 | [2] |","72","96")
    clean("코드 [1]\n```c\nint x = 1;\n```","```c\nint x = 1;\n```"); clean("`gcc -o a a.c` [1]","```sh\ngcc -o a a.c\n```"); clean("`checksec  ./a` [1]","`checksec ./a`"); clean("10.0.0.1:1337 [1]","10.0.0.1:1337"); clean("64비트, 100MB, 5초 [1]","64bit 100MB 9초"); clean("\\text{abcd} [1]","x \\frac{a}{b} \\text{abcde}"); clean("[1]","2024-12-01 -> 2024".take(0)+"없음")
  }
  @Test fun mergeCatches(){
    fun lost(m:String,p:String)=chk(m,p).lostNames
    assertEquals(listOf("[1] 0x401156"),lost("주소 0x401165 [1]","주소 0x401156")); assertEquals(listOf("0x401165"),chk("주소 0x401165 [1]","주소 0x401156").added); assertEquals(listOf("[1] 72"),lost("오프셋 [1]","오프셋 72")); assertEquals(1,lost("[1]","DH{abc_123}").size); assertEquals(1,lost("[1]","CVE-2021-42574").size); assertEquals(1,lost("[1]","`nc host 1`").size); assertEquals(1,lost("glibc 2.36 [1]","glibc 2.35").size); assertEquals(1,lost("[1]","d41d8cd98f00b204e9800998ecf8427e").size)
    val c=chk("요약 [1]\n```py\nif a:\nprint(a)\n```","```py\nif a:\n    print(a)\n```"); assertEquals(1,c.lostNames.size); assertTrue("    print(a)" in c.lost[0].second[0])
    val m=chk("A는 72 [2]\nB는 96 [1]","72","96"); assertEquals(listOf("72: [2] → [1]","96: [1] → [2]"),m.misplaced); assertTrue(m.added.isEmpty()&&m.lostNames.isEmpty()); assertEquals(listOf("0xdead"),chk("0xdead [1]","없음").added); assertEquals(emptyList<String>(),chk("3개, 42개 [1]","없음").added)
    val ps=listOf(pc("하나","- 오프셋은 72\n- 그냥 말"),pc("둘","","boom"),pc("셋","````c\n```\nint z = 3;\n```\n````")); val r=MergeCheck.check("요약 [1] [3]",ps,""); val a=MergeCheck.appendix(r,ps); println(a); assertTrue("오프셋은 72" in a && "그냥 말" !in a && "[2] 둘: 실패" in a); val seg=parseSegments("요약 [1] [3]"+a); assertEquals(1,seg.filterIsInstance<Segment.Code>().size); assertTrue(seg.filterIsInstance<Segment.Code>()[0].closed && "int z = 3;" in seg.filterIsInstance<Segment.Code>()[0].code)
    assertEquals(0,MergeCheck.check("요약 [1] [3]"+a,ps,"").problems) // 붙이고 나면 빠진 것이 없다
    val x=MergeCheck.fixRequest("원본","초안",r); println(x); assertTrue("- Missing or changed: [1] 72" in x)
  }
  @Test fun mergeFuzz(){
    val rnd=java.util.Random(5); val bits=listOf("0x401156","72","`a b`","[1]","[2,3]","\n","```","```c","~~~","{","}","DH{abcd}","- ","1. ","한글 ","1,024","0x","0X","9".repeat(60),",",".","2.35","-","CVE-2020-1234","    ","a","\r","\u2028","|","#")
    fun t()=(0..rnd.nextInt(40)).joinToString(""){ bits[rnd.nextInt(bits.size)] }
    repeat(20000){ val ps=List(1+rnd.nextInt(3)){ pc("t",t().replace("\r","").trim()) }; val m=t(); val c=MergeCheck.check(m,ps,""); val again=MergeCheck.check(ps.joinToString("\n\n"){ Pieces.join(listOf(it)) },ps,""); assertEquals("${again.lostNames} <<<"+ps.joinToString("@@"){it.answer.content}.replace("\n","\\n")+">>>",emptyList<String>(),again.lostNames); MergeCheck.appendix(c,ps); MergeCheck.fixRequest("a",m,c) }
    val big="0x401156 1234 `cmd arg` DH{aaaa} ".repeat(8000); val s=System.nanoTime(); chk(big+" [1]",big,"```c\n"+(1..5000).joinToString("\n"){"int v$it = $it;"}+"\n```"); val evil=listOf("1".repeat(200000),"a{".repeat(100000),"0x".repeat(100000),"1,".repeat(100000),"`a ".repeat(70000),"[1,".repeat(70000)," - ".repeat(70000)); evil.forEach{ chk(it,it) }; println("ms ${(System.nanoTime()-s)/1e6}"); assertTrue((System.nanoTime()-s)/1e9<20)
  }
}
