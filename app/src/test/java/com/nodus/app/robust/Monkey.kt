package com.nodus.app
import android.net.Uri
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.mockPort
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
abstract class Monkey(val salt:Int) {
  val app get()=ApplicationProvider.getApplicationContext<android.app.Application>()
  val main get()=Shadows.shadowOf(android.os.Looper.getMainLooper())
  lateinit var vm:ChatViewModel
  var owner=androidx.lifecycle.ViewModelStore()
  fun kill(){ owner.clear(); idle(100); Thread.sleep(200); idle() }
  fun idle(ms:Long=0){ Snapshot.sendApplyNotifications(); if(ms>0) main.idleFor(ms,TimeUnit.MILLISECONDS) else main.idle() }
  fun until(what:String,limit:Long=20000,c:()->Boolean){ val end=System.currentTimeMillis()+limit; while(!c()){ idle(20); Thread.sleep(3); if(System.currentTimeMillis()>end) fail("stuck: $what") } }
  val dir get()=File(app.filesDir,"sessions"); val att get()=File(app.filesDir,"attachments")
  val temps=mutableSetOf<String>()
  fun refs(s:List<ChatSession>)=s.flatMap{it.messages.flatMap{m->m.attachments}}
  fun fresh(r:Random)=File(app.cacheDir,"f${r.nextInt()}.txt").apply{ writeText("file ${r.nextInt()}") }
  fun check(){ val c=vm.current; if(c.temporary) temps+=c.id
    assertEquals("dup session",vm.sessions.size,vm.sessions.map{it.id}.toSet().size)
    for(s in vm.sessions+c){ val ids=s.messages.flatMap{it.pages.map{p->p.id}}; assertEquals("dup msg",ids.size,ids.toSet().size); s.messages.forEach{ assertTrue("index",it.versionIndex in 0..it.versions.size) } }
    val u=vm.usage; assertTrue("usage $u",u.today.isFinite()&&u.total.isFinite()&&u.today>=0&&u.total>=0)
    vm.balance?.let{ assertTrue("balance",it.remaining.isFinite()) }
    (refs(vm.sessions+c).filter{it.name!="missing"}+vm.pending.filter{it.name!="missing"}).forEach{ assertTrue("lost attachment ${it.name}",File(att,it.id).exists()) }
    assertTrue("two temps",vm.sessions.count{it.temporary}<=1); vm.sessions.filter{it.temporary}.forEach{ assertEquals("temp not current",c.id,it.id) } }
  fun drained(){ vm.stop(); until("busy"){ !vm.busy }; until("prep"){ !vm.preparing }; idle(20000); Thread.sleep(250); idle(20000); Thread.sleep(250); idle(); vm.saveDrafts(); Thread.sleep(150); check()
    val disk=dir.listFiles().orEmpty().filter{it.name.endsWith(".json")}.associate{ it.name.removeSuffix(".json") to Backup.decodeSession(it.readText()) }
    val mem=vm.sessions.filter{!it.temporary}.associateBy{it.id}; assertEquals("disk ids",mem.keys,disk.keys); mem.forEach{(k,v)->assertEquals("disk content",v,disk[k])}
    temps.forEach{ assertFalse("temp on disk",File(dir,"$it.json").exists()) }
    val d=File(app.filesDir,"drafts.json").takeIf{it.exists()}?.readText().orEmpty(); assertFalse("temp in drafts","TMPSECRET" in d); assertFalse("temp on disk text",dir.listFiles().orEmpty().any{"TMPSECRET" in it.readText()})
    val used=(refs(vm.sessions+vm.current)+vm.pending).map{it.id}.toSet(); assertEquals("orphans",emptySet<String>(),att.listFiles().orEmpty().map{it.name}.toSet()-used) }
  @Test fun run(){
    val trace=ArrayDeque<String>(); val seed=(System.getProperty("seed")?.toLong() ?: System.nanoTime())+salt*7919L; val r=Random(seed); val end=System.currentTimeMillis()+(System.getProperty("ms")?.toLong()?:40000L); var n=0; var fails=0; val seen=mutableSetOf<String>()
    fun boot(){ kill(); vm=ChatViewModel(app); owner=androidx.lifecycle.ViewModelStore().also{ it.put("v",vm) }; until("catalog"){ vm.catalog.size>100 && !vm.loadingModels }; vm.updateSettings{ it.copy(apiKey="GOODKEY",primaryModel="openai/gpt-4o-mini",fallbackModel="deepseek/deepseek-r1-0528",githubToken="GHTOK",githubRepo="o/r") }; until("drafts"){ idle(20); true }; Thread.sleep(200); idle() }
    boot()
    while(System.currentTimeMillis()<end){ try{
      repeat(60){ val s=vm.sessions; val c=vm.current; val t=if(c.temporary)"TMPSECRET " else ""; val op=r.nextInt(46); val name:String
        fun go(x:String,f:()->Unit){ trace+="$x"; if(trace.size>40) trace.removeFirst(); f() }
        when(op){
          0,1,2,3,4->go("send"){ vm.input=t+listOf("hi","refuse","long","THINKLEN","ONCE","BADCOST","BADCOST","RJCT","SRCH","SRCH CUT","SRCH NOTOOL","SRCH LOCKED").random(r); if(vm.input==t+"refuse"||t.isEmpty()&&r.nextBoolean()) vm.input=vm.input.removePrefix(t); vm.send() }
          5->go("compress"){ vm.input=t+"긴 글을 자세히 설명해 주시면 정말 감사하겠습니다 0x401156 ".repeat(20); vm.compressAndSend() }
          6->go("analyze"){ vm.input=t+"Segfault"; vm.analyzeInput() }
          7,8->go("new"){ vm.newChat() }
          9->go("temp"){ vm.newChat(true) }
          10,11->if(s.isNotEmpty()) go("open"){ vm.openSession(s.random(r).id) }
          12->if(s.isNotEmpty()) go("delete"){ vm.deleteSession(s.random(r).id) }
          13,14->c.messages.filter{it.role==Role.USER}.randomOrNull(r)?.let{ go("branch"){ vm.branchFrom(it) } }
          15,16->c.messages.filter{it.versions.isNotEmpty()}.randomOrNull(r)?.let{ go("version"){ vm.showVersion(it,r.nextInt(-1,it.pages.size+1)) } }
          17,18->go("regen"){ vm.regenerate() }
          19->go("escalate"){ vm.escalate(listOf("anthropic/claude-opus-5.6","none/x").random(r)) }
          20,21->go("continue"){ vm.continueAnswer() }
          22,23->go("stop"){ vm.stop() }
          24,25->go("attach"){ vm.attach(List(1+r.nextInt(2)){ _->Uri.fromFile(if(r.nextInt(5)==0) File("/none") else fresh(r)) }) }
          26->vm.pending.randomOrNull(r)?.let{ go("detach"){ vm.detach(it) } }
          27,28->go("artifact"){ vm.openArtifact(Segment.Code("c",t+"int a${r.nextInt(3)};",true)); if(r.nextBoolean()) vm.artifact!!.insert("$t/*e${r.nextInt()}*/") }
          29->go("closeArt"){ vm.closeArtifact() }
          30->go("artToChat"){ vm.artifact?.let{ a-> if(r.nextInt(3)==0) a.insert("x".repeat(20001)) }; vm.attachArtifactToChat() }
          31->go("whitelist"){ vm.updateSettings{ it.copy(sshWhitelistMode=listOf("OFF","WARN","BLOCK").random(r)) } }
          32->go("settings"){ vm.updateSettings{ it.copy(language=listOf("AUTO","KO","EN").random(r),dataPolicy=listOf("ANY","NO_TRAINING","NO_RETENTION").random(r),webSearch=listOf("OFF","AUTO","ALWAYS").random(r),autoFallback=r.nextBoolean(),budgetLock=r.nextInt(6)==0,totalLimit=1000.0,dailyLimit=0.0,apiKey=if(r.nextInt(8)==0)"BAD" else "GOODKEY",primaryModel=listOf("openai/gpt-4o-mini","anthropic/claude-opus-5.6","anthropic/claude-mythos-5.2").random(r),anthropicKey=if(r.nextBoolean())"sk-ant-GOOD" else "") } }
          33->if(s.isNotEmpty()) go("pin"){ vm.togglePin(s.random(r).id); vm.renameSession(s.random(r).id,"n${r.nextInt()}") }
          34->go("export"){ val f=File(app.cacheDir,"b.json"); vm.exportBackup(Uri.fromFile(f),false) }
          35->go("import"){ val f=File(app.cacheDir,"i.json"); val v=ChatMessage(id="v",role=Role.ASSISTANT,content="v",outputTokens=1); f.writeText(Backup.exportJson(listOf(ChatSession(id="imp${r.nextInt(3)}",title="i",messages=listOf(ChatMessage(id="a",content="q",attachments=listOf(Attachment(name="missing"))),ChatMessage(id="b",role=Role.ASSISTANT,content="b",outputTokens=1,versions=listOf(v,v.copy(id="v2")),versionIndex=1)),updatedAt=System.currentTimeMillis())),Personalization())); org.robolectric.Shadows.shadowOf(app.contentResolver).registerInputStream(Uri.fromFile(f),f.inputStream()); vm.importBackup(Uri.fromFile(f)) }
          36->go("drafts"){ vm.saveDrafts() }
          37->go("lock"){ vm.lock.lock() }
          38->go("shared"){ vm.receiveShared(if(vm.current.temporary)"TMPSECRET s" else "shared",if(r.nextBoolean()) listOf(Uri.fromFile(fresh(r))) else emptyList()) }
          39->go("nc"){ vm.input=t+"/nc"; vm.input="/nc 127.0.0.1 $mockPort ${t}x"; vm.send() }
          40->go("hex"){ vm.input="/hex 55"; vm.send(); vm.input=(if(r.nextBoolean()) "/기억해 " else "")+"m"; if(vm.input.startsWith("/")) vm.send() }
          41->go("free"){ vm.updateSettings{ it.copy(primaryModel="prime-intellect/intellect-4:free") } }
          42->go("repo"){ vm.openRepoFile(RepoFile(RepoLink("o/r","main","src/win.c","SHA"),"int m;")); if(r.nextBoolean()) vm.artifact!!.insert("ed") ; if(r.nextBoolean()) vm.pushArtifact() }
          43->go("askRepo"){ vm.askAboutRepoFile(RepoFile(RepoLink("o/r","main","src/a.c","S${r.nextInt()}"),"int k;")) }
          44->go("resume"){ vm.onResume(); vm.refreshModels(true) }
          45->go("resetUsage"){ vm.resetTodayUsage(); if(r.nextBoolean()) vm.resetTotalUsage() }
        }
        n++; if(vm.alert!=null) vm.alert=null; check()
        when(r.nextInt(5)){0->{};1,2->idle();3->{ idle(100); Thread.sleep(r.nextLong(30)); idle() };4->if(r.nextInt(3)==0) run{ val e=System.currentTimeMillis()+2500; while(vm.busy&&System.currentTimeMillis()<e){ idle(20); Thread.sleep(3) } } }
        check()
      }
      drained()
      if(r.nextInt(3)==0){ trace+="RESTART"; val before=vm.sessions.filter{!it.temporary}.associateBy{it.id}; val inTemp=vm.current.temporary; if(inTemp) vm.newChat(); vm.saveDrafts(); Thread.sleep(150); val input=vm.input; val pend=vm.pending; boot(); until("reload"){ vm.sessions.size==before.size }; vm.sessions.forEach{ assertEquals("reload",before[it.id],it) }; if(!inTemp){ until("input"){ vm.input==input }; assertEquals("pending",pend.filter{it.name!="missing"},vm.pending) } }
    }catch(e:Throwable){ val k="${e.javaClass.simpleName} ${e.message?.take(60)?.replace(Regex("[0-9a-f-]{8,}|\\d+"),"#")} ${e.stackTrace.firstOrNull{it.className.startsWith("com.nodus")&&!it.className.contains("Monkey")}}"; fails++; if(seen.add(k)&&seen.size<12) println("MONKEY FAIL seed=$seed n=$n $k :: ${e.message?.take(700)} :: ${trace.takeLast(14)}\n${e.stackTrace.filter{it.className.startsWith("com.nodus")}.take(6)}"); app.filesDir.listFiles()?.forEach{it.deleteRecursively()}; temps.clear(); trace.clear(); try{ vm.stop(); idle(500); kill(); app.filesDir.listFiles()?.forEach{it.deleteRecursively()}; boot() }catch(x:Throwable){ println("MONKEY BOOT $x"); return } } }
    println("MONKEY salt=$salt seed=$seed ops=$n fails=$fails distinct=${seen.size}")
    if(System.getProperty("strict")!=null) assertEquals(0,fails)
  }
}
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34]) class MonkeyA:Monkey(1)
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34]) class MonkeyB:Monkey(2)
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34]) class MonkeyC:Monkey(3)
