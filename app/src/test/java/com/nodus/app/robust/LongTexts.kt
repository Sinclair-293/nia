package com.nodus.app
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.ui.*
import org.junit.*
import org.junit.Rule
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.util.Random
/** 정규식을 바꾼 곳이 짧은 글에서 전과 똑같은지 */
class SameAsOld {
  private val open=Regex("""^(\s*)(`{3,}|~{3,})\s*([^`]*)$"""); private val rule=Regex("""^\s*(?:-{3,}|\*{3,}|_{3,})\s*$"""); private val item=Regex("""^(\s*)([-*+]|\d+[.)])\s+(.*)$"""); private val head=Regex("""^\s{0,3}(#{1,6})\s+(\S.*)$"""); private var heads=0
  private val nc=Regex("""^(\S+)\s+(\S+)(?:\s(.*))?$""",RegexOption.DOT_MATCHES_ALL); private val again=Regex("""^\s*```[A-Za-z][\w+#-]*[ \t]*\n""")
  private fun old(md:String):List<Segment>{ val out=mutableListOf<Segment>(); val b=mutableListOf<String>(); var f:String?=null; var ind=0; var lang=""
    fun text(){ val t=b.joinToString("\n").trim('\n'); if(t.isNotBlank()) out+=Segment.Text(t); b.clear() }; fun code(c:Boolean){ out+=Segment.Code(lang,b.joinToString("\n"),c); b.clear() }
    for(l in md.replace("\r\n","\n").split("\n")){ val o=f; if(o==null){ val m=open.matchEntire(l); if(m!=null){ text(); ind=m.groupValues[1].length; f=m.groupValues[2]; lang=m.groupValues[3].trim().substringBefore(' ').lowercase() } else b+=l }
      else { val t=l.trim(); if(t.length>=o.length&&t.all{it==o[0]}){ code(true); f=null } else b+=l.drop(minOf(ind,l.takeWhile{it==' '||it=='\t'}.length)) } }; if(f!=null) code(false) else text(); return out }
  @Test fun same(){ val r=Random(29); val bits=listOf("```","``","`","~~~","~","-","---","*","***","_","___"," ","  ","\t","\n","\n\n","1.","12)","c","kotlin x","가","+","#","# ",">","#","\\n"); var n=0; var codes=0
    fun make(k:Int)=(0 until r.nextInt(k)).joinToString(""){ bits[r.nextInt(bits.size)] }
    repeat(400_000){ val s=make(14); val a=old(s); assertEquals(s,a,parseSegments(s)); if(a.any{ it is Segment.Code }) codes++
      for(l in s.split("\n")){ assertEquals(l,rule.matches(l),isRule(l)); val x=item.matchEntire(l)?.destructured?.toList(); val y=listItemOf(l)?.let{ listOf(l.takeWhile{ c-> c.isWhitespace() },it.first,it.second) }; assertEquals(l,x,y); val h=head.matchEntire(l.trimEnd())?.let{ it.groupValues[1].length to headingText(it.groupValues[2]) }; assertEquals(l,h,headingOf(l)); if(h!=null) heads++; n++ }
      val more=make(10); val want=s+if((old(s).lastOrNull() as? Segment.Code)?.closed==false) again.replace(more,"") else more; assertEquals("[$s][$more]",want,FollowUp.join(s,more)) }
    val w=listOf("h","1.2.3.4","[::1]"," ","  ","\t","\n","80","65536","0","ab","\\n","\\x41"); var ok=0
    repeat(200_000){ val s="/nc "+(0 until r.nextInt(8)).joinToString(""){ w[r.nextInt(w.size)] }; val rest=Regex("""^/nc(?:\s+(.*))?$""",RegexOption.DOT_MATCHES_ALL).matchEntire(s.trim())!!.groupValues[1]; val m=nc.matchEntire(rest)?.destructured; val got=Netcat.parse(s); val p=m?.component2()?.toIntOrNull()?.takeIf{ it in 1..65535 }
      if(p==null) assertTrue(s,got is NcCommand.Invalid) else if(got is NcCommand.Request){ ok++; assertEquals(m.component1().removeSurrounding("[","]"),got.host); assertEquals(p,got.port); assertArrayEquals(s,Netcat.unescape(m.component3()),got.payload) } else fail(s) }
    repeat(3000){ val s=(0 until r.nextInt(400)).joinToString(""){ if(r.nextInt(4)==0) "\uD83D\uDE00".repeat(r.nextInt(400)) else if(r.nextBoolean()) "가".repeat(r.nextInt(300))+" " else "x".repeat(r.nextInt(200))+(if(r.nextBoolean()) "\n" else "") }; val c=textChunks(s); assertEquals(s,c.joinToString("")); assertTrue(c.all{ it.length<=8000 && (it.isEmpty() || !it.last().isHighSurrogate()) }) }
    println("SAME lines=$n codes=$codes nc=$ok heads=$heads"); assertTrue(codes>20000&&ok>2000) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SaveFail:UiBase() {
  private fun stored()=java.io.File(r.activity.filesDir,"sessions")
  /** 폴더 자리에 파일을 두면 저장 공간이 없을 때처럼 저장이 실패한다. */
  @Test fun full(){ ready(); val dir=stored(); dir.deleteRecursively(); dir.writeText("x"); fun files()=dir.listFiles().orEmpty().filter{ it.name.endsWith(".json") }
    send("저장 하나"); wait{ vm.streamingSessionId==null && vm.current.messages.size>=2 }; assertNull(vm.alert); r.mainClock.advanceTimeBy(4000); org.robolectric.shadows.ShadowLooper.idleMainLooper(4,java.util.concurrent.TimeUnit.SECONDS); wait{ vm.alert!=null }; assertTrue(vm.alert!!.message,"저장하지 못했습니다" in vm.alert!!.message)
    val first=vm.current.id; r.runOnUiThread{ vm.alert=null; vm.newChat() }; dir.delete(); send("저장 둘"); wait{ vm.streamingSessionId==null && vm.current.messages.size>=2 }; wait{ files().size==2 }
    assertTrue(java.io.File(dir,"$first.json").readText().contains("저장 하나")); org.robolectric.shadows.ShadowLooper.idleMainLooper(4,java.util.concurrent.TimeUnit.SECONDS); r.waitForIdle(); assertNull(vm.alert)
    // 돌아오면 다시 저장한다
    dir.deleteRecursively(); dir.writeText("x"); r.runOnUiThread{ vm.renameSession(first,"새 이름") }; Thread.sleep(400); dir.delete(); r.runOnUiThread{ vm.onResume() }; wait{ files().size==1 }; assertTrue("새 이름" in files()[0].readText())
    // 저장하지 못한 채 지운 대화는 되살아나지 않는다
    dir.deleteRecursively(); dir.writeText("x"); r.runOnUiThread{ vm.renameSession(first,"또"); vm.deleteSession(first) }; Thread.sleep(400); dir.delete(); r.runOnUiThread{ vm.onResume() }; Thread.sleep(600); assertTrue("${files()}",files().isEmpty()) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xxhdpi")
class LongText { @get:Rule val r=androidx.compose.ui.test.junit4.createComposeRule()
  @Test fun long(){ val n=400_000; val bad=mutableListOf<String>(); var shown by androidx.compose.runtime.mutableStateOf("시작")
    r.setContent{ NodusTheme{ androidx.compose.foundation.lazy.LazyColumn{ item{ MarkdownText(shown) } } } }
    val all=linkedMapOf("dash" to "-".repeat(n),"space" to "a"+" ".repeat(n)+"b","lead" to " ".repeat(n)+"b","digit" to "7".repeat(n),"digitdot" to "7".repeat(n)+". x","quote" to "> "+"가".repeat(n),"item" to "- "+"가나 ".repeat(n/3),"head" to "# "+"가".repeat(n),"code" to "`"+"a".repeat(n)+"`","bold" to "**"+"a ".repeat(n/2)+"b**","cell" to "|a|b|\n|-|-|\n|"+"x".repeat(n)+"|y|","sep" to "|a|\n|"+"-".repeat(n)+"|","lines" to "가\n".repeat(60_000),"items" to "- 가\n".repeat(3000),"under" to "_".repeat(n),"star" to "*".repeat(n),"url" to "https://"+"a".repeat(n))
    for((k,v) in all){ val t=System.nanoTime(); try{ r.runOnUiThread{ shown=v }; r.waitForIdle() }catch(e:Throwable){ bad+="$k ${e.javaClass.simpleName} ${e.message?.take(150)}"; println("LONG $k BAD ${e.javaClass.simpleName} ${e.message?.take(200)}"); break }; println("LONG $k ${(System.nanoTime()-t)/1_000_000}ms") }
    assertTrue("$bad",bad.isEmpty()) }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xxhdpi")
class LongChat:UiBase() {
  @Test fun code(){ ready(); val chats=ChatViewModel::class.java.getDeclaredField("chats").apply{ isAccessible=true }.get(vm) as com.nodus.app.state.Conversations; val bad=mutableListOf<String>()
    val n=400_000; val all=listOf("code" to ("```c\n"+"a".repeat(n)+"\n```"),"dashcode" to ("```\n"+"- ".repeat(n)+"\n```"),"hex" to ("```asm\n"+"90 ".repeat(n/2)+"\n```"),"ticks" to "`".repeat(n),"tildes" to "~".repeat(n),"open" to ("```c\n"+"가".repeat(n)),"math" to ("\\("+"x+".repeat(n/2)+"\\)"))
    for((k,v) in all){ val t=System.nanoTime(); try{ r.runOnUiThread{ chats.moveToFront(ChatSession(id="long$k",messages=listOf(ChatMessage(role=Role.USER,content="질문"),ChatMessage(role=Role.ASSISTANT,content=v,outputTokens=1)))); vm.openSession("long$k") }; r.waitForIdle() }catch(e:Throwable){ bad+="$k ${e.javaClass.simpleName} ${e.message?.take(150)}"; println("CHAT $k BAD ${e.javaClass.simpleName} ${e.message?.take(200)}"); break }; println("CHAT $k ${(System.nanoTime()-t)/1_000_000}ms") }
    // 추론 과정과 사용자 글, 안내
    for((k,m) in listOf("user" to ChatMessage(role=Role.USER,content="A".repeat(100_000)),"notice" to ChatMessage(role=Role.NOTICE,content="> /nc x 1\n"+"A".repeat(100_000)))) { if(bad.isNotEmpty()) break; val t=System.nanoTime(); try{ r.runOnUiThread{ chats.moveToFront(ChatSession(id="long$k",messages=listOf(m))); vm.openSession("long$k") }; r.waitForIdle() }catch(e:Throwable){ bad+="$k ${e.message?.take(150)}" }; println("CHAT $k ${(System.nanoTime()-t)/1_000_000}ms") }
    assertTrue("$bad",bad.isEmpty()) }
}
