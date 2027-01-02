package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import androidx.compose.ui.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Fix58Lock:ArtBase() { override val user="nui23"
  fun secure()=r.activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE!=0
  /** 병렬 답변의 SSH 명령을 Artifacts로 열어 둔 채 잠기면 가리고, 인증하면 쓰던 글 그대로 돌아온다 */
  @Test fun hidden(){ all(); ui{ vm.openArtifact(Segment.Code(SSH_BLOCK,"echo hiddencmd",true)) }; r.waitForIdle(); ui{ vm.artifact!!.insert("EDIT ") }; r.waitForIdle()
    r.onAllNodesWithText("hiddencmd",substring=true).onFirst().assertExists(); assertTrue("캡처를 막는다",secure()); shot("Z1open")
    testAuth.pass=false; ui{ vm.lock.screenOff() }; r.waitForIdle(); assertTrue(vm.sshCovered); shot("Z2covered"); r.onAllNodesWithText("hiddencmd",substring=true).assertCountEquals(0); assertTrue(secure())
    testAuth.pass=true; ui{ vm.unlock() }; wait{ !vm.sshCovered }; r.onAllNodesWithText("hiddencmd",substring=true).onFirst().assertExists(); assertTrue(vm.artifact!!.code.startsWith("EDIT "))
    testAuth.pass=false; ui{ vm.lock.screenOff() }; r.waitForIdle(); r.onNodeWithContentDescription("닫기").performClick(); r.waitForIdle(); assertNull(vm.artifact) }
  /** SSH가 아닌 코드는 잠겨도 그대로 보인다 */
  @Test fun other(){ all(); ui{ vm.openArtifact(Segment.Code("c","int plaincode;",true)) }; ui{ vm.lock.screenOff() }; r.waitForIdle(); assertTrue(vm.sshCovered); r.onAllNodesWithText("plaincode",substring=true).onFirst().assertExists() }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Fix58Push:GitHubBase() {
  /** 같은 클래스의 앞 테스트가 저장한 토큰을 지운다. */
  @Before fun clean(){ println("LEFT ${vm.settings.githubToken}"); r.runOnUiThread{ vm.updateSettings{ it.copy(githubToken="",githubRepo="") } } }
  /** 충돌한 뒤 경로를 바꾸면 '수정본을 버리고 최신 파일 열기'가 사라진다 */
  @Test fun moved(){ ready(); r.runOnUiThread{ vm.saveGitHub("GHTOK","me/app","main") }; wait{ vm.github.loadedFrom!=null }; r.runOnUiThread{ vm.openArtifact(Segment.Code("kotlin","class Mine",true)) }; r.onNodeWithText("GitHub Push").performClick(); r.waitForIdle()
    r.onNodeWithContentDescription("파일 경로").performTextReplacement("src/exploit.py"); r.onNodeWithText("커밋 및 푸시").performClick(); wait{ vm.github.push?.question!=null && !vm.github.push!!.busy }; assertFalse(vm.github.push!!.conflict)
    remote("src/exploit.py","other"); r.onNodeWithText("덮어쓰기").performClick(); wait{ vm.github.push?.conflict==true && !vm.github.push!!.busy }; r.onNodeWithText("수정본을 버리고 최신 파일 열기").assertExists()
    r.onNodeWithContentDescription("파일 경로").performTextReplacement("../../user"); r.waitForIdle(); r.onNodeWithText("수정본을 버리고 최신 파일 열기").assertDoesNotExist(); assertEquals("class Mine",vm.artifact!!.code)
    r.onNodeWithContentDescription("파일 경로").performTextReplacement("new/Mine.kt"); r.onNodeWithText("커밋 및 푸시").performClick(); wait{ vm.github.push==null }; assertEquals("new/Mine.kt",puts().last().first); assertFalse(puts().last().second.has("sha")) }
}
