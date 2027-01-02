package com.nodus.app
import com.nodus.app.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
abstract class FixBase:SecBase() { val soft get()=testSshKeys as SoftKeys
  fun never(on:Boolean){ ui{ vm.changeLock{ it.copy(sshNever=on) } } }
  fun auth(user:String)=sh("cat /home/$user/.ssh/authorized_keys | grep -c nodus").trim()
  fun calm(){ var n=0; repeat(400){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); r.waitForIdle(); if (vm.busy||vm.preparing||vm.ssh.working) n=0 else n++; if (n>12) return; Thread.sleep(40) }; throw AssertionError("계속 바쁨") }
  fun state()="키=${soft.map.keys} 자리=${vm.settings.ssh?.keySlot} 서버=${auth(user)} 오류=${vm.ssh.error} ${vm.alert?.message}" }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class FixR:FixBase() { override val user="nui3"
  fun one(){ var seen=""; var slow=0.0; fun conns():Int{ val t=System.nanoTime(); return super.conns().also{ slow=maxOf(slow,(System.nanoTime()-t)/1e6) } };  if(vm.settings.ssh==null) { ready(); register() }; never(true); calm(); go("echo a"); calm(); ui{ ssh("sleep 2; echo done-ok",false) }; try{ wait{ vm.sshSessionId!=null && conns()>0 } }catch(e:Throwable){ println("WAITFAIL slow=$slow id=${vm.sshSessionId} ${last()} ${state()}"); throw e }; Thread.sleep(500); never(false); repeat(10){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(30) }; ui{ vm.lock.screenOff() }; calm(); val t0=System.nanoTime(); while(conns()!=0&&System.nanoTime()-t0<6e9){ if(System.nanoTime()-t0>4e8) seen=""+sh("ps -eo pid,stat,wchan:20,etimes,args | grep 'sshd: $user' | grep -v grep").replace("\n"," / "); Thread.sleep(50) }; println("GONE ${conns()} ${(System.nanoTime()-t0)/1e6} slow=$slow last=$seen"); assertEquals(0,conns()); assertTrue(vm.lock.locked); go("echo b"); calm(); assertTrue(last()+state(),"b" in last()) }
  @Test fun many(){ repeat(30){ one() } } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class FixA:FixBase() { override val user="nui3"
  fun ps()=sh("ps -eo pid,etimes,args | grep 'sshd: $user' | grep -v grep").replace("\n"," / ")
  @get:Rule val nm=org.junit.rules.TestName()
  @Before fun b(){ println("BEFORE ${nm.methodName} ${ps()}") }
  @After fun a(){ println("AFTER ${nm.methodName} locked=${vm.lock.locked} ${ps()}") }
  @Test fun race(){ ready(); register()
    // 키를 바꾸는 동안 명령을 실행해도 키가 하나만 남고 계속 접속된다
    repeat(4){ i-> never(true); calm(); go("echo n$i"); calm(); assertTrue(state()+last(),"n$i" in last()); assertFalse(soft.map[vm.settings.ssh!!.keySlot]!!.guarded)
      never(false); if (i>0) repeat(i*3){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(30) }; ui{ ssh("echo r$i",false) }; calm(); println("$i ${state()} ${last().takeLast(60)}"); assertTrue(state()+last(),"r$i" in last()); assertEquals(state(),1,soft.map.size); assertEquals(state(),setOf(vm.settings.ssh!!.keySlot),soft.map.keys.toSet()); assertTrue(soft.map.values.single().guarded); assertEquals(state(),"1",auth(user)); ui{ vm.alert=null } } }
  @Test fun running(){ ready(); register(); never(true); calm(); go("echo a"); calm()
    // 실행 중에 잠금 설정을 바꿔도 명령은 끝까지 돌고, 그 뒤에 연결이 끊겨 다음에 새 키로 접속한다
    ui{ ssh("sleep 2; echo done-ok",false) }; wait{ vm.sshSessionId!=null && conns()>0 }; Thread.sleep(500); never(false); repeat(10){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(30) }; ui{ vm.lock.screenOff() }; calm(); println(last()+state()); assertTrue(last(),"done-ok" in last()); val t0=System.nanoTime(); while(conns()!=0&&System.nanoTime()-t0<6e9) Thread.sleep(50); println("GONE ${conns()} ${(System.nanoTime()-t0)/1e6} "+sh("ps -eo pid,etimes,args | grep 'sshd: $user' | grep -v grep")); assertEquals(0,conns()); go("echo b"); calm(); assertTrue(last()+state(),"b" in last()); assertTrue(state(),soft.map.values.single().guarded) }
  @Test fun typed(){ ready(); register(); ui{ vm.lock.screenOff(); vm.screen=Screen.CHAT }
    // 인증하는 동안 새로 쓴 글은 지워지지 않는다
    val g=kotlinx.coroutines.CompletableDeferred<Boolean>(); testAuth.gate=g; ui{ vm.input="/ssh echo t1"; vm.send(); vm.approve(vm.approval!!) }; wait{ testAuth.asked.size==2 }; ui{ vm.input="새로 쓴 글" }; g.complete(true); calm(); assertTrue(last(),"t1" in last()); assertEquals("새로 쓴 글",vm.input); testAuth.gate=null
    ui{ vm.input="/ssh echo t2"; vm.send(); vm.approve(vm.approval!!) }; calm(); assertTrue("t2" in last()); assertEquals("",vm.input) }
  @Test fun unlockWhileRunning(){ ready(); register(); go("echo a")
    // 명령이 도는 동안에도 잠금은 바로 풀린다
    ui{ ssh("sleep 4; echo long",false) }; wait{ vm.sshSessionId!=null }; Thread.sleep(500); ui{ vm.lock.screenOff() }; val t=System.nanoTime(); ui{ vm.unlock() }; wait{ !vm.lock.locked }; assertTrue((System.nanoTime()-t)/1e9<2.5); calm(); assertTrue(last(),"long" in last()) }
  @Test fun stopWhileRenewing(){ ready(); register()
    // 키를 바꾸는 중에 중단하면 명령이 실행되지 않고, 그 뒤로도 계속 접속된다
    for (d in listOf(0,40,80,120,140,160,180,200,230,260,320,400,500)) { never(true); calm(); go("echo a"); calm(); testAuth.pass=false; never(false); calm(); testAuth.pass=true; sh("rm -f /home/$user/nodus/s.txt"); ui{ vm.lock.screenOff(); vm.lock.lock() }
      testAuth.pass=true; ui{ vm.alert=null; ssh("sleep 0.6; echo x >> s.txt",false) }; val until=System.nanoTime()+d*1_000_000L; while(System.nanoTime()<until){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(5) }; ui{ vm.stop() }; calm(); Thread.sleep(900); assertEquals("$d ${state()}","",sh("cat /home/$user/nodus/s.txt 2>/dev/null")); go("echo again$d"); calm(); assertTrue("$d ${state()} ${last()}","again$d" in last()); Thread.sleep(300); assertEquals("$d 주인 없는 연결 ${ps()}",1,sh("ps -eo args | grep -c '^sshd: $user .priv' || true").toInt()) } }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class FixB:FixBase() { override val user="nui4"
  @Test fun detach(){ ready(); val f=java.io.File(r.activity.cacheDir,"note.txt").apply{ writeText("ATTACHED-BODY") }; ui{ vm.attach(listOf(android.net.Uri.fromFile(f))) }; wait{ vm.pending.size==1 && !vm.preparing }
    ui{ vm.input="SLOWCOMP 긴 글을 자세히 설명해 주시면 정말 감사하겠습니다 0x401156 ".repeat(40); vm.compressAndSend() }; wait{ vm.compressing }; ui{ vm.detach(vm.pending.single()) }; calm(); println("보낸 첨부=${vm.current.messages.first().attachments.map{it.name}}"); assertTrue("ATTACHED-BODY" in posts().last()); assertTrue(vm.pending.isEmpty())
    ui{ vm.attach(listOf(android.net.Uri.fromFile(f))) }; wait{ vm.pending.size==1 && !vm.preparing }; ui{ vm.detach(vm.pending.single()) }; assertTrue(vm.pending.isEmpty()) }
}
// Wed Dec 23 11:22:41 UTC 2026
