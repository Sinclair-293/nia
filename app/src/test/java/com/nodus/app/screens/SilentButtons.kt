package com.nodus.app
import android.net.Uri
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.*
/** 눌러도 반응이 없거나 하지 않는 일을 한다고 적던 버튼 */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class RedSilent:CrawlBase() { override val user="nui10"
  @Test fun reading(){ start(); val app=vm.getApplication<android.app.Application>(); val p=par(false); seed(p); ui0{ vm.openSession(p.id) }; r.waitForIdle(); val retry=hasText("실패한 조각 1개 다시 실행"); val merge=hasText("있는 결과로 합치기",substring=true)
    r.onNode(retry).assertIsEnabled(); r.onNode(merge).assertIsEnabled()
    val files=StuckFiles(); ShadowContentResolver.registerProviderInternal("stuck",files); val slow=Uri.parse("content://stuck/slow"); Shadows.shadowOf(app.contentResolver).registerInputStreamSupplier(slow){ "int x;".byteInputStream() }
    ui0{ vm.attach(listOf(slow)) }; r.waitForIdle(); assertTrue(vm.attaching); r.onNode(retry).assertIsNotEnabled(); r.onNode(merge).assertIsNotEnabled()
    // 긴 코드는 파일로 첨부하므로 다른 파일을 읽는 동안에는 할 수 없다고 알린다
    ui0{ vm.openArtifact(Segment.Code("c","x".repeat(25000),true)); vm.attachArtifactToChat() }; r.waitForIdle(); assertTrue("잠시 후 다시" in vm.alert!!.message); assertNotNull(vm.artifact)
    ui0{ vm.alert=null; vm.cancelAttach() }; wait{ !vm.attaching }; ui0{ vm.attachArtifactToChat() }; wait{ vm.artifact==null && vm.pending.size==1 }; r.waitForIdle(); r.onNode(retry).assertIsEnabled(); files.gate.countDown() }
  @Test fun labels(){ start(); register(); ui0{ vm.screen=Screen.SETTINGS }; r.waitForIdle(); r.onNodeWithText("서버 삭제").assertExists()
    var now=false to false; ui0{ vm.ssh.renewKey(); now=vm.ssh.working to vm.ssh.removing }; assertEquals("키를 바꾸는 중",true to false,now); wait{ !vm.ssh.working }; assertNull(vm.ssh.error); r.onNodeWithText("서버 삭제").assertExists()
    ui0{ vm.ssh.remove(); now=vm.ssh.working to vm.ssh.removing }; assertEquals("삭제 중",true to true,now); wait{ vm.settings.ssh==null && !vm.ssh.working }; assertFalse(vm.ssh.removing) }
}
