package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File
import java.time.LocalDate
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34])
class SetupUnit {
  fun sh(c:String,vararg env:Pair<String,String>):Pair<Int,String>{ val p=ProcessBuilder(c.split("\u0000")).redirectErrorStream(true).apply{ environment().putAll(env) }.start(); val o=p.inputStream.readBytes().decodeToString(); return p.waitFor() to o }
  @Test fun address(){ val a=ServerSetup::address
    assertEquals(ServerSetup.Address("nodus","100.64.0.1",null),a("NODUS nodus@100.64.0.1\n")); assertEquals(ServerSetup.Address("a-b","h.ts.net","2222"),a("ssh a-b@h.ts.net:2222")); assertEquals(ServerSetup.Address("u","fd7a:115c:a1e0::1","22"),a("ssh://u@[fd7a:115c:a1e0::1]:22/"))
    listOf("100.64.0.1","h","u@","@h","u@h x","u@fe80::1","a@b@c","u@h:123456","").forEach{ assertNull(it,a(it)) } }
  @Test fun tailnet(){ listOf("100.64.0.0","100.127.255.255","100.100.1.2","fd7a:115c:a1e0::53","FD7A:115C:A1E0:ab12::1%tun0","pc.tail1234.ts.net").forEach{ assertTrue(it,Tailnet.isAddress(it)) }
    listOf("100.63.255.255","100.128.0.0","100.64.0","100.64.0.256","10.0.0.1","fd7a:115c:a1e1::1","ts.net","pc.ts.net.evil.com","","100.64.0.1.2").forEach{ assertFalse(it,Tailnet.isAddress(it)) }; assertNotNull(TailnetState.connected()) }
  /** 가짜 패키지 관리자와 tailscale로 붙여 넣는 명령을 실제 셸에서 돌린다. */
  @Test fun command(){ for(shell in listOf("bash","dash")) for(pm in listOf("apt-get","dnf","pacman")) for(ts in listOf(true,false)) for(up in listOf(true,false)) {
      val d=java.nio.file.Files.createTempDirectory("stub").toFile(); val log=File(d,"log"); fun stub(n:String,b:String)=File(d,n).apply{ writeText("#!/bin/bash\n$b\n"); setExecutable(true) }
      listOf(pm,"systemctl").forEach{ stub(it,"echo $it \"\$@\" >> $log; [ \"\$1\" != update ]") }; stub("sudo","echo SUDO >> $log; \"\$@\""); stub("id","[ \"\$1\" = -u ] && echo 1000 || echo hacker"); stub("ssh-keygen","echo 256 SHA256:x \$2; [[ \$2 != *rsa* ]]")
      stub("ip","echo '1.1.1.1 via 10.0.0.1 dev eth0 src 10.0.0.7 uid 0'"); stub("curl","echo 'cp $d/ts.off $d/tailscale'"); File(d,"ts.off").apply{ writeText("#!/bin/bash\ncase \$1 in status) [ -e $d/up ];; up) echo tailscale up >> ${log}; touch $d/up;; ip) echo 100.99.0.5;; esac\n"); setExecutable(true) }
      if(up){ File(d,"ts.off").copyTo(File(d,"tailscale")).setExecutable(true); File(d,"up").writeText("") }
      listOf("bash","sh","sed","cp","touch","cat").forEach{ n-> val real=listOf("/usr/bin/$n","/bin/$n").first{ File(it).exists() }; ProcessBuilder("ln","-s",real,"$d/$n").start().waitFor() }
      val (code,out)=sh(listOf("/usr/bin/$shell","-c",ServerSetup.command(ts)).joinToString("\u0000"),"PATH" to d.path); val l=log.readText(); val name="$shell $pm $ts $up\n$out\n$l"
      assertEquals(name,0,code); assertEquals(name,if(ts) "NODUS hacker@100.99.0.5" else "NODUS hacker@10.0.0.7",out.trim().lines().last()); assertTrue(name,"$pm " in l && "gdb" in l && "systemctl enable --now ssh" in l); assertEquals(name,ts&&!up,"tailscale up" in l); assertTrue(name,"ecdsa" in out && "rsa" in out); assertNotNull(ServerSetup.address(out.trim().lines().last())); d.deleteRecursively() }
    assertFalse("#" in ServerSetup.command(true)); println(ServerSetup.command(true)) }
  @Test fun checkup(){ val a=ServerSetup.checkup("NODUS-READY uid=0 missing=,strace,python3,evil;rm pm=pacman free=1024 used=12 tailscale=on expiry=2027-03-01")
    assertEquals(ServerSetup.Checkup(true,listOf("strace","python3"),"sudo pacman -S --needed strace python",1024,12,true,LocalDate.of(2027,3,1)),a); val b=ServerSetup.checkup("NODUS-READY uid=1000 missing= pm=apt-get free= used= tailscale=no expiry="); assertEquals(ServerSetup.Checkup(false,emptyList(),null,null,null,null,null),b)
    assertEquals("sudo apt-get install -y gdb binutils",ServerSetup.checkup("x missing=,gdb,objdump pm=apt-get").install); assertNull(ServerSetup.checkup("x missing=,gdb pm=").install); assertEquals("512KB",ServerSetup.size(512)); assertEquals("1.5GB",ServerSetup.size(1572864)) }
  @Test fun folder(){ assertEquals("part1-1dc4dcb3",Pieces.folder(0,"1dc4dcb3-07f7-500e")); assertEquals("part2-arm",Pieces.folder(1,"';a rm")); assertEquals("part3-",Pieces.folder(2,"가/..")); Ssh.runScript(0,Pieces.folder(2,"")); listOf("a b","../x","-p","","a;b").forEach{ try{ Ssh.runScript(0,it); fail(it) }catch(e:IllegalArgumentException){} } }
  @Test fun budget(){
    val m={ p:Int,o:Int -> ChatMessage(role=Role.ASSISTANT,content="x",promptTokens=p,outputTokens=o) }
    val w=Parallel(pieces=listOf(Piece(title="a",started=true,turns=listOf(m(20000,1000))),Piece(title="b")),tokens=50000,earlierTokens=10000)
    assertFalse(TokenBudget.isTight(w,0,Int.MAX_VALUE,listOf(0))); assertFalse(TokenBudget.isTight(w,72000,900,listOf(0))); assertTrue(TokenBudget.isTight(w,72000,1000,listOf(0))); assertEquals(150L,TokenBudget.of(m(100,50)){ error("x") }); assertEquals(30L,TokenBudget.of(ChatMessage(role=Role.ASSISTANT,content="",outputTokens=10)){ 20 }); assertEquals(0L,TokenBudget.of(ChatMessage(role=Role.ASSISTANT,content="",error="e")){ 20 }) }
  @Test fun saved(){ val w=Parallel(pieces=listOf(Piece(title="a",task="a",done=true)),goals=listOf(Goal("g")),hints=listOf("이것도"),tokens=5_000_000_000,earlierTokens=7,capped=true); val s=ChatSession(title="t",messages=listOf(ChatMessage(role=Role.USER,content="q"),ChatMessage(role=Role.ASSISTANT,content="a",parallel=w)))
    val b=Backup.importJson(Backup.exportJson(listOf(s),Personalization())).sessions.single().messages.last().parallel!!; assertEquals(listOf(w.hints,w.tokens,w.earlierTokens,w.capped),listOf(b.hints,b.tokens,b.earlierTokens,b.capped)); assertEquals(80000,com.google.gson.Gson().fromJson("{}",AppSettings::class.java).parallelRequest) }
  @Test fun news(){ val w=Parallel(pieces=listOf(Piece(title="a"),Piece(title="b")),goals=listOf(Goal("g")),hints=listOf("포트는 빼","또")); assertTrue("- 또" in Planner.news(w,0,0,emptySet(),1)!! && "포트는" !in Planner.news(w,0,0,emptySet(),1)!!); assertNull(Planner.news(w,0,0,emptySet(),2)); assertTrue("[Instructions the user added later]\n- 포트는 빼\n- 또" in Planner.report(listOf(ChatMessage(role=Role.USER,content="q")),w,setOf()))
    val long=ChatMessage(role=Role.ASSISTANT,content="x".repeat(9000)); assertTrue(Pieces.shortened(long).content.length in 2000..2100) }
}
/** 실제 sshd에서 조각의 폴더와 서버 점검 */
class PartReal:SshRealBase() { override val users=listOf("nui26")
  val U="nui26"; val D="/home/nui26"
  @Test fun parts()=runBlocking<Unit>{ val s=c.findHostKey("127.0.0.1",2201,U); c.enroll(s,key,PW); sh("rm -rf $D/nodus/part*"); val l=c.c.open(s,key,key.begin())
    fun go(cmd:String,p:String?)=runBlocking{ val o=Excerpt(); l.runFreely(cmd,p,o::add) to o.text() }
    assertEquals(0 to "$D/nodus\n",go("pwd",null)); assertEquals(0 to "$D/nodus/part1-ab\n",go("pwd",'p'+"art1-ab"))
    // 같은 이름에 동시에 써도 섞이지 않는다
    coroutineScope{ (1..8).map{ i-> async(Dispatchers.IO){ go("for n in 1 2 3 4 5; do echo w$i >> out.txt; sleep 0.1; done; cat out.txt","part$i-zz") } }.awaitAll().forEachIndexed{ i,r-> assertEquals(0 to "w${i+1}\n".repeat(5),r) } }
    // 폴더를 링크로 바꿔치기하면 따라가지 않는다
    sh("su $U -s /bin/bash -c 'ln -s /tmp $D/nodus/part9-zz; touch $D/nodus/part8-file'"); assertTrue("폴더를 만들지 못" in err{ l.runFreely("pwd","part9-zz"){} }); assertTrue("폴더를 만들지 못" in err{ l.runFreely("pwd","part8-file"){} })
    // 함께 쓰는 것은 잠그고 바꾼다
    val r=coroutineScope{ (1..6).map{ i-> async(Dispatchers.IO){ go("flock -w 600 -o ../.nodus.lock bash -c 'n=\$(cat ../cnt 2>/dev/null || echo 0); sleep 0.2; echo \$((n+1)) > ../cnt'","part$i-zz") } }.awaitAll() }; println(r); assertEquals("6",sh("cat $D/nodus/cnt")); sh("rm -f $D/nodus/cnt $D/nodus/.nodus.lock")
    val u=l.checkup(); println("CHECK $u"); assertFalse(u.root); assertEquals("apt",if(u.install==null) "apt" else u.install!!.split(' ')[1].removeSuffix("-get")); assertTrue(u.freeKb!!>0 && u.usedKb!!>0); assertNull(u.tailscale); assertFalse("gdb" in u.missing); withContext(Dispatchers.IO){ l.close() } }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class NewA:PlanBase() { override val user="nui23"
  fun start(t:String,b:String="위험을 알고 실행"){ draft(t); r.onNodeWithText(b).performClick(); wait{ vm.busy } }
  fun all(){ open(3); register(); ui{ vm.screen=Screen.CHAT; vm.updateSettings{ it.copy(parallelAll=true) } }; autoOn() }
  @Test fun tokens(){ all()
    // 한도에 가까워지면 도는 명령은 끝까지 두고, 새 일 없이 마무리한 뒤 합친다
    ui{ vm.updateSettings{ it.copy(parallelTokens=17000) } }; clear(); val n=posts().size; start("KEYt1 "+first("k",task("IDa WCMD{{sleep 5; echo done >> ../auto.txt|||echo a2 >> ../auto.txt|||echo a3 >> ../auto.txt|||echo a4 >> ../auto.txt|||echo a5 >> ../auto.txt|||echo a6 >> ../auto.txt|||echo a7 >> ../auto.txt|||echo a8 >> ../auto.txt}}"),task("IDb WCMD{{echo b1 >> ../auto.txt|||echo b2 >> ../auto.txt|||echo b3 >> ../auto.txt|||echo b4 >> ../auto.txt|||echo b5 >> ../auto.txt|||echo b6 >> ../auto.txt|||echo b7 >> ../auto.txt|||echo b8 >> ../auto.txt}}"),task("IDc 뒤","1"))+step(1)); fin(); show()
    val w=work(); println("TOK ${w.tokens} capped=${w.capped} ${w.pieces.map{ it.answer.content.take(40)+"|"+it.answer.error+"|"+it.turns.size }}\n${f()}"); assertTrue(w.capped); assertTrue("도는 명령은 끝났다","done" in f()); assertTrue(w.merged); assertTrue(w.pieces.any{ "WRAPPED" in it.answer.content }); assertTrue(w.tokens<17000); assertTrue(wk(n).any{ "[Token limit]" in it }); assertFalse("대화에 남지 않는다",w.pieces.any{ p-> p.turns.any{ "[Token limit]" in it.content } })
    assertFalse("a8" in f() && "b8" in f()); r.onNodeWithText("토큰 한도에 닿아 하던 일을",substring=true).assertExists(); shot("Q1capped")
    // 이어서 하면 새로 센다
    ui{ vm.updateSettings{ it.copy(parallelTokens=0) } }; val left=w.pieces.count{it.failed}; if(left>0) r.onNodeWithText("못 끝낸 조각",substring=true).performScrollTo().performClick() else r.onNodeWithText("이어서 계획하기").performScrollTo().performClick(); wait{ vm.parallelDraft!=null }; r.onNodeWithText("위험을 알고 실행").performClick(); wait{ vm.busy }; fin(); show(); assertFalse(work().capped); assertTrue(work().earlierTokens==w.tokens && work().tokens>w.tokens) }
  @Test fun hint(){ all()
    clear(); val n=posts().size; start("KEYt2 "+first("k",task("IDa WCMD{{sleep 4|||sleep 6|||echo fin >> ../auto.txt}}"))+step(0)+step(1)+step(2,done=true,met=true,ev="1")); flow{ work().pieces[0].turns.isNotEmpty() }
    r.onNodeWithText("도는 중에 지시 더하기").performScrollTo().performTextInput("포트 80은 빼 ghp_"+"aB3d".repeat(9)); shot("Q2hint"); r.onNodeWithText("보내기").performClick(); r.waitForIdle(); assertEquals(1,work().hints.size); assertFalse("aB3d" in work().hints[0]); fin(); show()
    assertTrue("일하는 조각이 받는다",wk(n).any{ "[The user added instructions" in it && "포트 80은 빼" in it }); assertTrue("Planner가 받는다",rp(n).any{ "[Instructions the user added later]" in it && "포트 80은 빼" in it }); assertTrue(posts().drop(n).none{ "aB3daB3d" in it }); assertTrue(posts().last().contains("[Added later by the user]")); assertNull(vm.alert); assertEquals(false,vm.canHint(vm.current.messages.last())); r.onNodeWithText("도는 중에 지시 더하기").assertDoesNotExist(); assertTrue(vm.hintParallel(vm.current.messages.last(),"늦음").not()) }
  @Test fun folders(){ all(); sh("rm -rf /home/$user/nodus/part*")
    val n=posts().size; start("KEYt3 "+first("k",task("IDa WCMD{{echo A > same.txt; sleep 2; cat same.txt; pwd}}"),task("IDb WCMD{{echo B > same.txt; sleep 2; cat same.txt; pwd}}"))+step(2,done=true,met=true,ev="1")); fin(); show(); val id=vm.current.messages.last().id.take(8)
    assertEquals("A\nB",sh("cat /home/$user/nodus/part1-$id/same.txt /home/$user/nodus/part2-$id/same.txt")); assertTrue(work().pieces[0].turns.any{ "part1-$id" in it.content && "\nA\n" in it.content }); assertTrue(wk(n).all{ "starts in your own folder, ~/nodus/part" in it && "never by name" in it }); clear(); say("AUTOC:pwd >> auto.txt"); assertEquals("한 대화의 자동 실행은 그대로","/home/$user/nodus",f()) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class NewB:PlanBase() { override val user="nui24"
  fun clip()=(r.activity.getSystemService(android.content.ClipboardManager::class.java)).primaryClip?.getItemAt(0)?.text.toString()
  @Test fun guide(){ ready(); ui{ vm.setSshEnabled(true); vm.screen=Screen.SETTINGS }; r.waitForIdle(); val app=org.robolectric.Shadows.shadowOf(r.activity)
    r.onNodeWithText("서버 준비 도우미").performScrollTo().performClick(); r.waitForIdle(); shot("Q3guide"); r.onAllNodesWithText("명령 복사")[0].performScrollTo().performClick(); assertEquals(ServerSetup.command(true),clip()); r.onNodeWithText("이 기기: Tailscale 없음").performScrollTo().assertExists(); shot("Q4guide"); r.onNodeWithText("Tailscale 설치").performScrollTo().performClick(); r.waitForIdle(); assertTrue("com.tailscale.ipn" in app.nextStartedActivity.dataString!!)
    r.onNodeWithText("PC로 보내기").performScrollTo().performClick(); assertEquals(android.content.Intent.ACTION_CHOOSER,app.nextStartedActivity.action); r.onNodeWithText("같은 Wi-Fi에서만").performScrollTo().performClick(); r.waitForIdle(); r.onNodeWithText("2. 나온 값을 아래에 적기").assertExists(); r.onNodeWithText("이 기기: Tailscale 없음").assertDoesNotExist()
    r.onNodeWithText("잘 안 될 때").performScrollTo().performClick(); r.waitForIdle(); shot("Q5trouble"); r.onNodeWithText("준비 도우미 접기").performScrollTo().performClick()
    r.onNodeWithText("서버 주소").performScrollTo().performTextInput("NODUS $user@127.0.0.1:2201"); r.waitForIdle(); r.onNode(hasText("127.0.0.1") and hasSetTextAction()).assertExists(); r.onNode(hasText(user) and hasSetTextAction()).assertExists(); r.onNode(hasText("2201") and hasSetTextAction()).assertExists(); shot("Q6filled")
    register(); r.waitForIdle(); r.onNodeWithText("서버 점검").performScrollTo().performClick(); wait{ vm.ssh.checkup!=null && !vm.ssh.working }; r.waitForIdle(); shot("Q7check"); r.onNodeWithText("남은 공간",substring=true).assertExists(); ui{ vm.screen=Screen.CHAT }; r.waitForIdle(); assertNull(vm.ssh.checkup)
    ui{ vm.screen=Screen.SETTINGS; vm.updateSettings{ it.copy(parallel=true) } }; r.waitForIdle(); r.onNodeWithText("작업 하나에 쓸 토큰").performScrollTo(); shot("Q8tokens"); r.onAllNodesWithText("300K")[0].performScrollTo().performClick(); r.onNodeWithText("40K").performScrollTo().performClick(); assertEquals(300000,vm.settings.parallelTokens); assertEquals(40000,vm.settings.parallelRequest) }
  @Test fun off(){ ready(); ui{ vm.setSshEnabled(true); vm.screen=Screen.SETTINGS }; r.waitForIdle(); val e=SshClient(1500); val m=runBlocking{ try{ e.findHostKey("100.64.0.9",22,"x"); "" }catch(x:SshException){ x.message!! } }; println("OFF $m"); val k=runBlocking{ try{ e.findHostKey("127.0.0.1",1,"x"); "" }catch(x:SshException){ x.message!! } }; assertTrue(k,"거부" in k)
    val t=com.jcraft.jsch.JSchException("timeout: socket is not established"); assertTrue("이 기기의 Tailscale이 꺼져" in SshClient.explain(t,"100.64.0.9").message!!); assertTrue("시간 안에" in SshClient.explain(t,"192.168.0.2").message!!); assertTrue("거부" in SshClient.explain(java.net.ConnectException("Connection refused"),"100.64.0.9").message!!) }
}

/** 압축이 기다림 없이 끝나도 중단 버튼이 답변을 멈춘다 */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class StopSure:SecBase() { override val user="nui27"
  @Test fun quick(){ ready(); ui{ vm.input="압축 하나"; vm.compressAndSend() }; var seen:Boolean?=null; wait{ if(vm.streamingSessionId!=null && seen==null) seen=org.robolectric.util.ReflectionHelpers.getField<kotlinx.coroutines.Job>(org.robolectric.util.ReflectionHelpers.getField<com.nodus.app.state.ActiveWork>(vm,"work"),"job").isActive; seen!=null }; println("NOTE "+vm.current.messages.map{it.content.take(60)}); assertTrue("streaming but job is dead",seen!!); r.onNodeWithContentDescription("중단").performClick(); val t=System.currentTimeMillis(); while(System.currentTimeMillis()-t<700){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(20) }; assertFalse(vm.busy); assertEquals(ChatMessage.STOPPED,vm.current.messages.last().error) }
  @Test fun click(){ ready(); val key="ghp_"+"aB3d".repeat(9); type("압축 $key"); ui{ vm.compressAndSend() }; wait{ vm.secretQuestion!=null }; act("가리고 보내기").performClick(); var seen:Boolean?=null; wait{ if(vm.streamingSessionId!=null && seen==null) seen=org.robolectric.util.ReflectionHelpers.getField<kotlinx.coroutines.Job>(org.robolectric.util.ReflectionHelpers.getField<com.nodus.app.state.ActiveWork>(vm,"work"),"job").isActive; seen!=null }; println("NOTE "+vm.current.messages.map{it.content.take(60)}); assertTrue("streaming but job is dead",seen!!) }
}
