package com.nodus.app
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
class OpenAiKeyUnit {
  val r=java.util.Random(7); fun an(n:Int,x:String="")=(1..n).map{ ("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"+x).let{ c-> c[r.nextInt(c.length)] } }.joinToString("")
  @Test fun finds(){ repeat(300){ val t="T3Blbk"+"FJ"
    val keys=listOf("sk-"+an(20)+t+an(20),"sk-proj-"+an(74,"_-")+t+an(74,"_-"),"sk-svcacct-"+an(58,"_-")+t+an(58,"_-"),"sk-admin-"+an(58,"_-")+t+an(58,"_-"),"sk-None-"+an(20)+t+an(20),"sk-"+(1..32).map{"0123456789abcdef"[r.nextInt(16)]}.joinToString(""))
    for (k in keys) for (w in listOf("$k","키: $k 입니다","Authorization: Bearer $k","{\"a\":\"$k\"}","curl -H 'x: $k'","a\n$k\nb","$k 와 $k")) { val f=Secrets.find(w); assertTrue(w,SecretKind.OPENAI in f); val m=Secrets.mask(w); assertFalse(m,k in m); assertFalse(m,k.takeLast(12) in m); assertTrue(m,"[REDACTED" in m); assertEquals(emptySet<SecretKind>(),Secrets.find(m)) } } }
  @Test fun others(){ assertEquals(setOf(SecretKind.OPENROUTER),Secrets.find("sk-or-v1-"+an(64))); assertEquals(setOf(SecretKind.ANTHROPIC),Secrets.find("sk-ant-api03-"+an(90,"_-")))
    val e="OPENAI_API"+"_KEY=sk-proj-"+an(40)+"9"; val m=Secrets.mask(e); assertTrue(m,m.startsWith("OPENAI_API"+"_KEY=[REDACTED")); assertFalse("sk-proj" in m) }
  @Test fun ignores(){ for (w in listOf("sk-","sk-proj-","sk-...","sk-xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx","sk-proj-xxxxxxxxxxxxxxxxxxxxxxxxxxxxx","sk-fading-circle sk-circle12 sk-chase-dot","sk-fadingCircleAnimationDelayContainer","sk-ssh-ed25519@openssh.com AAAAGnNrLXNzaC1lZDI1NTE5","sk-ecdsa-sha2-nistp256@openssh.com","task-1234567890123456789012345","disk-abcdef1234567890abcdef1234","risk-0123456789abcdef0123456789","id_ed25519_sk","0x401156 sk-buff")) assertEquals(w,emptySet<SecretKind>(),Secrets.find(w)) }
  @Test fun speed(){ val t=System.nanoTime(); Secrets.find("sk-".repeat(200000)); Secrets.find("sk-proj-"+"a_-".repeat(200000)); Secrets.find("sk-"+"a".repeat(600000)); Secrets.find("sk-proj-".repeat(80000)); val s=(System.nanoTime()-t)/1e9; println("SPEED $s"); assertTrue("$s",s<3) }
}
