package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class PlanD:PlanBase() {
  @Test fun gone(){ open(2)
    // 계획하는 중에 대화를 지워도 종료되지 않고 바로 다시 쓸 수 있다
    begin2("KEYg1 RSLOW "+first("k",task("IDa 바로"),task("IDb PSLEEP3"))+step(1)); flow{ vm.current.messages.last().parallel?.planning==true }; val id=vm.current.id; ui{ vm.deleteSession(id) }; quiet(); Thread.sleep(3000); quiet(); assertTrue(vm.current.messages.isEmpty()); assertFalse(vm.busy)
    begin2("KEYg2 "+first("k",task("IDa 바로"))+step(1,done=true,met=true,ev="1")); fin(); assertTrue(work().merged)
    // 없는 조각이나 자신을 기다린다고 적힌 백업. 서로 기다리는 것은 시작하지 않고 끝낸다
    val s=vm.current; val m=s.messages.last(); val p=m.parallel!!; fun bad(t:String,vararg a:Int)=Piece(title=t,task="$t 바로",model="openai/gpt-4o-mini",done=true,after=a.toList(),answer=ChatMessage(role=Role.ASSISTANT,error="끊김"))
    val broken=s.copy(id="broken",messages=s.messages.dropLast(1)+m.copy(id="mb",parallel=p.copy(merge=null,pieces=listOf(bad("IDx",99,-3,0),bad("IDy",2),bad("IDz",1)),goals=listOf(Goal("g",true,listOf(77))))))
    val back=Backup.importJson(Backup.exportJson(listOf(broken),Personalization())).sessions.single(); assertEquals(listOf(emptyList(),listOf(2),listOf(1)),back.messages.last().parallel!!.pieces.map{it.after})
    val f=java.io.File.createTempFile("bkup",".json"); f.writeText(Backup.exportJson(listOf(broken),Personalization())); ui{ vm.importBackup(android.net.Uri.fromFile(f)) }; wait{ vm.sessions.any{ it.title==s.title && it.messages.lastOrNull()?.parallel?.pieces?.size==3 } }; ui{ vm.alert=null; vm.openSession(vm.sessions.first{ it.messages.lastOrNull()?.parallel?.pieces?.size==3 }.id) }; r.waitForIdle()
    r.onNodeWithText("못 끝낸 조각 3개부터 이어서 하기").performScrollTo().performClick(); wait{ vm.parallelDraft!=null }; r.onNodeWithText("시작").performClick(); wait{ vm.busy }; fin(); show(); assertTrue(work().pieces[0].ok); assertTrue(work().pieces.drop(1).all{ it.done && !it.ok }); assertFalse(vm.busy) }
}
