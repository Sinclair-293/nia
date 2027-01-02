package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class New54Join:ParBase() {
  /** 설정은 테스트 사이에도 남으므로 매번 처음 값으로 되돌린다. */
  @Before fun clean(){ ready(); ui{ vm.updateSettings{ it.copy(parallel=false,parallelPlan=false,parallelJoin=false) } }; r.waitForIdle() }
  @Test fun join(){ on(); ui{ vm.updateSettings{ it.copy(parallelJoin=true) } }; val n=lines().size
    draft("둘 "+plan("IDa 하기","IDb 하기")); r.onNodeWithText("호출 2개가 나갑니다",substring=true).assertExists(); shot("Ja"); go(); done()
    assertEquals(2,pp(n).size); assertEquals(0,mp(n).size); assertTrue(work().joined); assertFalse(work().merged); assertTrue("R result of IDa" in last().content && "R result of IDb" in last().content && "### [2]" in last().content); shot("Jb")
    r.onNodeWithText("합치기 (호출 1~2개)").performScrollTo().performClick(); wait{ vm.busy||work().merged }; done(); assertTrue(work().merged); assertFalse(work().joined); assertEquals(1,mp(n).size) }
  @Test fun off(){ on(); assertFalse(vm.settings.parallelJoin); val n=lines().size; draft("둘 "+plan("IDa 하기","IDb 하기")); r.onNodeWithText("호출 3개가 나갑니다",substring=true).assertExists(); go(); done(); assertEquals(1,mp(n).size); assertTrue(work().merged) }
  @Test fun toggle(){ on(); ui{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("합치지 않고 이어 붙이기").performScrollTo(); shot("Jc"); ui{ vm.updateSettings{ it.copy(parallelPlan=true) } }; r.waitForIdle(); r.onNodeWithText("합치지 않고 이어 붙이기").assertDoesNotExist() }
  @Test fun clock(){ on(); ask("둘 JSLOW "+plan("IDa","IDb")); wait{ vm.judging }
    fun shown()=r.onAllNodes(hasText("나눌 수 있는지 판단 중 · ",substring=true)).fetchSemanticsNodes().firstOrNull()?.config?.get(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("")
    val a=shown(); assertNotNull(a); val end=System.currentTimeMillis()+2500; var b=a; while(b==a&&System.currentTimeMillis()<end){ org.robolectric.shadows.ShadowLooper.idleMainLooper(200,java.util.concurrent.TimeUnit.MILLISECONDS); r.mainClock.advanceTimeBy(1100); b=shown()?:b; Thread.sleep(50) }
    println("CLOCK $a -> $b"); assertNotEquals(a,b); r.onNodeWithContentDescription("중단").performClick(); wait{ !vm.busy }; assertEquals(0,r.onAllNodes(hasText("판단 중",substring=true)).fetchSemanticsNodes().size) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class New54Plan:PlanBase() { override val user="nui28"
  @Test fun plan(){ open(3); ui{ vm.updateSettings{ it.copy(parallelJoin=true) } }; val n=posts().size
    begin2("KEYn54 "+first("k",task("IDa"),task("IDb"))+step(2,done=true,met=true,ev="1")); fin(); assertTrue(vm.current.messages.last().parallel!!.merged)
    val m=posts().drop(n).single{ "turns the results of several workers" in it }; assertTrue("do not list or review them" in m); assertFalse("one by one" in m) }
}
