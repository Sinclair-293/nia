package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
/** 실행 중에 끊긴 연결을 정상 종료로 알리지 않는지, 받은 바이트가 그대로인지. */
abstract class DropBase { val c=SshClient(10_000); val key=softKey()
  fun sh(x:String):String { val p=ProcessBuilder("bash","-c",x).redirectErrorStream(true).start(); return p.inputStream.readBytes().decodeToString().also{ p.waitFor() }.trim() }
  suspend fun server(u:String):SshServer { SshAccounts.use(u); val s=c.findHostKey("127.0.0.1",2201,u); val f=c.open(s,"pw3"); try{ f.enroll(key) } finally { withContext(Dispatchers.IO){ f.close() } }; return s } }
class DropLost:DropBase() { @Test fun lost()=runBlocking<Unit>{ val s=server("ndrop"); val seen=java.util.TreeMap<String,Int>()
  coroutineScope{ repeat(8){ w-> launch(Dispatchers.IO){ repeat(50){ i-> val l=c.open(s,key,key.begin()); val o=Excerpt()
    // 명령에서 위로 올라가 이 연결을 맡은 sshd 프로세스를 끝낸다.
    val r=try{ "END "+l.run("echo part1; sleep 0.0${1+(i+w)%9}; p=\$\$; while [ \$p -gt 1 ]; do n=\$(tr '\\0' ' ' < /proc/\$p/cmdline); case \"\$n\" in sshd*) kill -9 \$p; break;; esac; p=\$(awk '/^PPid/{print \$2}' /proc/\$p/status); done; sleep 1; echo part2",o::add) }catch(e:SshException){ "ERR "+e.message }
    synchronized(seen){ seen.merge(r,1,Int::plus) }; assertFalse("part2" in o.text()); withContext(Dispatchers.IO){ l.close() } } } } }
  println("DROP $seen"); assertTrue("$seen", seen.keys.none{ it.startsWith("END") }) } }
class DropWhole:DropBase() { @Test fun whole()=runBlocking<Unit>{ val s=server("nwhole"); val l=c.open(s,key,key.begin()); var all=0
  suspend fun one(n:Int,slow:Boolean){ val f="w$n-${java.util.UUID.randomUUID()}"; sh("head -c $n /dev/urandom > /home/nwhole/nodus/$f; chmod 644 /home/nwhole/nodus/$f"); val md=java.security.MessageDigest.getInstance("SHA-256"); var got=0L
    val code=l.runFreely("cat $f"){ if(slow) Thread.sleep(1); md.update(it); got+=it.size }; assertEquals(0,code); assertEquals(n.toLong(),got); assertEquals(sh("sha256sum /home/nwhole/nodus/$f").substringBefore(' '), md.digest().joinToString(""){ "%02x".format(it) }); sh("rm /home/nwhole/nodus/$f"); all++ }
  for(slow in listOf(false,true)) for(n in listOf(0,1,8191,8192,32767,32768,32769,65536,1048576,5_000_003)) one(n,slow)
  val gate=kotlinx.coroutines.sync.Semaphore(8); coroutineScope{ repeat(24){ i-> launch(Dispatchers.IO){ gate.acquire(); try{ one(300_000+i*7919,i%2==0) } finally { gate.release() } } } }
  val t=System.nanoTime(); assertEquals(-1,l.run("kill -9 \$PPID"){}); println("SIGNAL ${(System.nanoTime()-t)/1e9}"); assertTrue(System.nanoTime()-t<1_000_000_000); assertTrue(l.alive); assertEquals(0,l.run("true"){})
  assertEquals(9,l.run("exit 9"){}); withContext(Dispatchers.IO){ l.close() }; println("WHOLE $all") } }
