package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Btn54:UiBase() {
  @Test fun usage(){ ready(); send("안녕"); wait{ vm.current.messages.size>=2 && !vm.busy && vm.usage.today>0 }; val a=vm.usage; println("USAGE $a"); assertTrue(a.total>0)
    r.runOnUiThread{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("오늘 사용량 초기화").performScrollTo().performClick(); r.waitForIdle(); assertEquals(0.0,vm.usage.today,0.0); assertEquals(a.total,vm.usage.total,0.0)
    r.onNodeWithText("누적 사용량 초기화").performScrollTo().performClick(); r.waitForIdle(); assertEquals(0.0,vm.usage.total,0.0) }
  @Test fun reload(){ ready(); r.runOnUiThread{ vm.openArtifact(Segment.Code("html","<h1>x</h1>",true)) }; r.waitForIdle(); r.onNodeWithText("웹/3D 미리보기").performClick(); r.waitForIdle()
    fun webs(v:android.view.View):List<android.webkit.WebView> = if(v is android.webkit.WebView) listOf(v) else (v as? android.view.ViewGroup)?.let{ g-> (0 until g.childCount).flatMap{ webs(g.getChildAt(it)) } }.orEmpty()
    val one=webs(r.activity.window.decorView).single(); r.onNodeWithContentDescription("미리보기 새로고침").performClick(); r.waitForIdle(); val two=webs(r.activity.window.decorView).single()
    assertNotSame("새로 만든다",one,two); assertTrue("<h1>x</h1>" in org.robolectric.Shadows.shadowOf(two).lastLoadDataWithBaseURL.data) }
}
