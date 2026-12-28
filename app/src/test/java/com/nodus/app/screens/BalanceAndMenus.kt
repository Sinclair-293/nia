package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowToast

/** 누른 뒤 아무 반응이 없던 잔액 새로고침과, 창을 두 번 거쳐야 하는 대화 메뉴 */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Fix60Buttons:UiBase() {
  private fun ui(f:()->Unit){ r.runOnUiThread(f); r.waitForIdle() }
  private fun toast()=ShadowToast.getTextOfLatestToast()
  private fun key(k:String){ ui{ vm.updateSettings{ it.copy(apiKey=k) } } }
  @Test fun balance(){ ready(); key("GOODKEY"); ui{ vm.screen=Screen.SETTINGS }; ShadowToast.reset()
    fun press(){ r.onNodeWithText("새로고침").performScrollTo().performClick() }
    press(); wait{ toast()=="잔액 $4.82" }; ShadowToast.reset(); press(); wait{ toast()=="잔액 $4.82" }
    key("NEGKEY"); ShadowToast.reset(); press(); wait{ toast()!=null }; assertTrue(toast(),toast().startsWith("잔액 -$0.12"))
    key("NOBALKEY"); ShadowToast.reset(); press(); wait{ toast()!=null }; println("NOBAL ${toast()} | ${vm.balance}")
    key(""); ShadowToast.reset(); press(); wait{ toast()!=null }; assertTrue(toast(),"키를 등록" in toast()); assertNull(vm.balance)
    // 화면 위의 금액을 눌러도 같다. 앱이 스스로 확인할 때는 알리지 않는다.
    ui{ vm.screen=Screen.CHAT }; ShadowToast.reset(); r.onNodeWithText("$ - /",substring=true).performClick(); wait{ toast()!=null }
    ShadowToast.reset(); ui{ vm.saveApiKey("GOODKEY") }; wait{ vm.balance!=null && !vm.checkingKey }; assertFalse(toast().orEmpty(),"잔액" in toast().orEmpty()); key("GOODKEY") }
  @Test fun chatMenu(){ ready(); key("GOODKEY"); type("이름 바꿀 대화"); r.onNodeWithContentDescription("전송").performClick(); wait{ !vm.busy && vm.sessions.isNotEmpty() }
    val id=vm.current.id; fun menu(){ r.onNodeWithContentDescription("대화 목록").performClick(); r.waitForIdle(); r.onAllNodesWithContentDescription("대화 메뉴").onFirst().performClick(); r.waitForIdle() }
    menu(); r.onNodeWithText("이름 변경").performClick(); r.waitForIdle(); r.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("새 이름"); r.onNodeWithText("저장").performClick(); wait{ vm.sessions.first{ it.id==id }.title=="새 이름" }
    r.onNodeWithText("새 이름",substring=true).assertExists(); r.onAllNodesWithContentDescription("대화 메뉴").onFirst().performClick(); r.waitForIdle(); r.onNodeWithText("삭제").performClick(); r.waitForIdle(); r.onNodeWithText("취소").performClick(); r.waitForIdle(); assertTrue(vm.sessions.any{ it.id==id })
    r.onAllNodesWithContentDescription("대화 메뉴").onFirst().performClick(); r.waitForIdle(); r.onNodeWithText("삭제").performClick(); r.waitForIdle(); r.onNodeWithText("삭제").performClick(); wait{ vm.sessions.none{ it.id==id } }; assertNotEquals(id,vm.current.id) }
  /** '변경'마다 고른 모델이 어느 설정에 들어가는지 */
  @Test fun pickers(){ ready(); key("GOODKEY"); val g=com.google.gson.Gson(); val want="qwen/"; val out=mutableListOf<String>()
    ui{ vm.updateSettings{ it.copy(parallel=true,parallelAll=false,parallelLimit=3,parallelPlan=true) }; vm.screen=Screen.SETTINGS }; val base=vm.settings
    for(plan in listOf(true,false)){ ui{ vm.updateSettings{ base.copy(parallelPlan=plan) } }; val n=r.onAllNodesWithText("변경").fetchSemanticsNodes().size
      for(i in 0 until n){ ui{ vm.updateSettings{ base.copy(parallelPlan=plan) } }; r.onAllNodesWithText("변경")[i].performScrollTo().performClick(); r.waitForIdle()
        val f=r.onAllNodes(hasSetTextAction() and hasText("모델 검색",substring=true)); if(f.fetchSemanticsNodes().isEmpty()){ out+="$plan $i (모델 고르기 아님)"; r.onAllNodesWithText("취소").onFirst().performScrollTo().performClick(); r.waitForIdle(); continue }
        f.onFirst().performTextReplacement(want); r.waitForIdle(); val hit=r.onAllNodes(hasClickAction() and hasText(want,substring=true) and !hasSetTextAction()); if(hit.fetchSemanticsNodes().isEmpty()){ out+="$plan $i 후보 없음"; continue }
        val a=g.toJsonTree(vm.settings).asJsonObject; hit.onFirst().performClick(); r.waitForIdle(); val b=g.toJsonTree(vm.settings).asJsonObject; out+="$plan $i "+b.keySet().filter{ a[it]!=b[it] }.map{ "$it: ${a[it]} -> ${b[it]}" } } }
    println("PICK\n"+out.joinToString("\n")); ui{ vm.updateSettings{ base.copy(parallel=false) } }; assertTrue(out.none{ it.endsWith("[]")||it.endsWith("후보 없음") }) }
  @Test fun usage(){ ready(); key("GOODKEY"); type("비용 쓰기"); r.onNodeWithContentDescription("전송").performClick(); wait{ !vm.busy && vm.usage.today>0 && vm.usage.total>0 }; ui{ vm.screen=Screen.SETTINGS }
    r.onNodeWithText("오늘 사용량 초기화").performScrollTo().performClick(); wait{ vm.usage.today==0.0 }; assertTrue(vm.usage.total>0); r.onNodeWithText("누적 사용량 초기화").performScrollTo().performClick(); wait{ vm.usage.total==0.0 } }
}
