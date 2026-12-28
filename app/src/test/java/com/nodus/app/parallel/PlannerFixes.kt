package com.nodus.app
import android.app.Application
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

class FixUnit {
  val msgs=listOf(ChatMessage(role=Role.USER,content="q"))
  fun ok(t:String,vararg o:String)=Piece(t,t,answer=ChatMessage(role=Role.ASSISTANT,content="r $t"),done=true,turns=o.map{ ChatMessage(role=Role.NOTICE,content=Ssh.report("cmd 0xbad1",it,"끝")) })
  val w=Parallel(pieces=listOf(ok("a"),ok("b","win 0x401999"),Piece("c","c")),goals=listOf(Goal("g")),facts=listOf(Fact(0,"win은 0x401136"),Fact(0,"8080이 열림")),findings=listOf(Finding(0,"발견","quote",true)),limit=40)
  val map=listOf(Asset("port","22/tcp","sshd","open"),Asset("service","sshd"))
  fun s(fix:String,k:Parallel=w,goals:String="[]")=Planner.step("""{"goals":$goals,"fix":[$fix],"add":[],"done":false}""",k,setOf(2),msgs,map)!!
  @Test fun read(){
    assertEquals(listOf(Correction(Correction.Kind.FACT,0,"win은 0x401136","win은 0x401999",listOf(1))),s("""{"fact":1,"text":"win은 0x401999","evidence":[2]}""").fixes)
    assertTrue("근거 없음",s("""{"fact":1,"text":"win은 0x401999","evidence":[]}""").fixes.isEmpty()); assertTrue("끝나지 않은 조각",s("""{"fact":1,"text":"x","evidence":[3]}""").fixes.isEmpty())
    assertTrue("지어낸 값",s("""{"fact":1,"text":"win은 0x40dead","evidence":[2]}""").fixes.isEmpty()); assertTrue("명령에만 적힌 값",s("""{"fact":1,"text":"0xbad1","evidence":[2]}""").fixes.isEmpty())
    assertEquals("없다는 말은 원래 값을 쓴다",1,s("""{"fact":2,"text":"8080은 닫힘","evidence":[2]}""").fixes.size); assertEquals("",s("""{"fact":"2","text":"","evidence":["2"]}""").fixes.single().text)
    assertTrue(s("""{"fact":9,"text":"x","evidence":[2]},{"task":2,"text":"x","evidence":[2]},{"task":3,"text":"x","evidence":[1]},{"text":"x","evidence":[1]},"x",{"asset":"port 99","text":"","evidence":[1]},{"fact":1,"evidence":[2]}""").fixes.isEmpty())
    assertEquals(listOf(Correction.Kind.TASK,Correction.Kind.ASSET,Correction.Kind.FINDING),s("""{"task":1,"text":"틀림","evidence":[2]},{"asset":"Port 22/TCP","text":"closed","evidence":[2]},{"finding":"F1","text":"","evidence":[2]}""").fixes.map{it.kind})
    val done=w.copy(fixes=s("""{"fact":1,"text":"win은 0x401999","evidence":[2]}""").fixes); assertTrue("같은 정정은 되풀이하지 않는다",s("""{"fact":1,"text":"win은 0x401999","evidence":[2]}""",done).fixes.isEmpty()) }
  @Test fun given(){ val p=listOf(ok("a")); assertEquals(listOf("0x401999"),MergeCheck.check("win은 0x401999 [1]",p,"q",false).added); assertTrue("고친 값은 지어낸 것이 아니다",MergeCheck.check("win은 0x401999 [1]",p,"q",false,"win은 0x401999").added.isEmpty()); assertEquals(listOf("0xdead1"),MergeCheck.check("0xdead1 [1]",p,"q",false,"win은 0x401999").added) }
  @Test fun spread(){ val f=s("""{"fact":1,"text":"win은 0x401999","evidence":[2]},{"finding":1,"text":"","evidence":[2]},{"task":1,"text":"틀림","evidence":[2]}""",goals="""[{"number":1,"met":true,"evidence":[1]}]"""); assertFalse("틀린 발견뿐인 조각은 근거가 아니다",f.goals[0].met)
    val k=w.copy(fixes=f.fixes); val r=Planner.report(msgs,k,setOf(2),map); assertTrue(r,"1. Task 1: win은 0x401136 [WRONG, corrected to: win은 0x401999]" in r && "WRONG, withdrawn by the planner" in r && "Your correction:" in r)
    val n=Planner.news(k,2,2,setOf(0,1),0,1,0)!!; assertTrue(n,"The planner corrected" in n && "0x401999" in n); assertNull(Planner.news(k,2,2,setOf(0,1),0,1,3))
    val m=Planner.message(k.pieces[2],2,k,msgs)!!.content; assertTrue(m,"corrected to: win은 0x401999" in m && "Corrections by the planner" in m); val g=Pieces.mergeRequest("q",k.pieces,k.goals,k.findings,k.fixes); assertTrue(g,"[Corrections" in g && "Right: win은 0x401999" in g)
    val c=ChatSession(messages=listOf(ChatMessage(role=Role.ASSISTANT,parallel=k))); assertEquals(k,Backup.importJson(Backup.exportJson(listOf(c),Personalization())).sessions.single().messages[0].parallel) }
  @Test fun map(){ val fx=s("""{"asset":"port 22/tcp","text":"closed","evidence":[2]},{"asset":"service sshd","text":"","evidence":[2]}""").fixes; assertEquals(listOf(map[0].copy(note="closed")),Evidence.correct(map,fx))
    val k=w.copy(findings=listOf(Finding(0,"22/tcp가 열림","q",true),Finding(0,"거짓","q",true,Verdict.REFUTED),Finding(0,"근거 없음"),Finding(1,"키 ghp_"+"aB3d".repeat(9),"q",true,Verdict.CONFIRMED))); val a=Evidence.anchored(k,map,5); assertEquals(2,a.size); assertEquals("port 22/tcp",a[0].parent); assertFalse("aB3daB3d" in a[1].name); assertTrue("confirmed" in a[1].note)
    assertEquals(map,Evidence.correct(Evidence.merge(map,listOf(Asset("finding","거짓")),9),Evidence.disproved(k))) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class FixC:ArtBase() { override val user="nui25"
  /** 틀린 사실을 Planner가 고치면 도는 조각과 합치는 모델이 받고, 화면에 보인다 */
  @Test fun fix(){ all(); val n=posts().size
    go("KEYx1 "+first("k",task("IDa WCMD{{win은 0x401136~~seq 7001 7003}}"),task("IDb WCMD{{sleep 3; seq 5000 5003}}"),task("IDc WCMD{{sleep 12|||echo c1|||echo c2}}"))
      +"STEP2:"+"""{"goals":[{"number":1,"met":false,"evidence":[]}],"reason":"고침","fix":[{"fact":1,"text":"win은 5002","evidence":[2]},{"fact":1,"text":"0xdeadbeef","evidence":[2]}],"add":[],"done":false}§"""+step(3,done=true,met=true,ev="3")); fin(); show()
    println("FIX "+work().fixes); assertEquals(1,work().fixes.size); assertEquals("win은 5002",work().fixes[0].text); assertTrue("도는 조각이 받는다",wk(n).any{ "IDc" in it && "The planner corrected" in it && "win은 5002" in it }); assertTrue(posts().last{ "turns the results of several workers" in it }.contains("Right: win은 5002")); assertTrue(work().merged); assertNull(vm.alert)
    r.onNodeWithText("Planner가 바로잡은 정보 1개 펼치기").performScrollTo().performClick(); r.waitForIdle(); r.onNodeWithText("win은 5002").performScrollTo().assertExists(); shot("X1fix"); ui{ vm.lock.screenOff() }; r.waitForIdle(); r.onAllNodesWithText("win은 5002").assertCountEquals(0) }
  /** 끝났다고 한 뒤에 늦게 끝난 조각의 결과도 합치는 모델이 받는다 */
  @Test fun late(){ all(); val n=posts().size; go("KEYx2 "+first("k",task("IDa WCMD{{seq 7001 7003}}"),task("IDb WCMD{{sleep 6; echo LATEVAL5002}}"))+step(1,done=true,met=true,ev="1")); fin(); show()
    println("LATE "+work().pieces.map{it.title+"/"+it.ok}+work().plans.map{it.content}); assertEquals("끝났다고 하면 다시 묻지 않는다",1,work().plans.size); assertTrue("돌던 조각은 끝까지 둔다",work().pieces[1].ok); assertTrue(work().merged)
    assertTrue("늦은 결과도 합치는 모델이 받는다",posts().last{ "turns the results of several workers" in it }.contains("LATEVAL5002")) }
  /** 계획을 묻는 사이에 틀림 판정이 나와도 놓치지 않는다 */
  @Test fun race(){ all(); val n=posts().size; go("KEYx3 RSLOW "+first("k",task("IDa WCMD{{seq 7001 7003}} WF{{참 RT<<sleep 3; seq 8000 8002>> RV<<REFUTED::8001>>##7002}}"))+step(1,done=true,met=true,ev="1")+step(2,done=true,met=true,ev="1")); fin(); show()
    println("RACE "+work().goals+work().plans.map{it.content}); assertFalse("틀린 근거로 끝나지 않는다",work().goals[0].met); assertTrue(rp(n).size in 2..3); assertTrue(work().merged) }
}

@RunWith(RobolectricTestRunner::class) @Config(sdk=[34])
class KeepUnit {
  @Test fun awake(){ val c=org.robolectric.Robolectric.buildService(GenerationService::class.java).create().startCommand(0,1); val lock={ org.robolectric.shadows.ShadowPowerManager.getLatestWakeLock() }; assertTrue("도는 동안 CPU를 깨워 둔다",lock().isHeld); c.startCommand(0,2); assertTrue(lock().isHeld)
    val s=c.get(); val m=s.getSystemService(android.app.NotificationManager::class.java); s.onTimeout(1,1); assertTrue(org.robolectric.Shadows.shadowOf(s).isStoppedBySelf); assertTrue(org.robolectric.Shadows.shadowOf(m).allNotifications.any{ "앱을 열면" in it.extras.getString("android.title").orEmpty() || "Open the app" in it.extras.getString("android.title").orEmpty() }); c.destroy(); assertFalse(lock().isHeld) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class KeepUi:ArtBase() { override val user="nui25"; val app get()=RuntimeEnvironment.getApplication()
  @Test fun resume(){ all(); val sh=org.robolectric.Shadows.shadowOf(app); go("KEYz1 "+first("k",task("IDa WCMD{{sleep 8}}"))+step(1,done=true,met=true,ev="1")); wait{ vm.busy }; Thread.sleep(500); r.waitForIdle(); while(sh.nextStartedService!=null){}
    ui{ vm.onResume() }; assertEquals("돌아오면 다시 켠다","com.nodus.app.GenerationService",sh.nextStartedService?.component?.className); fin(); while(sh.nextStartedService!=null){}; ui{ vm.onResume() }; assertNull("할 일이 없으면 켜지 않는다",sh.nextStartedService)
    ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("앱 정보 열기").performScrollTo(); shot("X2battery"); r.onNodeWithText("앱 정보 열기").performClick(); assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,sh.nextStartedActivity?.action) }
}

@RunWith(RobolectricTestRunner::class) @Config(sdk=[34])
class SaveUnit {
  @Test fun burst(){ val app=RuntimeEnvironment.getApplication(); val dir=java.io.File(app.filesDir,"sessions"); val st=SessionStore(app); val big=ChatMessage(role=Role.ASSISTANT,content="가".repeat(1_000_000)); val s=ChatSession(title="t0",messages=listOf(big)); val o=ChatSession(title="other")
    fun until(c:()->Boolean){ val e=System.currentTimeMillis()+30000; while(!c()&&System.currentTimeMillis()<e) Thread.sleep(20); assertTrue(c()) }
    fun read(id:String)=java.io.File(dir,"$id.json").takeIf{it.exists()}?.let{ Backup.decodeSession(it.readText()) }
    val t=System.nanoTime(); (1..300).forEach{ st.save(s.copy(title="t$it")) }; st.save(o); until{ read(s.id)?.title=="t300" && read(o.id)!=null }; val sec=(System.nanoTime()-t)/1e9; println("SAVE 300 x 3MB in $sec s"); assertTrue("$sec",sec<10)
    st.save(s.copy(title="x")); st.delete(s.id); until{ read(s.id)==null }; Thread.sleep(500); assertNull(read(s.id)); st.delete(o.id); st.save(o.copy(title="again")); until{ read(o.id)?.title=="again" }; Thread.sleep(300); assertEquals("again",read(o.id)?.title)
    repeat(50){ i-> st.save(o.copy(title="a$i")); st.delete(o.id); st.save(o.copy(title="b$i")) }; until{ read(o.id)?.title=="b49" }; Thread.sleep(300); assertEquals("b49",read(o.id)?.title); assertFalse(st.unsaved.value) }
}
