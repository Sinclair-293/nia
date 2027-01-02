package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Fix56Enroll:FixBase() { override val user="nui4"
  /** 처음 등록하는 도중에 언제 중단해도 서버에 쓰지 않는 키도, 연결도 남지 않고 다시 등록할 수 있다 */
  @Test fun litter(){ ready(); var stopped=0
    for(d in listOf(20,60,100,150,200,250,300,360,430,500)) { soft.dead=false; soft.map.clear(); sh("rm -rf /home/$user/.ssh /home/$user/nodus"); ui{ vm.setSshEnabled(true); vm.ssh.check("127.0.0.1",port,user,"uipw!9") }; wait{ vm.ssh.offered!=null }; val base=conns(); ui{ vm.ssh.accept() }
      val until=System.nanoTime()+d*1_000_000L; while(System.nanoTime()<until){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(4) }
      ui{ vm.ssh.stop() }; calm(); val done=vm.settings.ssh!=null; Thread.sleep(500); org.robolectric.shadows.ShadowLooper.idleMainLooper(); var n=conns(); val end=System.nanoTime()+8_000_000_000; while(n>base && System.nanoTime()<end){ Thread.sleep(200); org.robolectric.shadows.ShadowLooper.idleMainLooper(); n=conns() }
      println("ENROLL $d done=$done conns=$base->$n ${state()}"); assertFalse(vm.ssh.working); assertTrue("연결이 남음 $base->$n",n<=base)
      if(!done){ stopped++; assertEquals("$d ${state()}",0,sh("grep -cs nodus /home/$user/.ssh/authorized_keys || true").trim().ifEmpty{"0"}.toInt()) } else ui{ vm.updateSettings{ it.copy(ssh=null) } }; ui{ vm.alert=null } }
    println("STOPPED $stopped"); assertTrue(stopped>=4); register(); go("echo fine"); assertTrue(last(),"fine" in last()); assertEquals("1",auth(user)) }
}
