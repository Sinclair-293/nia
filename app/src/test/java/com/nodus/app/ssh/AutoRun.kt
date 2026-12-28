package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
abstract class AutoBase:SecBase() {
  fun f()=sh("cat /home/$user/nodus/auto.txt 2>/dev/null"); fun clear()=sh("rm -f /home/$user/nodus/auto.txt")
  fun quiet(){ var n=0; repeat(400){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); r.waitForIdle(); if (vm.busy||vm.preparing) n=0 else n++; if (n>12) return; Thread.sleep(40) }; throw AssertionError("계속 바쁨 ${vm.streamingSessionId} ${vm.sshSessionId}") }
  fun say(t:String,then:()->Unit={}){ ui{ vm.newChat(); vm.input=t; vm.send(); then() }; quiet() }
  fun autoOn(){ ui{ vm.changeLock{ it.copy(autoRun=true) } }; wait{ vm.lock.rules.autoRun } }
  fun ran()=vm.current.messages.count{ it.role==Role.NOTICE && "자동 실행" in it.content }
  val tg1=isToggleable() and hasAnySibling(hasText("명령 자동 실행"))
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class AutoA:AutoBase() { override val user="nui"
  @Test fun run(){ ready(); ui{ vm.updateSettings{ it.copy(budgetLock=false) } }
    // SSH를 끈 동안과 서버가 없는 동안에도 보이지만 켤 수 없다
    r.onNodeWithContentDescription("설정").performClick(); r.onNode(tg1).assertIsNotEnabled(); ui{ vm.setSshEnabled(true) }; r.waitForIdle(); r.onNode(tg1).assertIsNotEnabled(); register(); r.waitForIdle()
    // 기본은 꺼짐: 묻기 전에는 실행하지 않는다
    assertFalse(vm.lock.rules.autoRun); ui{ vm.screen=Screen.CHAT }; clear(); say("AUTOC:echo a >> auto.txt"); assertEquals("",f()); assertEquals(2,vm.current.messages.size); assertNull(vm.approval)
    // 켜려면 경고에 동의하고 인증해야 한다
    r.onNodeWithContentDescription("설정").performClick(); r.onNode(tg1).performScrollTo(); shot("Y1off"); r.onNode(tg1).performClick(); shot("Y2warn"); r.onNodeWithText("프롬프트 인젝션",substring=true).assertExists(); r.onNodeWithText("취소").performClick(); assertFalse(vm.lock.rules.autoRun)
    testAuth.pass=false; val n=testAuth.asked.size; r.onNode(tg1).performClick(); r.onNodeWithText("위험을 알고 자동 실행").performClick(); wait{ testAuth.asked.size==n+1 }; quiet(); assertFalse("인증을 거절했는데 켜짐",vm.lock.rules.autoRun); ui{ vm.alert=null }
    testAuth.pass=true; r.onNode(tg1).performClick(); r.onNodeWithText("위험을 알고 자동 실행").performClick(); wait{ vm.lock.rules.autoRun }; r.onNode(tg1).performScrollTo(); shot("Y3on"); r.onNodeWithText("고급 사용자용",substring=true).assertExists(); r.onNodeWithText("계속 묻습니다",substring=true).assertDoesNotExist(); r.onNodeWithText("위험한 명령도 묻지 않음").assertDoesNotExist()
    r.onNodeWithContentDescription("뒤로").performClick(); r.waitForIdle(); r.onNodeWithText("매우 위험 · 모든 SSH 명령 자동 실행 중").assertExists(); shot("Y4banner")
    // 묻지 않고 실행하고 출력을 AI에게 보낸 뒤 멈춘다
    clear(); val p=posts().size; say("AUTOC:echo b >> auto.txt; echo OUTB"); assertEquals("b",f()); assertEquals(1,ran()); assertEquals(p+2,posts().size); assertTrue("OUTB" in posts().last()); println(vm.current.messages.map{"${it.role}: ${it.content.take(80)}"}); shot("Y5ran"); assertTrue(vm.sshLog.entries.first().auto); r.onNodeWithText("묻지 않고 자동 실행").assertExists()
    // 횟수 제한 없이 이어서 실행하고, 그동안 화면을 켜 두며, 중단하면 바로 멈춘다
    fun awake(v:android.view.View=r.activity.window.decorView):Boolean=v.keepScreenOn||(v is android.view.ViewGroup&&(0 until v.childCount).any{ awake(v.getChildAt(it)) })
    assertFalse(awake()); clear(); ui{ vm.newChat(); vm.input="AUTOC:echo AUTOLOOP0 >> auto.txt; echo AUTOLOOP"; vm.send() }; r.waitUntil(60000){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); f().lines().size>=14 }; r.waitForIdle(); wait{ vm.busy && awake() }; r.onNodeWithContentDescription("중단").performClick(); quiet(); val stopped=f(); assertNull("${vm.alert?.message}",vm.alert); assertTrue("${ran()}",ran()>=14); Thread.sleep(1500); quiet(); assertEquals(stopped,f()); assertFalse(awake()); shot("Y6many"); println("이어서 실행 ${ran()}번")
    // 위험한 명령도 묻지 않는다. 버튼으로 실행할 때는 묻는다
    clear(); sh("touch /home/nui/nodus/victim; chown nui /home/nui/nodus/victim"); say("AUTOC:rm -rf victim; echo d >> auto.txt"); assertEquals("d",f()); assertNull(vm.approval); assertEquals("",sh("ls /home/nui/nodus/victim 2>/dev/null")); assertEquals(1,ran()); clear(); ui{ vm.requestSsh("rm -rf zz; echo q >> auto.txt",true) }; assertTrue(vm.approval!!.dangers.isNotEmpty()); ui{ vm.decline() }; quiet(); assertEquals("",f())
    // 잘린 답변, 명령 둘, 숨은 문자, 다른 언어 블록은 실행하지 않는다
    say("AUTOCUT AUTOC:x"); assertEquals("",f()); say("AUTOC:echo e >> auto.txt\n```\n```nodus-ssh\necho e2 >> auto.txt"); assertEquals("",f()); say("AUTOC:echo e >> auto.txt \u202e"); assertEquals("",f()); assertEquals(0,ran()); assertNull(vm.approval)
    // 화면을 벗어나 있어도 잠기지 않았으면 실행한다
    say("AUTOC:echo f1 >> auto.txt"){ vm.screen=Screen.SETTINGS }; assertEquals("f1",f()); ui{ vm.screen=Screen.CHAT }; clear(); say("AUTOC:echo f3 >> auto.txt"){ vm.visible=false }; assertEquals("f3",f()); ui{ vm.visible=true }
    // 벗어난 사이 잠겼으면 기다렸다가, 돌아오면 인증을 받고 이어서 한다
    clear(); var k0=testAuth.asked.size; say("AUTOC:echo f4 >> auto.txt"){ vm.visible=false; vm.lock.lock() }; assertEquals("",f()); assertEquals(k0,testAuth.asked.size); ui{ vm.visible=true }; wait{ f()=="f4" }; quiet(); assertEquals(k0+1,testAuth.asked.size); assertEquals(1,ran())
    // 미뤄 둔 사이 껐다 켜면 예전 명령은 실행하지 않는다
    clear(); say("AUTOC:echo f5 >> auto.txt"){ vm.visible=false; vm.lock.lock() }; ui{ vm.changeLock{ it.copy(autoRun=false) } }; quiet(); ui{ vm.visible=true }; autoOn(); quiet(); Thread.sleep(500); quiet(); assertEquals("",f())
    // 다른 대화를 보고 오면 이어서 한다
    clear(); say("AUTOC:echo f6 >> auto.txt"){ vm.visible=false; vm.lock.lock() }; val s6=vm.current.id; ui{ vm.newChat(); vm.visible=true }; quiet(); assertEquals("",f()); ui{ vm.openSession(s6) }; wait{ f()=="f6" }; quiet()
    // 사람이 누를 때는 거절하는 긴 명령도 실행한다
    clear(); val long=(1..300).joinToString("\n"){ "echo L$it >> auto.txt" }; assertNotNull(com.nodus.app.logic.Ssh.problem(long)); say("AUTOC:$long"); assertEquals(300,f().lines().size); clear()
    // 배너에서 바로 끈다. 끌 때는 인증하지 않는다
    val m=testAuth.asked.size; r.waitForIdle(); r.onNodeWithText("끄기").performClick(); wait{ !vm.lock.rules.autoRun }; assertEquals(m,testAuth.asked.size); say("AUTOC:echo g >> auto.txt"); assertEquals("",f()); r.onNodeWithText("SSH 명령 자동 실행 중",substring=true).assertDoesNotExist() }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class AutoB:AutoBase() { override val user="nui2"
  @Test fun more(){ ready(); ui{ vm.updateSettings{ it.copy(budgetLock=false) } }; register(); println("A ${vm.lock.rules}"); autoOn(); println("B ${vm.lock.rules}"); repeat(20){ Thread.sleep(50); r.waitForIdle() }; println("C ${vm.lock.rules} ${vm.alert?.message}")
    ui{ vm.screen=Screen.CHAT }
    // 실행 중 멈추면 결과를 보내지 않고 이어서 실행하지도 않는다
    clear(); val p=posts().size; ui{ vm.newChat(); vm.input="AUTOC:echo h >> auto.txt; sleep 30; echo i >> auto.txt"; vm.send() }; wait{ vm.sshSessionId!=null && f()=="h" }; r.onNodeWithContentDescription("중단").performClick(); quiet(); assertEquals(p+1,posts().size); Thread.sleep(700); assertEquals("",sh("ps -o stat=,args= -u nui2 | grep -v ^Z | grep 'sleep 30'")); assertEquals("h",f())
    // 답변을 받다가 멈추면 실행하지 않는다
    clear(); ui{ vm.newChat(); vm.input="AUTOC:echo j >> auto.txt"; vm.send() }; wait{ "nodus-ssh" in vm.current.messages.last().content }; ui{ vm.stop() }; quiet(); assertEquals("",f()); assertEquals(0,ran())
    // 답변을 받는 사이 다른 대화로 옮기면 실행하지 않는다
    ui{ vm.newChat(); vm.input="AUTOC:echo k >> auto.txt"; vm.send() }; wait{ vm.streamingSessionId!=null }; ui{ vm.newChat() }; quiet(); assertEquals("",f())
    // 답변을 받는 사이 설정을 끄면 실행하지 않는다
    ui{ vm.newChat(); vm.input="AUTOC:echo l >> auto.txt"; vm.send() }; wait{ vm.streamingSessionId!=null }; ui{ vm.changeLock{ it.copy(autoRun=false) } }; quiet(); assertEquals("",f()); autoOn()
    // 명령이 도는 사이 설정을 끄면 출력을 묻지 않고 보내지 않는다
    clear(); val z=posts().size; ui{ vm.newChat(); vm.input="AUTOC:echo y >> auto.txt; sleep 1; echo YY"; vm.send() }; wait{ vm.sshSessionId!=null && f()=="y" }; ui{ vm.changeLock{ it.copy(autoRun=false) } }; quiet(); assertEquals(z+1,posts().size); assertTrue("YY" in last()); autoOn()
    // 출력에 비밀이 있으면 보내기 전에 묻는다
    val q=posts().size; ui{ vm.newChat(); vm.input="AUTOC:printf 'ghp_%s\\n' a1B2a1B2a1B2a1B2a1B2a1B2a1B2a1B2a1B2"; vm.send() }; wait{ vm.secretQuestion!=null }; assertEquals(q+1,posts().size); ui{ vm.cancelSecrets() }; quiet(); assertEquals(q+1,posts().size)
    // 임시 대화의 명령은 기록에 남지 않는다
    clear(); val logs=vm.sshLog.entries.size; ui{ vm.newChat(true) }; ui{ vm.input="AUTOC:echo m >> auto.txt"; vm.send() }; quiet(); assertEquals("m",f()); assertEquals(logs,vm.sshLog.entries.size); ui{ vm.newChat() }
    // 잠기면 인증해야만 실행된다
    clear(); ui{ vm.lock.screenOff() }; assertTrue(vm.lock.locked); testAuth.pass=false; val a=testAuth.asked.size; say("AUTOC:echo n >> auto.txt"); assertEquals("잠긴 채 실행됨","",f()); assertEquals(a+1,testAuth.asked.size); println("거절: ${vm.alert?.message}"); ui{ vm.alert=null }
    // 인증을 기다리는 사이 화면을 벗어나면 실행하지 않는다
    val g=kotlinx.coroutines.CompletableDeferred<Boolean>(); testAuth.gate=g; ui{ vm.newChat(); vm.input="AUTOC:echo o >> auto.txt"; vm.send() }; wait{ testAuth.asked.size==a+2 }; ui{ vm.visible=false }; g.complete(true); quiet(); assertEquals("인증을 마쳤으면 실행한다","o",f()); clear(); ui{ vm.visible=true }
    fun held(cmd:String,want:String="",change:()->Unit){ if (!vm.lock.locked) ui{ vm.lock.screenOff() }; val h=kotlinx.coroutines.CompletableDeferred<Boolean>(); testAuth.gate=h; val k=testAuth.asked.size; ui{ vm.newChat(); vm.input="AUTOC:$cmd"; vm.send() }; wait{ testAuth.asked.size==k+1 }; ui{ change() }; h.complete(true); quiet(); assertEquals(cmd,want,f()); clear(); testAuth.gate=null; if (!vm.lock.locked) ui{ vm.lock.screenOff() } }
    held("echo o1 >> auto.txt","o1"){ vm.screen=Screen.SETTINGS }; ui{ vm.screen=Screen.CHAT }; held("echo o3 >> auto.txt"){ vm.changeLock{ it.copy(autoRun=false) } }; testAuth.pass=true; autoOn()
    // 다시 켜도 남는다. 백업에는 없다
    assertTrue(PrefsStore(r.activity).lock.autoRun); assertFalse("autoRun" in Backup.exportJson(vm.sessions,Personalization())); // 1.21.0에서 한 동의는 이어지지 않는다
    com.google.gson.Gson().run{ assertFalse(fromJson("""{"leaveSeconds":60,"idleSeconds":900,"sshNever":true,"autoRun":true,"autoDanger":true}""",LockRules::class.java).valid().also{ assertEquals(60,it.leaveSeconds); assertTrue(it.sshNever) }.autoRun); assertTrue(fromJson(toJson(LockRules(autoRun=true)),LockRules::class.java).autoRun) }
    assertFalse("autoRunAll" in Backup.exportJson(vm.sessions,Personalization()))
    // SSH를 끄면 함께 꺼진다
    ui{ vm.setSshEnabled(false) }; wait{ !vm.lock.rules.autoRun }; ui{ vm.setSshEnabled(true) }; assertFalse(vm.lock.rules.autoRun)
    // 서버를 지우면 함께 꺼진다
    autoOn(); ui{ vm.ssh.remove() }; wait{ vm.settings.ssh==null && !vm.ssh.working }; assertFalse(vm.lock.rules.autoRun); assertFalse(PrefsStore(r.activity).lock.autoRun)
    // 화면 잠금이 없는 기기에서는 켤 수 없다
    testAuth.available=false; ui{ vm.changeLock{ it.copy(autoRun=true) } }; quiet(); assertFalse(vm.lock.rules.autoRun); println("잠금 없음: ${vm.alert?.message}"); testAuth.available=true }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1205dp-h753dp-land-xhdpi")
class AutoC:AutoBase() { override val user="nui11"
  @Test fun english(){ ready(); register(); ui{ vm.updateSettings{ it.copy(language="EN",budgetLock=false) } }; autoOn(); say("AUTOC:echo z"); shot("Y10en"); r.onNodeWithContentDescription("Settings").performClick(); r.onNodeWithText("Very dangerous").performScrollTo(); shot("Y11en"); ui{ vm.changeLock{ it.copy(autoRun=false) } }; r.waitForIdle(); r.onNode(isToggleable() and hasAnySibling(hasText("Run commands automatically"))).performScrollTo().performClick(); shot("Y12en") }
}
