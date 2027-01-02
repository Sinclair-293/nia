package com.nodus.app
import android.app.Application
import com.nodus.app.data.*
import com.nodus.app.logic.*
import java.io.File
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class) @Config(sdk=[34])
class LastA {
  val app: Application get()=RuntimeEnvironment.getApplication()
  val srv=SshServer(host="10.0.0.5",user="me")
  val old=listOf(Asset("port","22/tcp","sshd"))
  fun file()=File(app.noBackupFilesDir,"server-map.json")
  fun seed(){ file().writeText(com.google.gson.Gson().toJson(mapOf(Ssh.target(srv) to old))) }
  fun settle(){ repeat(20){ Thread.sleep(30); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle() } }
  fun map()=ServerMap(app,CoroutineScope(Dispatchers.Main.immediate))
  @Test fun loads(){ seed(); val m=map(); settle(); assertEquals(listOf("22/tcp"),m.of(srv).map{it.name}) }
  @Test fun clearWhileLoading(){ seed(); val m=map(); m.clear(); settle(); assertTrue(m.of(srv).isEmpty()); assertFalse(file().exists()) }
  @Test fun clearThenAdd(){ seed(); val m=map(); m.clear(); m.add(srv,listOf(Asset("port","80/tcp"))); settle(); assertEquals(listOf("80/tcp"),m.of(srv).map{it.name}); assertFalse("22/tcp" in file().readText()) }
  @Test fun addWhileLoading(){ seed(); val m=map(); m.add(srv,listOf(Asset("port","80/tcp"))); settle(); assertEquals(setOf("80/tcp","22/tcp"),m.of(srv).map{it.name}.toSet()) }
  @Test fun noticeOpensApp(){
    val svc=Robolectric.buildService(GenerationService::class.java).create().startCommand(0,1).get(); val n=Shadows.shadowOf(svc).lastForegroundNotification
    assertEquals("com.nodus.app.MainActivity",Shadows.shadowOf(n.contentIntent).savedIntent.component!!.className)
    AnswerNotice.show(app,false); val a=app.getSystemService(android.app.NotificationManager::class.java).activeNotifications.single{it.id==2}.notification
    assertEquals("com.nodus.app.MainActivity",Shadows.shadowOf(a.contentIntent).savedIntent.component!!.className)
  }
}
