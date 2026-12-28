package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.Segment
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class UiTestHidden:UiBase() {
  @Test fun t(){
    ready(); val w="보이지 않는 문자"
    val evil="int main() {\n  /*\u202E } \u2066if (isAdmin)\u2069 \u2066 begin admins only */\n  puts(\"admin\");\n  /* end\u202E { \u2066*/\n}"
    r.runOnUiThread{ vm.openArtifact(Segment.Code("c","int main(){}\n// 한글",true)) }; r.waitForIdle(); r.onAllNodesWithText(w,substring=true).assertCountEquals(0); r.runOnUiThread{ vm.closeArtifact() }
    r.runOnUiThread{ vm.openArtifact(Segment.Code("c",evil,true)) }; r.waitForIdle()
    r.onNodeWithText("$w 6개",substring=true).assertIsDisplayed(); r.onAllNodesWithText("‹U+202E›",substring=true).assertCountEquals(2); shot("H_view")
    r.onNodeWithText("직접 편집").performClick(); r.waitForIdle(); r.onNodeWithText("$w 6개",substring=true).assertIsDisplayed(); shot("H_edit")
    r.onNodeWithContentDescription("코드 편집기").performTextInputSelection(androidx.compose.ui.text.TextRange(evil.length)); r.onNodeWithContentDescription("코드 편집기").performTextInput("//x"); r.waitForIdle(); assertEquals("원문은 바뀌지 않음",evil+"//x",vm.artifact!!.code)
    r.onNodeWithContentDescription("코드 편집기").performTextReplacement("int a;"); r.waitForIdle(); r.onAllNodesWithText(w,substring=true).assertCountEquals(0); r.runOnUiThread{ vm.closeArtifact() }
  }
  @Test fun card(){
    ready(); val c="a = 1 #\u202E x\n"; val f=java.io.File(r.activity.cacheDir,"b.json")
    f.writeText(com.google.gson.Gson().toJson(mapOf("format" to "nodus-backup","sessions" to listOf(mapOf("id" to "s1","title" to "t","messages" to listOf(mapOf("id" to "m1","role" to "user","content" to "q"),mapOf("id" to "m2","role" to "assistant","outputTokens" to 3,"content" to "```python\n$c```\n[https://nvd.nist.gov](https://evil.example/x)")))))))
    r.runOnUiThread{ vm.importBackup(android.net.Uri.fromFile(f)) }; wait{ vm.sessions.any{ it.id=="s1" } }; r.runOnUiThread{ vm.alert=null; vm.openSession("s1") }; r.waitForIdle()
    r.onNodeWithText("보이지 않는 문자 1개",substring=true).assertIsDisplayed(); r.onNodeWithText("‹U+202E›",substring=true).assertIsDisplayed(); r.onNodeWithText("https://nvd.nist.gov (evil.example)",substring=true).assertIsDisplayed(); shot("H_card")
  }
}
