package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
/** 중단한 뒤에 기다리던 조각이 새로 시작하지 않는지 */
abstract class StopLeak(val seed:Long):ParBase() {
  fun go2(){ on(); val rnd=java.util.Random(seed); var bad=0; var early=0
    repeat(45){ i-> val l=1+rnd.nextInt(3); val c=l+1+rnd.nextInt(4); ui{ vm.newChat(); vm.updateSettings{ it.copy(parallelLimit=l) } }; draft("중단 "+plan(*(1..c).map{ "ID${i}y$it"+(if(it==1&&rnd.nextBoolean())" PFAIL" else " PSLEEP0.4") }.toTypedArray())); val n=lines().size; go(); wait{ vm.busy }
      val d=rnd.nextInt(350); val t=System.nanoTime(); while(System.nanoTime()-t<d*1_000_000L){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(5) }
      var before=listOf<String>(); var after=listOf<String>(); fun s()=work().pieces.map{ "${it.started}/${it.done}/${it.answer.error}" }
      ui{ before=s(); vm.stop(); after=s() }; done(); Thread.sleep(250); val end=s(); val sent=pp(n).mapNotNull{ Regex("ID${i}y(\\d+)").findAll(it).lastOrNull()?.groupValues?.get(1)?.toInt() }.toSet()
      val b=before.map{ it.startsWith("true") }; val e=end.map{ it.startsWith("true") }; val live=before.count{ it.startsWith("true/false") }
      if (live>0) early++; if (b!=e || sent.any{ !b[it-1] }) { bad++; println("LEAK #$i d=$d l=$l c=$c sent=$sent before=$before after=$after end=$end") } }
    println("LEAKS $bad of $early"); assertEquals(0,bad) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class StopLeakA:StopLeak(1) { @Test fun t()=go2() }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class StopLeakB:StopLeak(2) { @Test fun t()=go2() }
