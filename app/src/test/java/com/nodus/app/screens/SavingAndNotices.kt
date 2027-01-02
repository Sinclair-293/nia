package com.nodus.app
import android.content.*
import android.database.MatrixCursor
import android.net.Uri
import androidx.compose.ui.test.*
import com.google.gson.Gson
import java.io.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.*
/** 같은 이름이 있으면 실제 시스템처럼 이름을 바꾸는 가짜 MediaStore */
class FakeMedia:ContentProvider(){
  var name=""; var out=File.createTempFile("med","m")
  override fun onCreate()=true
  override fun insert(u:Uri,v:ContentValues?):Uri { val n=v!!.getAsString("_display_name"); name=n.substringBeforeLast('.')+" (1)."+n.substringAfterLast('.'); return Uri.parse("content://media/external/downloads/7") }
  override fun query(u:Uri,p:Array<String>?,s:String?,a:Array<String>?,o:String?)=MatrixCursor(p).apply{ addRow(arrayOf(name)) }
  override fun update(u:Uri,v:ContentValues?,s:String?,a:Array<String>?)=1
  override fun delete(u:Uri,s:String?,a:Array<String>?)=0
  override fun getType(u:Uri)=null
  override fun openFile(u:Uri,m:String)=android.os.ParcelFileDescriptor.open(out,android.os.ParcelFileDescriptor.MODE_READ_WRITE)
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class FinalTest:UiBase(){
  val app get()=RuntimeEnvironment.getApplication()
  @Test fun savedName(){ val m=FakeMedia(); ShadowContentResolver.registerProviderInternal("media",m); m.attachInfo(app,android.content.pm.ProviderInfo().apply{authority="media"})
    val n=kotlinx.coroutines.runBlocking{ com.nodus.app.data.saveToDownloads(app,"main.c","int x;") }; assertEquals("main (1).c",n) }
  @Test fun notifySwitch(){ ready(); val nm=app.getSystemService(android.app.NotificationManager::class.java); r.runOnUiThread{ vm.updateSettings{ it.copy(notifyDone=true) }; vm.screen=Screen.SETTINGS }
    fun sw()=r.onAllNodes(isToggleable()).fetchSemanticsNodes().last{ true }.config[androidx.compose.ui.semantics.SemanticsProperties.ToggleableState].toString()
    r.waitForIdle(); val before=r.onAllNodes(isToggleable()).fetchSemanticsNodes().map{ it.config[androidx.compose.ui.semantics.SemanticsProperties.ToggleableState].toString() }; println("SW1 $before enabled=${nm.areNotificationsEnabled()}")
    Shadows.shadowOf(nm).setNotificationsEnabled(false); r.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED); r.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); r.waitForIdle()
    val after=r.onAllNodes(isToggleable()).fetchSemanticsNodes().map{ it.config[androidx.compose.ui.semantics.SemanticsProperties.ToggleableState].toString() }; println("SW2 $after")
    assertEquals(before.count{it=="On"}-1,after.count{it=="On"})
    Shadows.shadowOf(nm).setNotificationsEnabled(true); r.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED); r.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); r.waitForIdle()
    assertEquals(before,r.onAllNodes(isToggleable()).fetchSemanticsNodes().map{ it.config[androidx.compose.ui.semantics.SemanticsProperties.ToggleableState].toString() }) }
  @Test fun backupSaysAttachments(){ ready(); val f=File.createTempFile("bak",".json"); val u=Uri.parse("content://x/1"); Shadows.shadowOf(app.contentResolver).registerOutputStreamSupplier(u){ FileOutputStream(f) }
    send("hi"); wait{ !vm.busy && !vm.preparing }; r.runOnUiThread{ vm.exportBackup(u,false) }; wait{ vm.alert!=null }; assertFalse(vm.alert!!.message,"첨부" in vm.alert!!.message); r.runOnUiThread{ vm.alert=null }
    val t=Uri.parse("content://x/a.txt"); Shadows.shadowOf(app.contentResolver).registerInputStreamSupplier(t){ "hello".byteInputStream() }; r.runOnUiThread{ vm.attach(listOf(t)) }; wait{ vm.pending.isNotEmpty() }; send("yo"); wait{ !vm.busy && !vm.preparing }
    r.runOnUiThread{ vm.exportBackup(u,false) }; wait{ vm.alert!=null }; assertTrue(vm.alert!!.message,"첨부 파일은 이름만" in vm.alert!!.message); println(vm.alert) }
}
