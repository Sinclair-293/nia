package com.nodus.app
import com.nodus.app.logic.*
import com.nodus.app.net.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
/** 한 연결에서 여러 명령을 돌리다 한꺼번에 멈춘다 */
@RunWith(RobolectricTestRunner::class) @Config(sdk=[34])
class Link22 {
  @Before fun accounts()=listOf("nui6","nui16").forEach(SshAccounts::use)
  val u="nui16"
  fun sh(c:String)=ProcessBuilder("bash","-c",c).start().inputStream.bufferedReader().readText().trim()
  fun left()=sh("ps -o stat=,args= -u $u | grep -v ^Z | grep -E 'sleep 7[0-9]'")
  @Test fun stopAll()=runBlocking<Unit>{ sh("rm -rf /home/$u/.ssh /home/$u/nodus"); val cl=SshClient(); val s=cl.findHostKey("127.0.0.1",2201,u); var l=cl.open(s,"uipw!9"); val key=com.nodus.app.data.SoftKeys().create("nodus-ssh",false); l.enroll(key)
    var bad=0; var dead=0
    repeat(40){ i-> if(!l.alive){ dead++; l=cl.open(s,"uipw!9") }
      val jobs=listOf("77","78").map{ n-> launch(Dispatchers.IO){ l.run("sleep $n"){} } }+List(3){ launch(Dispatchers.IO){ while(isActive) l.run("echo q"){} } }
      delay(350L+i*13); jobs.forEach{ it.cancel() }; jobs.joinAll(); if(i%4==3) withContext(Dispatchers.IO){ l.close() }
      var t=0; while(left()!=""&&t++<25) delay(100); if(left()!=""){ bad++; sh("pkill -u $u sleep") } ; if(i%4!=3&&l.alive){ val o=Excerpt(); assertEquals(0,l.run("echo again",o::add)); assertEquals("again\n",o.text()) } }
    println("LINK 살아남음 $bad 끊김 $dead"); l.close(); assertEquals(0,bad); assertEquals("연결을 잃음",9,dead) }
  /** 막 시작하는 명령을 멈춰도 서버에 남지 않고, 옆 명령은 계속 돈다 */
  @Test fun early()=runBlocking<Unit>{ val cl=SshClient(); val s=cl.findHostKey("127.0.0.1",2201,u); val l=cl.open(s,"uipw!9"); sh("mkdir -p /home/$u/nodus; chown $u /home/$u/nodus")
    val o=Excerpt(); val side=async(Dispatchers.IO){ l.run("for i in $(seq 200); do echo n\$i; sleep 0.1; done; echo SIDE",o::add) }; delay(300)
    repeat(60){ i-> val j=launch(Dispatchers.IO){ l.run("sleep 79"){} }; delay(i.toLong()); j.cancelAndJoin() }
    var t=0; while(left()!=""&&t++<40) delay(100); assertEquals("",left()); assertTrue(l.alive); assertEquals(0,side.await()); assertTrue("SIDE" in o.text()); l.close(); delay(300); assertFalse(l.alive) }
  /** 접속하는 중에 취소하면 연결이 남지 않는다 */
  @Test fun login() { runBlocking {
    val me="nui6"
    sh("pkill -u $me")
    val cl=SshClient()
    val s=cl.findHostKey("127.0.0.1",2201,me)
    val count={ sh("ps -eo args | grep -c '^sshd: $me' || true").toInt() }
    val t=System.nanoTime()
    cl.open(s,"uipw!9").close()
    val full=((System.nanoTime()-t)/1e6).toLong()
    delay(400)
    assertEquals(0,count())
    var ok=0
    repeat(60){ i ->
      val j=launch(Dispatchers.IO){ val l=cl.open(s,"uipw!9"); ok++; l.close() }
      delay(full*i/50)
      j.cancelAndJoin()
    }
    var w=0
    while(count()!=0 && w<40) { w++; delay(100) }
    println("LOGIN 접속 ${full}ms 완료 $ok 남은 프로세스 ${count()}")
    assertEquals(0,count())
  } }
}
// 1
// 2
