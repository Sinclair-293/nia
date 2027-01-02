package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.net.*
import kotlin.concurrent.thread
/** 받는 도중 통신이 잠깐 멈췄다 이어지거나 영영 끊기는 네트워크 */
class StallNet:DropBase() {
  /** 로그인을 마친 뒤 서버에서 오는 [at]번째 바이트에서 [ms]만큼 멈춘다. */
  private fun proxy(ms:Long, at:()->Int):ServerSocket { val s=ServerSocket(0,64,InetAddress.getByName("127.0.0.1")); thread(isDaemon=true){ runCatching{ while(true){ val a=s.accept(); val b=Socket("127.0.0.1",2201); val stop=at()
    thread(isDaemon=true){ runCatching{ a.getInputStream().copyTo(b.getOutputStream()) }; runCatching{ b.close() } }
    thread(isDaemon=true){ runCatching{ val i=b.getInputStream(); val o=a.getOutputStream(); val buf=ByteArray(4096); var n=0; var done=false
      while(true){ val k=i.read(buf); if(k<0) break; if(!done&&n+k>stop){ val h=stop-n; o.write(buf,0,h); o.flush(); Thread.sleep(ms); done=true; o.write(buf,h,k-h) } else o.write(buf,0,k); n+=k } }; runCatching{ a.close() } } } } }; return s }
  @Test fun stall()=runBlocking<Unit>{ val s=server("nstall"); val seen=java.util.TreeMap<String,Int>(); val r=java.util.Random(5); val p=proxy(13_000){ synchronized(r){ 9000+r.nextInt(150_000) } }; val via=s.copy(port=p.localPort)
    coroutineScope{ repeat(24){ i-> launch(Dispatchers.IO){ delay(i*60L); val l=c.open(via,key,key.begin()); var n=0L; val t=System.nanoTime()
      val e=try{ "END "+l.run("head -c 200000 /dev/zero; sleep ${if(i%2==0) 0 else 14}"){ n+=it.size } }catch(e:SshException){ "ERR "+e.message }; val again=if(e.startsWith("END")) l.run("true"){} else -9
      synchronized(seen){ seen.merge("$e bytes=${if(n==200000L) "all" else "cut"} again=$again",1,Int::plus) }; withContext(Dispatchers.IO){ l.close() } } } }
    println("STALL $seen"); assertEquals(setOf("END 0 bytes=all again=0"),seen.keys) }
  @Test fun hole()=runBlocking<Unit>{ val s=server("nstall"); val r=java.util.Random(6); val p=proxy(3_600_000){ synchronized(r){ 9000+r.nextInt(150_000) } }; val via=s.copy(port=p.localPort)
    val out=(0 until 8).map{ async(Dispatchers.IO){ delay(it*60L); val l=c.open(via,key,key.begin()); val t=System.nanoTime(); val e=try{ "END "+l.run("head -c 200000 /dev/zero"){} }catch(e:SshException){ "ERR" }; val sec=(System.nanoTime()-t)/1e9; withContext(Dispatchers.IO){ l.close() }; e to sec } }.awaitAll()
    println("HOLE $out"); assertTrue("$out",out.all{ it.first=="ERR" && it.second in 20.0..40.0 })
    val dead=ServerSocket(0,1).use{ it.localPort }; val err=runCatching{ c.findHostKey("127.0.0.1",dead,"x") }.exceptionOrNull()!!.message!!; println("REFUSED $err"); assertTrue(err,"거부" in err)
    val name=runCatching{ c.findHostKey("no-such.invalid",22,"x") }.exceptionOrNull()!!.message!!; println("NAME $name"); assertTrue(name,"찾을 수" in name)
    // 받아 주지 않는 포트: 접속 자체가 시간을 넘긴다.
    val full=ServerSocket(0,1); val fill=List(4){ Socket().also{ k-> thread(isDaemon=true){ runCatching{ k.connect(full.localSocketAddress,60_000) } } } }; delay(500); val late=runCatching{ SshClient(1500).findHostKey("127.0.0.1",full.localPort,"x") }.exceptionOrNull()!!.message!!; println("LATE $late"); assertTrue(late,"시간 안에" in late); fill.forEach{ it.close() } }
}
