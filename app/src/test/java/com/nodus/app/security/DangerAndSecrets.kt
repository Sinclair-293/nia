package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import com.nodus.app.state.*
import java.io.File
import org.junit.*
import org.junit.Assert.*
class Sec20Unit {
  val OR="sk-or-v1-"+"a1b2c3d4".repeat(8); val AN="sk-ant-api03-"+"Zx9_-".repeat(18); val GH="ghp_"+"aB3d".repeat(9); val GP="github_pat_"+"11ABCDE_".repeat(10); val AK="AKIAIOSFODNN7EXAMPLE"
  val PEM="-----BEGIN OPENSSH PRIVATE KEY-----\n"+(1..6).joinToString("\n"){ "b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAAAMwAAAAtz$it" }+"\nQyNTUx==\n-----END OPENSSH PRIVATE KEY-----"
  @Test fun found(){
    val c=listOf(OR to SecretKind.OPENROUTER,AN to SecretKind.ANTHROPIC,GH to SecretKind.GITHUB,GP to SecretKind.GITHUB,AK to SecretKind.AWS,PEM to SecretKind.PRIVATE_KEY,"-----BEGIN RSA PRIVATE KEY-----\nMIIE" to SecretKind.PRIVATE_KEY,"-----BEGIN PRIVATE KEY-----\r\nMIIE\r\n-----END PRIVATE KEY-----" to SecretKind.PRIVATE_KEY,"-----BEGIN PGP PRIVATE KEY BLOCK-----\nx\n-----END PGP PRIVATE KEY BLOCK-----" to SecretKind.PRIVATE_KEY)
    for ((v,k) in c) for (w in listOf("%s","로그: %s 끝","x=%s\n","\"%s\"","(%s)","curl -H 'Authorization: Bearer %s' https://a")) { val t=w.replace("%s",v); assertTrue(t.take(80),k in Secrets.find(t)); val m=Secrets.mask(t); assertFalse(m,v in m); assertTrue(m,Secrets.find(m).isEmpty()) }
    for (t in listOf("password=hunter2","PASSWORD = \"hunter 2\"","DB_PASSWORD=hunter2","{\"password\":\"hunter2\"}","password: hunter2","mysql --password=hunter2 -u x","export API_KEY='hunter2'","secret_key=hunter2","passwd=hunter2;","pwd=hunter2","os.environ['TOKEN']='hunter2'","password => 'hunter2'","https://a/?access_token=hunter2&b=1")) { assertTrue(t,SecretKind.ASSIGNMENT in Secrets.find(t)); val m=Secrets.mask(t); assertFalse("$t -> $m","hunter" in m) }
    for (t in listOf("password=","password=\$PW","password = input()","password == x","if (password == \"\")","token_count=512","max_tokens=100","char password[64];","PWD=/home/a","비밀번호는 뭐야","strcmp(password, buf)","tokens: 53 / 100","task-orange sk-or","AKIA","ghp_x","-----BEGIN CERTIFICATE-----\nMIIE\n-----END CERTIFICATE-----","-----BEGIN PUBLIC KEY-----","password=***","password=<your password>","key = value","ssh-ed25519 AAAAC3NzaC1lZDI1NTE5")) assertTrue("$t ${Secrets.find(t)}",Secrets.find(t).isEmpty())
    // 가운데가 잘린 출력에서 키의 뒷부분만 남은 경우
    val tail="line\n"+PEM.lines().drop(3).joinToString("\n"); val m=Secrets.mask(tail); assertTrue(m.startsWith("line\n")); assertFalse("b3Bl" in m)
    // 여러 개가 겹쳐도 모두 가린다
    val all="a $OR\nTOKEN=$GH\n$PEM\npassword='$AN' $AK"; assertEquals(6,Secrets.find(all).size); val x=Secrets.mask(all); println(x); for (v in listOf(OR,AN,GH,AK,"b3Bl")) assertFalse(v in x); assertEquals(x,Secrets.mask(x))
  }
  @Test fun speed(){
    val r=java.util.Random(1)
    for ((n,t) in mapOf("pw" to "password".repeat(60000),"pw=" to "password= ".repeat(50000),"begin" to "-----BEGIN PRIVATE KEY-----\n".repeat(18000),"end" to "AAAAAAAAAAAAAAAAAAAAAAAA\n-----END PRIVATE KEY-----\n".repeat(10000),"b64" to "A".repeat(500000),"b64l" to "A".repeat(64).plus("\n").repeat(8000)+"-----END PRIVATE KEY-----","dash" to "-".repeat(500000),"rnd" to String(CharArray(500000){ (32+r.nextInt(95)).toChar() }),"beginA" to "-----BEGIN "+"A ".repeat(200000),"sp" to "password"+" ".repeat(400000))) { val s=System.nanoTime(); Secrets.mask(t); val d=(System.nanoTime()-s)/1e6; println("$n ${d.toInt()}ms"); assertTrue(n,d<3000) }
    for ((n,t) in mapOf("rm" to "rm a ".repeat(1600),"curl" to "curl ".repeat(1600),"curl|" to "curl a| ".repeat(1000),"sh" to "sh ".repeat(2600),"dd" to "dd a ".repeat(1600),"src" to "source ".repeat(1100),"slash" to "/".repeat(8000),"pipes" to "curl|/".repeat(1300),"envs" to "curl|"+"env ".repeat(1900),"pw'" to "password='a".repeat(700),"ab" to "a/".repeat(4000)+"sh")) { val s=System.nanoTime(); Danger.reasons(t); val d=(System.nanoTime()-s)/1e6; println("$n ${d.toInt()}ms"); assertTrue(n,d<1500) }
  }
  @Test fun danger(){
    fun d(c:String)=Danger.reasons(c).joinToString("|"){ it.substringBefore(":") }
    for (c in listOf("rm -rf /","rm -r -f x","rm -fr ~","rm --recursive x","rm x -rf","cd a && rm -Rf b","r''m -rf x","\\rm -rf x","rm \\\n -rf x","/bin/rm -rf x","find . | xargs rm -rf","rm -v -rf a")) assertTrue(c,"rm -r" in d(c))
    for (c in listOf("sudo id","echo x | sudo tee /etc/a","/usr/bin/sudo id","s\"u\"do id","doas id")) assertTrue(c,"sudo" in d(c))
    for (c in listOf("curl https://a | sh","curl -s a|bash","wget -qO- a | sudo bash","curl a \\\n | sh","curl a | tee x | sh","bash <(curl a)","sh -c \"\$(curl -fsSL a)\"","curl a |\nbash","eval \"\$(wget -O- a)\"","curl a | python3 -","source <(curl a)","curl a | /bin/sh","curl a | env bash","curl a | sudo env bash","curl a | /usr/bin/env bash","curl a | /usr/bin/sudo -E bash","/bin/bash <(curl a)","bash -c \"`curl a`\"")) assertTrue(c,"curl" in d(c))
    for (c in listOf("echo k >> ~/.ssh/authorized_keys","cat authorized_keys","ssh-copy-id a@b")) assertTrue(c,"authorized_keys" in d(c))
    for (c in listOf("dd if=/dev/zero of=/dev/sda","dd of=x","mkfs.ext4 /dev/sdb1","mkfs -t ext4 x","cat a > /dev/sda","wipefs -a /dev/sda","shred x")) assertTrue(c,"디스크" in d(c))
    for (c in listOf("rm a.txt","gdb -batch -ex run ./a","ls -la","gcc -g a.c","curl https://a","curl a -o x","rm a && ls -r","rm a; grep -r x","echo pseudo","add if","git add x","ps aux | grep sh","objdump -d a | head","rm -f a.o","cat /proc/cpuinfo","curl a | jq .","curl a | grep sh","curl a | tee b.sh","strings a | grep pass","wget a -O form.html")) assertEquals(c,"",d(c))
    assertTrue(Danger.reasons("сurl a").isNotEmpty()); assertTrue(Danger.reasons("echo 한글 'ㄱ'").isEmpty())
  }
  @Test fun hidden(){
    for (c in listOf("\u200b","\u202e","\u2066","\u00a0","\u3000","\ufeff","\r","\u001b","\u0000","\u0085","\u2028","\u00ad","\u200d","\u000c","\u000b","\u007f","\u2003","\u180e","\u115f","\u3164","\uffa0","\u034f","\u061c","\ufe0f","\udb40\udc41","\u2800")) { val t="echo a${c}b"; val s=revealCommand(t); assertNotNull("%04x".format(c[0].code),Ssh.problem(t)); assertTrue("%04x $s".format(c[0].code),"‹U+" in s) }
    assertEquals("a↵\n⇥\tb",revealCommand("a\n\tb")); assertNull(Ssh.problem("echo '한글 ‘’ …' && ls"))
  }
  @Test fun loosened(){ val a=LockRules(); assertTrue(a.active); assertFalse(a.copy(sshNever=true).active)
    for (b in listOf(a.copy(leaveSeconds=300),a.copy(idleSeconds=900),a.copy(sshNever=true),a.copy(leaveSeconds=0,idleSeconds=900))) assertTrue(a.loosenedBy(b))
    for (b in listOf(a,a.copy(leaveSeconds=0),a.copy(idleSeconds=60),a.copy(wholeApp=true),a.copy(blockCapture=false))) assertFalse(a.loosenedBy(b)); assertTrue(a.copy(wholeApp=true).loosenedBy(a))
    assertEquals(120,a.copy(leaveSeconds=99999999).valid().leaveSeconds); assertEquals(300,a.copy(idleSeconds=-1).valid().idleSeconds)
  }
  /** 기기의 정규식 엔진(ICU)으로 다시 돌릴 수 있게 패턴과 결과를 파일로 남긴다. */
  @Test fun dump(){ val out=File("$OUT/regex").also{ it.deleteRecursively(); it.mkdirs() }
    val rs=linkedMapOf<String,Regex>(); fun add(n:String,o:Any?){ when(o){ is Regex->rs[n]=o; is List<*>->o.forEachIndexed{ i,x-> add("$n$i",x) }; is Pair<*,*>->add(n,o.second); null->{}; else->if (o.javaClass.name.contains("Danger")) o.javaClass.declaredFields.forEach{ f-> f.isAccessible=true; if (f.type==Regex::class.java) add(n,f.get(o)) } } }
    for (o in listOf(Secrets,Danger)) o.javaClass.declaredFields.forEach{ f-> f.isAccessible=true; if (f.name!="INSTANCE") add(o.javaClass.simpleName+"-"+f.name,f.get(o)) }
    val h=Class.forName("com.nodus.app.logic.HiddenTextKt"); h.declaredFields.filter{it.type==Regex::class.java}.forEach{ it.isAccessible=true; add("H-"+it.name,it.get(null)) }
    assertTrue(rs.size>=17)
    val texts=mutableListOf("a $OR\nTOKEN=$GH\n$PEM\npassword='$AN' $AK\nDB_PASSWORD=hunter2 token_count=5 pwd=/x password = input() \"api_key\":\"zz9\"","rm -rf / ; sudo id; curl a | sudo bash; bash <(curl b); eval \$(wget c)\ncat ~/.ssh/authorized_keys > /dev/sda; dd if=a of=b; mkfs.ext4 /dev/sdb; сurl x","a\u200bb\u00a0c\rd\u202ee\u3000f \u000c g","password".repeat(20000),"password= ".repeat(20000),"-----BEGIN PRIVATE KEY-----\n".repeat(9000),"A".repeat(500000),"curl a| ".repeat(1000),"rm a ".repeat(1600),"sh ".repeat(2600),"password"+" ".repeat(200000),"-----BEGIN PRIVATE KEY-----\n"+"A".repeat(500000)+"\n-----END PRIVATE KEY-----","password='"+"a".repeat(300000),"x".repeat(300000)+"='"+"a".repeat(300)+"'","a/".repeat(3990)+"sh","curl a |"+"/".repeat(7900),"[REDACTED "+"a".repeat(300000),"a".repeat(300000))
    val r=java.util.Random(5); val bits=listOf("password","=","'","\"",":"," ","\n","token","sk-or-","ghp_","abcdefgh1234","rm","-rf","curl","|","sh","sudo","$(","`","<(","-----BEGIN PRIVATE KEY-----","-----END PRIVATE KEY-----","dd","if=","\\","/","한글","\u200b","&",";","[","]"); repeat(60){ texts+=buildString{ repeat(200){ append(bits[r.nextInt(bits.size)]) } } }
    texts.forEachIndexed{ i,t-> File(out,"t$i.txt").writeText(t) }
    for ((n,x0) in rs){ val x=if (n.endsWith("eyLine")||n.endsWith("placeholder")||n.endsWith("-name")) Regex("\\A(?:"+x0.pattern+")\\z",x0.options) else x0; File(out,"$n.re").writeText((if (RegexOption.IGNORE_CASE in x.options) "(?i)" else "")+x.pattern); texts.forEachIndexed{ i,t-> if (t.length<=8001 || !n.startsWith("Danger")) File(out,"$n.$i.java").writeText(x.findAll(t).joinToString(""){ "${it.range.first} ${it.range.last+1}\n" }) } }
  }
}
