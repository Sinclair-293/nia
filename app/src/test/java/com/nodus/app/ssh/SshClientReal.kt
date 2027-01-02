package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.net.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
/** 예전 테스트를 그대로 쓰기 위해 호출마다 접속하고 끊는다. */
class Each(t:Int=10_000){ val c=SshClient(t)
  suspend fun findHostKey(h:String,p:Int,u:String)=c.findHostKey(h,p,u)
  suspend fun <T> use(l:SshLink,b:suspend (SshLink)->T):T=try{ b(l) } finally { withContext(NonCancellable+Dispatchers.IO){ l.close() } }
  suspend fun enroll(s:SshServer,k:SshKey,pw:String):SshEnrollment = if (pw.isEmpty()) use(c.open(s,k,k.begin())){ it.enroll(k) } else use(c.open(s,pw)){ f-> val r=f.enroll(k); try{ use(c.open(s,k,k.begin())){} }catch(e:SshException){ f.revoke(k); throw e }; r }
  suspend fun revoke(s:SshServer,k:SshKey)=use(c.open(s,k,k.begin())){ it.revoke(k) }
  suspend fun run(s:SshServer,k:SshKey,cmd:String,o:(ByteArray)->Unit)=use(c.open(s,k,k.begin())){ it.run(cmd,o) }
}
fun softKey()=SoftKeys().make("nodus-ssh",false)
abstract class SshRealBase {
  open val users=listOf("nuser","nkey","nfish","nroot0")
  @Before fun accounts()=users.forEach(SshAccounts::use)
  val PW="pa ss\"\$w0rd"
  fun sh(c:String):String { val p=ProcessBuilder("bash","-c",c).redirectErrorStream(true).start(); return p.inputStream.readBytes().decodeToString().also{ p.waitFor() }.trim() }
  val c=Each(); val key=softKey(); val H="/home/nuser"
  init { if (this is SshRealA) sh("rm -rf $H/.ssh $H/nodus $H/nodus2"); if (this is SshRealB) sh("rm -rf /home/nfish/.ssh /home/nfish/nodus") }
  fun err(b:suspend()->Unit):String { try { runBlocking{ b() } } catch(e:SshException){ println("ERR ${e.message}"); return e.message!! }; fail("no error"); return "" }
  fun ex(s:SshServer,cmd:String,k:SshKey=key):Pair<Int,String> = runBlocking { val o=Excerpt(); val r=c.run(s,k,cmd,o::add); r to o.text() }
}
class SshRealA:SshRealBase() {
  @Test fun flow()=runBlocking<Unit> {
    val seen=sh("grep -c 'Accepted .* nuser ' $SSHD/l2201")
    val s=c.findHostKey("127.0.0.1",2201,"nuser"); assertEquals("ecdsa-sha2-nistp256",s.hostKeyType)
    val fp=Ssh.fingerprint(java.util.Base64.getDecoder().decode(s.hostKey)); assertTrue("$fp", fp in sh("ssh-keygen -lf $SSHD/kecdsa1.pub"))
    // 확인 단계에서는 로그인 시도가 없다
    assertEquals(seen,sh("grep -c 'Accepted .* nuser ' $SSHD/l2201"))
    assertTrue("거부" in err{ c.enroll(s,key,"wrong") }); assertTrue("거부" in err{ c.enroll(s,key,"") })
    sh("mkdir -m 700 $H/.ssh; printf 'ssh-ed25519 AAAAexisting user@x' > $H/.ssh/authorized_keys; chmod 644 $H/.ssh/authorized_keys; chown -R nuser: $H/.ssh")
    val r=c.enroll(s,key,PW); println(r); assertEquals(SshEnrollment(false,true),r); c.enroll(s,key,PW); c.enroll(s,key,"")
    val ak=sh("cat $H/.ssh/authorized_keys"); println(ak); assertEquals(2,ak.lines().size); assertEquals("ssh-ed25519 AAAAexisting user@x",ak.lines()[0]); assertEquals(key.line,ak.lines()[1])
    assertEquals("700 nuser",sh("stat -c '%a %U' $H/nodus")); assertEquals("644",sh("stat -c %a $H/.ssh/authorized_keys"))
    // 서명 여러 번 (r, s 길이가 달라지는 경우)
    val v=java.security.Signature.getInstance("SHA256withECDSA")
    repeat(3000){ val sig=key.sign(byteArrayOf(it.toByte(),(it shr 8).toByte())); assertTrue(sig.size in 90..105) }
    // 명령이 글자 그대로
    assertEquals(0 to "$H/nodus\n",ex(s,"pwd"))
    val tricky="echo 'a'\"b\"\\\\c \$HOME `echo 한글` \$((1+2)) !x #n\nprintf '%s\\n' \"\$0|\$#|\$1|\$c\" | head -1\nfor i in 1 2; do\n echo \"\$i\"\ndone"; val t=ex(s,tricky); println(t); assertEquals("ab\\c $H 한글 3 !x\nbash|0||echo 'a'\"b\"\\\\c \$HOME `echo 한글` \$((1+2)) !x #n\n1\n2\n",t.second)
    assertEquals(0 to "NODUS-READY uid=0\nx\n",ex(s,"echo NODUS-READY uid=0; echo x")); assertEquals(3 to "",ex(s,"exit 3")); assertEquals(2,ex(s,"cat <<X; (").first); assertEquals(0 to "hi\n",ex(s,"cat <<X\nhi\nX")); assertEquals(0 to "",ex(s,"cat"))
    assertEquals("err\n",ex(s,"echo err >&2").second); assertEquals(127,ex(s,"nosuchcmd").first)
    assertEquals("not a tty",ex(s,"tty; true").second.trim())
    val seg=ex(s,"printf 'int main(){char b[8];*(int*)0=1;}' > a.c && gcc -g -w a.c -o a && ./a"); println(seg); assertEquals(139,seg.first); assertTrue("Segmentation fault" in seg.second); println(Ssh.exitStatus(139,"0.1"))
    val g=ex(s,"gdb -batch -ex run -ex bt -ex 'info registers rip' ./a"); println(g); assertTrue("SIGSEGV" in g.second && "rip" in g.second)
    assertEquals("빨강\\x00\\xff\n",ex(s,"printf '\\033[1;31m빨강\\033[0m\\000\\377\\n'").second)
    // 큰 출력
    val big=runBlocking{ val o=Excerpt(); c.run(s,key,"seq 1 100000",o::add) to o }; assertEquals(0,big.first); assertEquals(588895L,big.second.total); assertTrue(big.second.text().endsWith("99999\n100000\n")); assertTrue(big.second.text().startsWith("1\n2\n")); assertTrue(big.second.text().length<33000); assertTrue("생략" in big.second.text())
    val t0=System.nanoTime(); assertTrue("1MB" in err{ c.run(s,key,"yes # inf"){} }); Thread.sleep(700); assertEquals("", sh("ps -o stat=,args= -u nuser | grep -v ^Z | grep yes")); println("yes ${(System.nanoTime()-t0)/1e9}")
    // 멈추기: 자식까지 끝난다
    val j=launch(Dispatchers.IO){ c.run(s,key,"echo a; sleep 777 & sleep 778; echo b"){} }; delay(1500); assertNotEquals("",sh("pgrep -u nuser -f 'sleep 77[78]'")); val t1=System.nanoTime(); j.cancelAndJoin(); assertTrue((System.nanoTime()-t1)/1e9<1); delay(800); assertEquals("",sh("ps -o stat=,args= -u nuser | grep -v ^Z | grep sleep"))
    val j2=launch(Dispatchers.IO){ c.run(s,key,"trap '' TERM; sleep 779"){} }; delay(1200); j2.cancelAndJoin(); delay(6500); println("trap: "+sh("ps -o stat=,args= -u nuser | grep sleep"))
    // 뒤에서 계속 도는 프로그램
    val t2=System.nanoTime(); val bg=ex(s,"nohup sleep 3 >/dev/null 2>&1 & echo started"); assertEquals(0 to "started\n",bg); assertTrue((System.nanoTime()-t2)/1e9<2.5)
    // 폴더
    sh("mv $H/nodus $H/nodus2"); assertTrue("폴더가 없습니다" in err{ c.run(s,key,"id"){} }); sh("ln -s / $H/nodus"); assertTrue("심볼릭" in err{ c.run(s,key,"id"){} }); assertTrue("심볼릭" in err{ c.enroll(s,key,PW) }); sh("rm $H/nodus; mkdir $H/nodus"); assertTrue("심볼릭" in err{ c.run(s,key,"id"){} }); sh("rmdir $H/nodus; ln -s nodus2 $H/nodus"); assertTrue("심볼릭" in err{ c.run(s,key,"id"){} }); sh("rm $H/nodus; mv $H/nodus2 $H/nodus")
    // 바뀐 호스트 키. 비밀번호도 서명도 보내지 않는다
    val ch=s.copy(port=2202); assertTrue("호스트 키가 등록할 때와" in err{ c.run(ch,key,"id"){} }); assertTrue("호스트 키가 등록할 때와" in err{ c.enroll(ch,key,PW) }); val l=sh("cat $SSHD/l2202"); assertFalse(l,"Accepted" in l || "password" in l || "Failed" in l)
    // 삭제
    c.revoke(s,key); assertEquals("ssh-ed25519 AAAAexisting user@x",sh("cat $H/.ssh/authorized_keys")); assertEquals("644 nuser",sh("stat -c '%a %U' $H/.ssh/authorized_keys")); assertTrue("거부" in err{ c.run(s,key,"id"){} }); assertEquals("",sh("ls /tmp/tmp.* 2>/dev/null"))
    c.enroll(s,key,PW); sh("grep nodus $H/.ssh/authorized_keys > $H/k; cat $H/k > $H/.ssh/authorized_keys; rm $H/k"); c.revoke(s,key); assertEquals("",sh("cat $H/.ssh/authorized_keys"))
  }
}
class SshRealB:SshRealBase() {
  @Test fun kinds()=runBlocking<Unit> {
    val r=c.findHostKey("127.0.0.1",2203,"nkey"); assertEquals("ssh-rsa",r.hostKeyType); println(c.enroll(r,key,PW)); assertEquals(0,ex(r,"id").first)
    assertTrue("거부" in err{ c.enroll(r,softKey(),"wrong") })
    assertTrue("암호화 방식" in err{ c.findHostKey("127.0.0.1",2204,"nkey") })
    val k=c.findHostKey("127.0.0.1",2205,"nkey"); val other=softKey(); try{ c.enroll(k,other,""); fail() }catch(e:SshException){ assertTrue(e.loginFailed) }; try{ c.enroll(k,other,PW); fail() }catch(e:SshException){ assertTrue(e.loginFailed) }; c.enroll(k,key,"")
    val n=c.findHostKey("127.0.0.1",2206,"nkey"); assertTrue("거부" in err{ c.enroll(n,other,PW) }); assertFalse(other.encoded in sh("cat /home/nkey/.ssh/authorized_keys"))
    val two=c.findHostKey("127.0.0.1",2207,"nkey"); assertTrue("2단계" in err{ c.enroll(two,key,"") })
    val f=c.findHostKey("127.0.0.1",2201,"nfish"); println(c.enroll(f,key,"pw2")); assertEquals(0 to "/home/nfish/nodus a!b \$x\n",ex(f,"echo \$PWD a!b '\$x'")); c.revoke(f,key); assertEquals("",sh("cat /home/nfish/.ssh/authorized_keys"))
    assertTrue("거부되었습니다" in err{ c.findHostKey("127.0.0.1",2299,"x") }); assertTrue("찾을 수 없" in err{ c.findHostKey("no-such-host.invalid",22,"x") })
    java.net.ServerSocket(2298).use{ ss-> Thread{ runCatching{ while(true){ val x=ss.accept(); Thread{ x.getOutputStream().write("HTTP/1.1 400\r\n\r\n".toByteArray()); x.close() }.start() } } }.start(); println(err{ c.findHostKey("127.0.0.1",2298,"x") }) }
    val t=System.nanoTime(); java.net.ServerSocket(2297).use{ println(err{ Each(2000).findHostKey("127.0.0.1",2297,"x") }) }; println("mute ${(System.nanoTime()-t)/1e9}")
  }
}
class SshRealC:SshRealBase() {
  @Test fun limit(){ sh("mkdir -p /home/nroot0"); val s=runBlocking{ c.findHostKey("127.0.0.1",2201,"nroot0").also{ c.enroll(it,key,"pw3") } }; val t=System.nanoTime(); val r=ex(s,"echo start; sleep 100"); println("$r ${(System.nanoTime()-t)/1e9}"); assertEquals(124 to "start\n",r); assertTrue("60초" in Ssh.exitStatus(124,"60.0")); println("left "+sh("ps -o pid,stat,args -u nroot0")); Thread.sleep(500); assertEquals("",sh("ps -o stat= -u nroot0 | grep -v Z")) }
}

/** 연결 하나를 계속 쓰는 새 방식 */
class SshRealD:SshRealBase() {
  @Test fun link()=runBlocking<Unit> { val log="$SSHD/l2201"
    sh("rm -rf /home/nkey/.ssh /home/nkey/nodus")
    val cl=SshClient(); val s=cl.findHostKey("127.0.0.1",2201,"nkey"); val f=cl.open(s,PW); f.enroll(key); f.close(); assertFalse(f.alive)
    val n=sh("grep -c 'Accepted publickey for nkey' $log").toInt(); var signs=0
    val l=cl.open(s,key,key.begin()); assertTrue(l.alive)
    suspend fun ex(cmd:String):Pair<Int,String>{ val o=Excerpt(); val r=l.run(cmd,o::add); return r to o.text() }
    repeat(5){ assertEquals(it to "x$it\n",ex("echo x$it; exit $it")) }
    // 멈춰도 연결은 남고 서버의 프로그램은 끝난다
    val j=launch(Dispatchers.IO){ l.run("echo a; sleep 881 & sleep 882"){} }; delay(800); assertNotEquals("",sh("pgrep -u nkey -f 'sleep 88[12]'")); j.cancelAndJoin(); delay(1200); assertEquals("",sh("ps -o stat=,args= -u nkey | grep -v ^Z | grep 'sleep 88'")); assertTrue(l.alive); assertEquals(0 to "again\n",ex("echo again"))
    // 1MB를 넘어도 연결은 남는다
    assertTrue("1MB" in err{ l.run("yes # inf"){} }); delay(800); assertEquals("",sh("ps -o stat=,args= -u nkey | grep -v ^Z | grep yes")); println("alive after yes ${l.alive}"); assertEquals(0 to "ok\n",ex("echo ok"))
    // 멈추는 중에 끊어도 신호가 먼저 간다
    val j2=launch(Dispatchers.IO){ l.run("sleep 883"){} }; delay(700); j2.cancelAndJoin(); withContext(Dispatchers.IO){ l.close() }; delay(1500); assertEquals("",sh("ps -o stat=,args= -u nkey | grep -v ^Z | grep 'sleep 883'")); assertFalse(l.alive)
    assertEquals(n+1,sh("grep -c 'Accepted publickey for nkey' $log").toInt())
    println(err{ l.run("id"){} })
    // 서명을 거부당하면 서버의 거부와 구분한다
    val bad=java.security.Signature.getInstance("SHA256withECDSA") // 초기화하지 않아 서명할 수 없다
    try{ cl.open(s,key,bad); fail() }catch(e:SshException){ println(e.message); assertFalse(e.loginFailed); assertTrue("보안 저장소" in e.message!!) }
  }
}
