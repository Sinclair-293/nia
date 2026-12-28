package com.nodus.app
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
abstract class SecBase:SshUiBase() {
  var now=android.os.SystemClock.elapsedRealtime()
  @Before fun fresh(){ testAuth.run{ pass=true; available=true; gate=null; asked.clear() }; testClock={ now }; GuardedSpi.refused=0; GuardedSpi.signed=0 }
  fun accepted()=sh("grep -c 'Accepted publickey for $user ' $SSHD/l2201").toInt()
  fun conns()=sh("pgrep -fc 'sshd: $user( |@|$)'").toInt()
  fun ui(b:()->Unit)=r.runOnUiThread(b)
  fun act(t:String)=r.onNode(hasText(t) and hasAnyAncestor(isDialog()))
  fun last()=vm.current.messages.last().content
  fun go(c:String,ask:Boolean=false){ ui{ ssh(c,ask) }
    wait{ vm.sshSessionId==null } }
  fun roots():List<Boolean>{ r.waitForIdle(); return org.robolectric.util.ReflectionHelpers.getField<List<android.view.View>>(org.robolectric.util.ReflectionHelpers.callStaticMethod<Any>(Class.forName("android.view.WindowManagerGlobal"),"getInstance"),"mViews").map{ (it.layoutParams as android.view.WindowManager.LayoutParams).flags and FLAG_SECURE!=0 } }
  fun disk()=vm.getApplication<android.app.Application>().dataDir.walkTopDown().filter{it.isFile}.joinToString("\n"){ it.readText(Charsets.ISO_8859_1) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SshSecLock:SecBase() { override val user="nui9"
  @Test fun lock(){ ready()
    assertTrue(vm.lock.locked)
    assertEquals(LockRules(),vm.lock.rules); register()
    assertEquals(1,testAuth.asked.size)
    assertTrue((testSshKeys as SoftKeys).map["nodus-ssh"]!!.guarded)
    // 인증 한 번으로 연결 하나를 계속 쓴다
    val a=accepted()
    go("echo one")
    go("echo two")
    assertTrue(last(),"two" in last())
    assertEquals(a,accepted())
    assertEquals(1,testAuth.asked.size)
    assertTrue(conns()>0)
    // [공격 1] 인증 없이 SSH 키 쓰기: 화면을 건너뛰고 바로 접속해도 키가 거부한다
    val key=testSshKeys.load("nodus-ssh")!!
    val srv=vm.settings.ssh!!
    try{ kotlinx.coroutines.runBlocking{ com.nodus.app.net.SshClient().open(srv,key,key.begin()) }; fail() }catch(e:com.nodus.app.net.SshException){ println("1: ${e.message}") }
    assertTrue(GuardedSpi.refused>=1)
    assertEquals(a,accepted())
    // 잠기면 연결을 끊고, 인증을 거절하면 접속하지 않는다
    ui{ vm.lock.screenOff() }
    assertTrue(vm.lock.locked); Thread.sleep(700)
    assertEquals(0,conns())
    testAuth.pass=false
    val n=vm.current.messages.size
    go("echo three")
    assertEquals(a,accepted())
    assertEquals(n,vm.current.messages.size)
    assertNull(vm.alert)
    assertTrue(vm.lock.locked)
    assertTrue(vm.sshLog.entries.none{ "three" in it.command })
    testAuth.pass=true
    go("echo four")
    assertTrue("four" in last())
    assertEquals(a+1,accepted())
    // [공격 2] 시간이 지난 뒤 재인증 없이 접속하기
    fun relock(name:String,b:()->Unit){ val q=testAuth.asked.size
    val c=accepted(); ui(b)
    r.waitForIdle()
    assertTrue(name,vm.lock.locked)
    testAuth.pass=false
    go("echo $name")
    assertEquals(name,c,accepted())
    assertEquals(name,q+1,testAuth.asked.size)
    testAuth.pass=true
    go("echo $name")
    assertTrue(last(),name in last())
    assertEquals(c+1,accepted()) }
    relock("idle"){ now+=300_000; vm.lock.touch() }
    relock("away"){ vm.lock.leave(); now+=120_000; vm.lock.back() }
    relock("screen"){ vm.lock.screenOff() }
    // 만지지 않고 타이머만으로도 잠긴다. 아직 안 됐으면 잠기지 않는다
    ui{ now+=299_000; vm.lock.touch(); now+=100_000; vm.lock.leave(); now+=119_000; vm.lock.back() }
    assertFalse(vm.lock.locked)
    // 앱을 벗어난 채로 돌아오지 않아도 타이머가 끊는다
    ui{ vm.changeLock{ it.copy(leaveSeconds=0) } }
    wait{ vm.lock.rules.leaveSeconds==0 }
    val q0=testAuth.asked.size
    ui{ vm.lock.leave() }
    assertTrue(vm.lock.locked); Thread.sleep(700)
    assertEquals(0,conns())
    ui{ vm.lock.back() }
    assertEquals(q0,testAuth.asked.size)
    // 실행 중에 잠기면 화면만 바로 가리고, 끝난 뒤에 끊는다. 새 명령은 받지 않는다
    go("true")
    ui{ ssh("echo SLOWMARK; sleep 2; echo end",false) }
    wait{ "SLOWMARK" in last() }
    assertTrue(conns()>0)
    ui{ vm.lock.screenOff() }
    r.waitForIdle()
    r.onAllNodes(hasText("SLOWMARK",substring=true)).assertCountEquals(0)
    assertTrue(r.onAllNodesWithText("인증하고 보기").fetchSemanticsNodes().isNotEmpty()); shot("L1cover")
    assertTrue(conns()>0)
    val m=vm.current.messages.size
    ui{ ssh("echo sneaky",false) }
    assertEquals(m,vm.current.messages.size)
    wait{ vm.sshSessionId==null }
    assertTrue(last(),"end\n종료 코드 0" in last()); Thread.sleep(700)
    assertEquals(0,conns())
    r.onAllNodesWithText("인증하고 보기").onFirst().performScrollTo().performClick()
    wait{ !vm.lock.locked }
    r.waitForIdle(); shot("L1b"); r.onAllNodesWithText("인증하고 보기").assertCountEquals(0)
    assertTrue(r.onAllNodes(hasText("> /ssh echo",substring=true)).fetchSemanticsNodes().isNotEmpty())
    // 잠금을 푸는 인증을 접속에 그대로 쓴다
    val q=testAuth.asked.size
    go("echo same")
    assertEquals(q,testAuth.asked.size)
    // 인증을 기다리는 사이 화면이 꺼지면 풀리지 않는다
    ui{ vm.lock.screenOff() }
    val g=kotlinx.coroutines.CompletableDeferred<Boolean>()
    testAuth.gate=g
    ui{ vm.lock.leave(); vm.unlock() }; g.complete(true)
    testAuth.gate=null
    ui{ vm.lock.screenOff() }; Thread.sleep(1300)
    r.waitForIdle()
    assertTrue(vm.lock.locked)
    ui{ vm.lock.back() }
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SshSecOff:SecBase() { override val user="nui3"
  @Test fun turnOff(){ ready(); register()
    val a0=vm.settings.ssh!!
    // [공격 3] 인증 없이 잠금 끄기
    testAuth.pass=false; for (e in listOf<(LockRules)->LockRules>({it.copy(sshNever=true)},{it.copy(idleSeconds=900)},{it.copy(leaveSeconds=300)},{it.copy(sshNever=true,leaveSeconds=0)})) { val q=testAuth.asked.size
    ui{ vm.changeLock(e) }
    r.waitForIdle()
    wait{ testAuth.asked.size==q+1 }
    assertEquals(LockRules(),vm.lock.rules) }
    val prefs=PrefsStore(vm.getApplication())
    assertEquals(LockRules(),prefs.lock)
    // 조이는 것은 묻지 않는다
    val q=testAuth.asked.size
    ui{ vm.changeLock{ it.copy(idleSeconds=60) } }
    wait{ vm.lock.rules.idleSeconds==60 }
    assertEquals(q,testAuth.asked.size)
    ui{ vm.changeLock{ it.copy(idleSeconds=300) } }
    wait{ testAuth.asked.size==q+1 }
    assertEquals(60,vm.lock.rules.idleSeconds)
    testAuth.pass=true
    ui{ vm.changeLock{ it.copy(idleSeconds=300) } }
    wait{ vm.lock.rules.idleSeconds==300 }
    // 백업에 잠금 설정을 넣어도 바뀌지 않는다
    val evil="""{"format":"nodus-backup","version":1,"lock":{"sshNever":true,"blockCapture":false},"settings":{"sshNever":true},"personalization":{"lock":{"sshNever":true}},"sessions":[]}"""
    val f=File(r.activity.cacheDir,"b.json").apply{ writeText(evil) }
    val c=ChatViewModel::class.java.declaredFields.first{ it.type.simpleName=="BackupTool" }.apply{ isAccessible=true }.get(vm) as com.nodus.app.state.BackupTool
    ui{ c.import(android.net.Uri.fromFile(f)){ emptySet() } }
    wait{ vm.alert!=null }; println(vm.alert!!.message)
    ui{ vm.alert=null }
    assertEquals(LockRules(),vm.lock.rules)
    assertEquals(LockRules(),prefs.lock)
    // 설정 화면: 경고 창, 취소, 바깥 누르기, 동의
    r.onNodeWithContentDescription("설정").performClick()
    val tg=isToggleable() and hasAnySibling(hasText("SSH 잠그지 않음"))
    r.onAllNodes(tg).onFirst().performScrollTo(); shot("L2settings")
    r.onAllNodes(tg).onFirst().performClick(); shot("L3warn")
    act("잠금 풀린 기기를 든 사람은 누구나 서버에서 명령을 실행할 수 있습니다.").assertExists()
    act("취소").performClick()
    assertFalse(vm.lock.rules.sshNever)
    r.onAllNodes(tg).onFirst().performClick()
    r.onNode(isDialog()).assertExists()
    ui{ org.robolectric.shadows.ShadowDialog.getLatestDialog().let{ (it as? androidx.activity.ComponentDialog)?.onBackPressedDispatcher?.onBackPressed() } }
    r.waitForIdle()
    r.onNode(isDialog()).assertDoesNotExist()
    assertFalse(vm.lock.rules.sshNever)
    r.onAllNodes(tg).onFirst().performClick()
    act("이해했고 잠그지 않음").performClick()
    wait{ vm.lock.rules.sshNever }
    r.onAllNodes(hasText("잠금 꺼짐",substring=true)).assertCountEquals(1); shot("L4off")
    r.onNodeWithText("실행 기록").performScrollTo(); shot("L4b")
    // 다음 접속에서 키가 바뀌고, 그 뒤로는 묻지 않으며 명령마다 끊는다
    val x=testAuth.asked.size
    go("echo swap")
    assertTrue(last(),"swap" in last())
    assertEquals(x+1,testAuth.asked.size)
    val s=vm.settings.ssh!!
    assertNotEquals(a0.keySlot,s.keySlot)
    val k=(testSshKeys as SoftKeys).map
    assertEquals(setOf(s.keySlot),k.keys.toSet())
    assertFalse(k[s.keySlot]!!.guarded)
    assertEquals("1",sh("grep -c nodus /home/$user/.ssh/authorized_keys"))
    assertTrue(k[s.keySlot]!!.encoded in sh("cat /home/$user/.ssh/authorized_keys"))
    val n=accepted()
    go("echo free")
    assertEquals(x+1,testAuth.asked.size)
    assertEquals(n+1,accepted()); Thread.sleep(600)
    assertEquals(0,conns())
    // 잠그지 않아도 허용은 받아야 한다: 직접 입력도 창이 뜬다
    ui{ vm.requestSsh("echo typed",false,typed=true) }
    assertNotNull(vm.approval)
    assertFalse(vm.busy)
    ui{ vm.decline() }
    // 다시 잠그면 바로 인증이 필요한 키로 바뀐다
    r.onAllNodes(tg).onFirst().performScrollTo().performClick()
    wait{ !vm.lock.rules.sshNever && !vm.ssh.working && vm.settings.ssh!!.keySlot==a0.keySlot }
    assertTrue(k[a0.keySlot]!!.guarded)
    assertEquals(1,k.size)
    assertEquals("1",sh("grep -c nodus /home/$user/.ssh/authorized_keys"))
    assertNull(vm.ssh.error)
    // 화면 잠금이 없는 기기
    ui{ vm.lock.screenOff()
    testAuth.available=false; vm.lock.back() }
    r.onNodeWithText("화면 잠금 설정 열기").performScrollTo().assertExists(); shot("L5nolock")
    val z=accepted()
    go("echo no")
    assertEquals(z,accepted())
    assertTrue(vm.alert!!.message.contains("화면 잠금"))
    ui{ vm.alert=null }
    testAuth.available=true
    ui{ vm.lock.back() }
    // 키가 무효가 되어도 죽지 않고 다시 등록하라고 알린다
    (testSshKeys as SoftKeys).dead=true
    go("echo dead"); println(vm.alert!!.message)
    assertTrue("다시 등록" in vm.alert!!.message)
    ui{ vm.alert=null; vm.unlock() }
    wait{ !vm.lock.locked }; (testSshKeys as SoftKeys).dead=false
    // 켜고 끈 설정이 앱을 다시 열어도 그대로이고, 처음에는 잠겨 있다
    var again:ChatViewModel?=null
    ui{ again=ChatViewModel(r.activity.application) }
    assertEquals(vm.lock.rules,again!!.lock.rules)
    assertTrue(again!!.lock.locked)
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SshSecSwap:SecBase() { override val user="nui4"
  @Test fun failedSwap(){ ready(); register()
    ui{ vm.changeLock{ it.copy(sshNever=true) } }
    wait{ vm.lock.rules.sshNever }
    // 새 키를 등록하지 못하면 옛 키를 그대로 쓴다
    sh("mv /home/$user/nodus /home/$user/nodus9; ln -s / /home/$user/nodus")
    go("echo a")
    assertTrue(last(),"심볼릭" in last())
    assertEquals("nodus-ssh",vm.settings.ssh!!.keySlot)
    assertTrue((testSshKeys as SoftKeys).map["nodus-ssh"]!!.guarded)
    sh("rm /home/$user/nodus; mv /home/$user/nodus9 /home/$user/nodus")
    go("echo b")
    assertTrue(last(),"\nb\n" in last())
    assertEquals("nodus-ssh-2",vm.settings.ssh!!.keySlot)
    assertEquals("1",sh("grep -c nodus /home/$user/.ssh/authorized_keys"))
    // '잠그지 않음'과 앱 전체 잠금을 함께 켠 뒤 기기의 화면 잠금을 없애도 SSH를 쓸 수 있다
    ui{ vm.changeLock{ it.copy(wholeApp=true) } }
    wait{ vm.lock.rules.wholeApp }
    ui{ vm.lock.screenOff() }; assertTrue(vm.lock.locked && vm.lock.appCovered)
    testAuth.available=false
    ui{ vm.lock.leave(); vm.lock.back() }; assertFalse(vm.lock.appCovered)
    go("echo c")
    assertTrue(last(),"\nc\n" in last())
    testAuth.available=true
    ui{ vm.changeLock{ it.copy(wholeApp=false) } }
    wait{ !vm.lock.rules.wholeApp }
    // 삭제하면 서버에서도 지운다
    ui{ vm.ssh.remove() }
    wait{ vm.settings.ssh==null && !vm.ssh.working }
    assertNull(vm.alert)
    assertEquals("",sh("cat /home/$user/.ssh/authorized_keys"))
    assertTrue((testSshKeys as SoftKeys).map.isEmpty())
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SshSecApp:SecBase() { override val user="nui5"
  @Test fun wholeApp(){ ready()
    ui{ vm.changeLock{ it.copy(wholeApp=true) } }
    wait{ vm.lock.rules.wholeApp }
    assertFalse(vm.lock.appCovered && !vm.lock.locked)
    ui{ vm.unlock() }
    wait{ !vm.lock.locked }
    send("비밀이야기")
    wait{ vm.streamingSessionId==null && vm.current.messages.size>=2 }
    testAuth.pass=false
    ui{ vm.alert=Alert("경고창"); vm.lock.screenOff() }
    r.waitForIdle(); shot("L6app")
    r.onAllNodesWithText("Caerbannog 잠김").assertCountEquals(2)
    r.onNodeWithText("경고창").assertDoesNotExist()
    assertTrue(roots().toString(),roots().all{it})
    val q=testAuth.asked.size
    assertTrue("$q",q>=1)
    act("잠금 해제").performClick()
    r.waitForIdle()
    wait{ testAuth.asked.size==q+1 }
    assertTrue(vm.lock.appCovered)
    testAuth.pass=true
    act("잠금 해제").performClick()
    wait{ !vm.lock.appCovered }
    r.onNodeWithText("Caerbannog 잠김").assertDoesNotExist()
    r.onNodeWithText("경고창").assertExists()
    ui{ vm.alert=null }
    testAuth.pass=false
    ui{ vm.changeLock{ it.copy(wholeApp=false) } }
    r.waitForIdle(); Thread.sleep(200)
    assertTrue(vm.lock.rules.wholeApp)
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SshSecAsk:SecBase() { override val user="nui6"
  val KEY="sk-or-v1-"+"a1b2c3d4".repeat(8)
  @Test fun approve(){ ready(); register()
    val a=accepted()
    // 위험한 명령: 창, 색, 취소, 뒤로
    val c="cd /tmp && rm -rf ./nothing_here\necho done_mark"
    ui{ vm.requestSsh(c,true) }
    assertNotNull(vm.approval)
    assertFalse(vm.busy); idle(700); shot("K1danger")
    r.onNodeWithText("위험한 명령을 실행할까요?").assertExists()
    act("위험을 알고 실행").assertIsEnabled()
    r.onNode(hasText("폴더를 통째로",substring=true) and hasAnyAncestor(isDialog())).assertExists()
    r.onNode(hasText("↵",substring=true) and hasAnyAncestor(isDialog())).assertExists()
    assertFalse(r.onAllNodes(hasText("안전합니다",substring=true)).fetchSemanticsNodes().isNotEmpty())
    val cb=act("취소").fetchSemanticsNode().boundsInRoot
    val gb=act("위험을 알고 실행").fetchSemanticsNode().boundsInRoot; println("gap ${(gb.left-cb.right)/2}dp h=${gb.height/2}dp $cb $gb")
    assertTrue(gb.left-cb.right>=32 || gb.top-cb.bottom>=16)
    act("취소").performClick()
    assertNull(vm.approval)
    assertEquals(1,vm.current.messages.size.coerceAtLeast(1))
    ui{ vm.requestSsh(c,true) }
    r.waitForIdle()
    ui{ (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }
    r.waitForIdle()
    assertNull(vm.approval)
    assertFalse(vm.busy)
    // [공격 4] 허용 뒤 명령 바꿔치기: 옛 창으로는 실행되지 않고, 한 번 허용으로 두 번 실행되지 않는다
    ui{ vm.requestSsh("echo FIRST > f1; rm -r x1",false) }
    val old=vm.approval!!
    ui{ vm.requestSsh("echo SECOND > f2; rm -r x2",false) }
    ui{ vm.approve(old) }
    assertFalse(vm.busy)
    assertNotNull(vm.approval)
    val new=vm.approval!!
    assertEquals("echo SECOND > f2; rm -r x2",new.command)
    ui{ vm.approve(new); vm.approve(new); vm.approve(old) }
    wait{ vm.sshSessionId==null }
    ui{ vm.approve(new) }
    assertFalse(vm.busy)
    assertEquals("f2",sh("cd /home/$user/nodus; ls f1 f2 2>/dev/null"))
    assertEquals(1,vm.sshLog.entries.count{ "SECOND" in it.command })
    // 서버를 바꾸면 이미 떠 있던 허용은 쓸 수 없다
    ui{ vm.requestSsh("echo T; rm -r y",false) }
    val t=vm.approval!!
    val real=vm.settings.ssh!!
    ui{ vm.updateSettings{ it.copy(ssh=real.copy(host="10.0.0.9")) }; vm.approve(t) }
    assertFalse(vm.busy)
    ui{ vm.updateSettings{ it.copy(ssh=real) } }
    // 잠기면 떠 있던 창도 사라진다
    ui{ vm.requestSsh("rm -r z",false); vm.lock.screenOff() }
    assertNull(vm.approval)
    // 답변 속 명령과 실행한 명령이 같은지 서버에서 확인한다
    val w="printf '%s' 'a  b\t\"q\" \$HOME `x`' > f3"
    ui{ vm.requestSsh(w,false,typed=true) }
    assertEquals(w,vm.approval!!.command)
    ui{ vm.approve(vm.approval!!) }
    wait{ vm.sshSessionId==null }
    assertEquals("a  b\t\"q\" \$HOME `x`",sh("cat /home/$user/nodus/f3"))
    // [공격 5] 숨은 문자가 든 명령
    for (h in listOf("\u200b","\u202e","\u00a0","\r","\u001b[8m","\ufeff")) { ui{ vm.requestSsh("echo a${h}b",false,typed=true) }
    assertNull(vm.approval)
    assertFalse(vm.busy)
    assertNotNull(vm.alert)
    ui{ vm.alert=null } }
    // 기록: 비밀은 가리고 출력은 없다. 임시 대화는 기록하지 않는다
    go("echo OUTMARK\$((40+2)); TOKEN=hunter2; echo $KEY >/dev/null; exit 7")
    val e=vm.sshLog.entries.first(); println(e)
    assertEquals(7,e.code)
    assertFalse(KEY in e.command||"hunter2" in e.command)
    assertEquals("$user@127.0.0.1:2201",e.server); Thread.sleep(400)
    val f=File(vm.getApplication<android.app.Application>().noBackupFilesDir,"ssh-log.json")
    assertTrue(f.exists())
    assertFalse("OUTMARK42" in f.readText()||KEY in f.readText())
    val n=vm.sshLog.entries.size
    ui{ vm.newChat(temporary=true) }
    assertTrue(vm.current.temporary)
    go("echo tempcmd")
    assertTrue("tempcmd" in last())
    assertEquals(n,vm.sshLog.entries.size); Thread.sleep(300)
    assertFalse("tempcmd" in f.readText())
    ui{ vm.screen=Screen.SSH_LOG }
    r.waitForIdle(); shot("K2log")
    r.onAllNodesWithText("종료 코드 7").assertCountEquals(1)
    r.onNodeWithText("모두 지우기").performClick(); shot("K3clear")
    act("취소").performClick()
    assertEquals(n,vm.sshLog.entries.size)
    r.onNodeWithText("모두 지우기").performClick()
    act("모두 지우기").performClick()
    assertTrue(vm.sshLog.entries.isEmpty()); Thread.sleep(400)
    assertFalse(f.exists())
    r.onNodeWithText("기록이 없습니다.").assertExists()
    ui{ vm.screen=Screen.CHAT }
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SshSecCap:SecBase() { override val user="nui7"
  @Test fun capture(){ ready()
    r.waitForIdle()
    assertEquals(listOf(false),roots())
    ui{ vm.screen=Screen.SETTINGS }
    r.waitForIdle()
    assertEquals(listOf(true),roots())
    ui{ vm.setSshEnabled(true) }
    r.waitForIdle()
    r.onNodeWithText("개인정보 처리·위험 안내 보기").performScrollTo().performClick()
    assertEquals(listOf(true,true),roots())
    r.onNodeWithText("닫기").performClick()
    ui{ vm.screen=Screen.CHAT }
    r.waitForIdle()
    assertEquals(listOf(false),roots()); register()
    ui{ vm.requestSsh("rm -r a",false) }
    r.waitForIdle()
    assertEquals(listOf(true,true),roots())
    ui{ vm.decline() }
    r.waitForIdle()
    assertEquals(listOf(false),roots())
    go("echo hi")
    r.waitForIdle()
    assertEquals(listOf(true),roots())
    r.onNodeWithContentDescription("모드 전환",useUnmergedTree=true).performClick()
    r.waitForIdle(); println("mode sheet ${roots()}")
    assertTrue(roots().all{it})
    ui{ (org.robolectric.shadows.ShadowDialog.getLatestDialog() as? androidx.activity.ComponentDialog)?.onBackPressedDispatcher?.onBackPressed(); vm.newChat() }; idle(800)
    ui{ vm.github.openSheet() }; idle(800); println("github ${roots()}")
    assertTrue(roots().all{it})
    ui{ vm.github.closeSheet() }; idle(800)
    ui{ vm.changeLock{ it.copy(blockCapture=false) } }
    wait{ !vm.lock.rules.blockCapture }
    ui{ vm.screen=Screen.SETTINGS }
    r.waitForIdle()
    assertFalse(roots().first())
  }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SshSecSecret:SecBase() { override val user="nui8"
  val KEY="sk-or-v1-"+"a1b2c3d4".repeat(8)
    val GH="ghp_"+"aB3d".repeat(9)
    val PEM="-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQ\n-----END OPENSSH PRIVATE KEY-----"
  var seen=0
  fun done(n:Int){ wait{ !vm.busy && vm.current.messages.size>seen && vm.current.messages.last().role==com.nodus.app.data.Role.ASSISTANT }; println("THREAD test=${Thread.currentThread().name} main=${android.os.Looper.getMainLooper().thread.name} same=${Thread.currentThread()===android.os.Looper.getMainLooper().thread}"); println("DONE $n was=$seen now=${vm.current.messages.size} busy=${vm.busy} last=${vm.current.messages.last().run{ "$role ${content.length} $error" }} all=${vm.current.messages.map{ it.role.toString()+it.content.take(6) }}"); seen=vm.current.messages.size }
  fun raw()=File(L).readText()
  @Test fun secrets(){ ready()
    r.runOnUiThread{ vm.updateSettings{ it.copy(budgetLock=false) } }
    // [공격 6] 가린 비밀이 요청에 남는지
    val p0=posts().size
    send("이거 봐 $KEY password=hunter2")
    wait{ vm.secretQuestion!=null }; shot("M1secret")
    assertEquals(p0,posts().size)
    assertEquals(0,vm.current.messages.size)
    assertTrue(r.onAllNodes(hasText(KEY,substring=true) and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isEmpty())
    r.onNode(hasText("모든 비밀을 찾지는 못하며",substring=true)).assertExists()
    act("취소").performClick()
    assertTrue(KEY in vm.input)
    assertEquals(p0,posts().size)
    r.onNodeWithContentDescription("전송").performClick()
    wait{ vm.secretQuestion!=null }
    act("가리고 보내기").performClick(); done(2)
    assertEquals("",vm.input)
    assertFalse(KEY in raw()||"hunter2" in raw())
    assertTrue("REDACTED" in posts().last())
    assertFalse(KEY in vm.current.messages[0].content); Thread.sleep(700)
    assertFalse(KEY in disk()||"hunter2" in disk())
    // 다음 질문에서는 다시 묻지 않는다
    send("다음"); done(4)
    assertFalse(KEY in raw())
    // 압축해서 보내기도 압축 모델에 넘기기 전에 묻는다
    type("압축 $GH 0x401156")
    val p1=posts().size
    ui{ vm.compressAndSend() }
    wait{ vm.secretQuestion!=null }
    assertEquals(p1,posts().size)
    act("가리고 보내기").performClick(); done(6)
    assertFalse(GH in raw()); Thread.sleep(500)
    assertFalse(GH in disk())
    // 첨부 파일
    val f=File(r.activity.cacheDir,"id.txt").apply{ writeText("host a\n$PEM\n") }
    ui{ vm.attach(listOf(android.net.Uri.fromFile(f))) }
    wait{ vm.pending.size==1 }; type("파일")
    try{ r.onNodeWithContentDescription("전송").performClick() }catch(e:Throwable){ println("SENDFAIL busy=${vm.busy} preparing=${vm.preparing} secret=${vm.secretQuestion!=null} alert=${vm.alert} locked=${vm.lock.locked} ssh=${vm.sshSessionId} input=${vm.input} n=${vm.current.messages.size} desc="+r.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)).fetchSemanticsNodes().map{ it.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription] }); throw e }
    wait{ vm.secretQuestion!=null }; println(vm.secretQuestion!!.found)
    act("가리고 보내기").performClick(); done(8)
    assertTrue("host a" in posts().last())
    assertFalse("b3BlbnNza" in raw()); f.delete(); Thread.sleep(500)
    assertFalse("b3BlbnNza" in disk())
    assertTrue(vm.pending.isEmpty())
    // 그대로 보내기: 이 메시지는 다시 묻지 않는다. 다시 생성, 이어서
    send("그대로 AKIAIOSFODNN7EXAMPLE")
    wait{ vm.secretQuestion!=null }
    act("그대로 보내기").performClick(); done(10)
    assertTrue("AKIAIOSFODNN7EXAMPLE" in posts().last())
    send("또"); done(12)
    ui{ vm.regenerate() }
    wait{ vm.streamingSessionId==null }
    assertNull(vm.secretQuestion)
    assertFalse(logcat())
    // 앱을 다시 열어 예전 대화에 남은 비밀을 보내려 하면 다시 묻고, 가리면 대화에서도 사라진다
    var again:ChatViewModel?=null
    val id=vm.current.id; Thread.sleep(600)
    ui{ again=ChatViewModel(r.activity.application) }
    val v2=again!!
    wait{ v2.sessions.any{it.id==id} && v2.catalog.isNotEmpty() }
    ui{ v2.openSession(id); v2.input="질문" }
    wait{ v2.current.id==id }
    val p2=posts().size
    ui{ v2.send() }
    wait{ v2.secretQuestion!=null }; println(v2.secretQuestion!!.found)
    assertEquals(p2,posts().size)
    ui{ v2.answerSecrets(v2.secretQuestion!!,true) }
    wait{ v2.streamingSessionId==null && posts().size>p2 }
    assertFalse("AKIAIOSFODNN7EXAMPLE" in posts().last())
    assertTrue(v2.current.messages.none{ it.role==com.nodus.app.data.Role.USER && "AKIAIOS" in it.content })
  }
  fun logcat()=org.robolectric.shadows.ShadowLog.getLogs().any{ KEY in it.msg || "hunter2" in it.msg || GH in it.msg }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class SshSecOut:SecBase() { override val user="nui10"
  val KEY="sk-or-v1-"+"a1b2c3d4".repeat(8); fun raw()=File(L).readText()
  @Test fun output(){ ready()
    r.runOnUiThread{ vm.updateSettings{ it.copy(budgetLock=false) } }; register()
    // 명령 출력에 든 비밀은 자동으로 보낼 때도 멈춘다
    sh("echo 'DB_PASSWORD=hunter2 $KEY' > /home/$user/nodus/env; chown $user /home/$user/nodus/env")
    val p=posts().size
    ui{ ssh("cat env",true) }
    wait{ vm.secretQuestion!=null }
    assertEquals(p,posts().size)
    act("취소").performClick()
    r.waitForIdle()
    assertEquals(p,posts().size)
    r.onNodeWithText("AI에게 보내기").performScrollTo().performClick()
    wait{ vm.secretQuestion!=null }
    act("가리고 보내기").performClick()
    wait{ vm.streamingSessionId==null && posts().size==p+1 }
    assertFalse(KEY in raw()||"hunter2" in raw())
    assertTrue("REDACTED" in posts().last()); Thread.sleep(600)
    assertFalse(KEY in disk())
    // 붙여 넣은 에러 로그
    type("Traceback\nValueError: token=hunter3 at x")
    val q=posts().size
    ui{ vm.analyzeInput() }
    wait{ vm.secretQuestion!=null }
    assertEquals(q,posts().size)
    ui{ vm.cancelSecrets() }
  }
}
// 1
// 2
// d1
// d2
// d3
// d4
// d5
