package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.state.*
import androidx.compose.ui.test.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.util.ReflectionHelpers as RH
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Perf56:UiBase() {
  private fun out(i:Int)=buildString{ append("> /ssh cat log$i\n--- 출력 ---\n"); var j=0; while(length<16000) append("10:$j host$i sshd: Accepted publickey for user$j from 10.0.$i.$j port ${20000+j}\n").also{ j++ } }
  private fun ui(f:()->Unit)=r.runOnUiThread{ f() }
  @Test fun run(){ ready(); val chats=RH.getField<Conversations>(vm,"chats")
    for(n in listOf(4,40)) for(turns in listOf(0,30)) {
      val pieces=(0 until n).map{ p-> Piece(title="일 $p",task="할 일 $p",model="openai/gpt-4o-mini",turns=(0 until turns).map{ t-> if(t%2==0) ChatMessage(role=Role.ASSISTANT,content="다음 명령\n```ssh\ncat log$t\n```") else ChatMessage(role=Role.NOTICE,content=out(t)) },answer=ChatMessage(role=Role.ASSISTANT,model="openai/gpt-4o-mini",content="시작")) }
      val msg=ChatMessage(role=Role.ASSISTANT,content="",parallel=Parallel(pieces=pieces,limit=n,goals=listOf(Goal("목표"))))
      val s=ChatSession(messages=listOf(ChatMessage(role=Role.USER,content="요청"),msg))
      ui{ val l=chats.list+s; Conversations::class.java.getDeclaredMethod("setList",List::class.java).apply{isAccessible=true}.invoke(chats,l); chats.open(s.id); RH.getField<ActiveWork>(vm,"work").streamingSessionId=s.id }
      r.waitForIdle()
      fun step(k:Int){ val id=pieces[k%n].answer.id; ui{ chats.replaceMessage(s.id,msg.id){ it.copy(parallel=it.parallel!!.update(id){ a-> a.copy(content=a.content+" 단어$k 0x$k") }) } }; r.waitForIdle() }
      repeat(60){ step(it) }
      val t=System.nanoTime(); repeat(120){ step(it) }; println("PERF ui n=$n turns=$turns ${(System.nanoTime()-t)/120_000}us/step")
      val t2=System.nanoTime(); ui{ repeat(120){ k-> val id=pieces[k%n].answer.id; chats.replaceMessage(s.id,msg.id){ it.copy(parallel=it.parallel!!.update(id){ a-> a.copy(content=a.content+"x") }) } } }; println("PERF state n=$n turns=$turns ${(System.nanoTime()-t2)/120_000}us/change"); r.waitForIdle()
      ui{ RH.getField<ActiveWork>(vm,"work").streamingSessionId=null }
    } }
}
