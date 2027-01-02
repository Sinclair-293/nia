package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
class SshUnit {
  @Test fun all(){
    for ((a,b) in listOf("/ssh id" to "id","/SSH  gdb -v " to "gdb -v","/ssh" to "","/ssh a\nb" to "a\nb","/sshd x" to null,"ssh x" to null,"/ssh는 뭐야" to null,"x /ssh id" to null)) assertEquals(a,b,Ssh.parse(a))
    assertNull(Ssh.problem("a\n\tb")); assertNotNull(Ssh.problem(" ")); assertNotNull(Ssh.problem("a\u200bb")); assertNotNull(Ssh.problem("a\u001b[8mb")); assertNotNull(Ssh.problem("a\rb")); assertNotNull(Ssh.problem("x".repeat(8001))); assertNotNull(Ssh.problem("a\n".repeat(200)+"b")); assertNull(Ssh.problem("a\n".repeat(199)+"b"))
    assertEquals("u@h",Ssh.target(SshServer("h",22,"u"))); assertEquals("u@[fd7a::1]:2222",Ssh.target(SshServer("fd7a::1",2222,"u")))
    assertTrue("SIGSEGV" in Ssh.exitStatus(139,"0.1")); assertTrue("60" in Ssh.exitStatus(137,"65.0")); assertTrue("SIGKILL" in Ssh.exitStatus(137,"2.0")); assertEquals("종료 코드 1 · 0.1초",Ssh.exitStatus(1,"0.1"))
    val r=Ssh.report("id","","[진행 중]"); assertEquals("> /ssh id\n[진행 중]",r); assertEquals("> /ssh id\n중단됨",Netcat.interrupted(r,"중단됨")); assertNull(Netcat.interrupted("> /ssh id\n종료 코드 0","x"))
    val rnd=java.util.Random(3); repeat(300){ val e=Excerpt(100,50); val all=java.io.ByteArrayOutputStream(); repeat(rnd.nextInt(12)){ val b=ByteArray(rnd.nextInt(60)){ ('a'+rnd.nextInt(26)).code.toByte() }; e.add(b); all.write(b) }; val x=all.toString(); val t=e.text(); if (x.length<=150) assertEquals(x,t) else { assertTrue(t.startsWith(x.take(100)+"\n(")); assertTrue(t.endsWith(")\n"+x.takeLast(50))); assertTrue("${x.length-150}바이트" in t) } }
    val s=AppSettings(); assertNull(s.activeSsh); assertFalse("[SSH]" in PromptBuilder.build(s,Personalization())); assertFalse("[SSH]" in PromptBuilder.build(s.copy(sshEnabled=true),Personalization())); assertFalse("[SSH]" in PromptBuilder.build(s.copy(ssh=SshServer("secrethost",22,"secretuser")),Personalization()))
    val p=PromptBuilder.build(s.copy(sshEnabled=true,ssh=SshServer("secrethost",22,"secretuser")),Personalization()); assertTrue("```nodus-ssh" in p); assertFalse("secret" in p); println("RULE tokens ${estimateTokens(Ssh.RULE)}")
    val k=softKey(); val pub=java.security.KeyFactory.getInstance("EC"); assertEquals(104,k.blob.size)
  }
}
