package com.nodus.app
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File
fun <T> ms(n:String,f:()->T):T{ val t=System.nanoTime(); return f().also{ println("TIME $n ${(System.nanoTime()-t)/1000000}ms") } }
fun chat(vararg t:String, id:String?=null)="""{"format":"nodus-backup","sessions":[{"id":"imp1","title":"가져온","updatedAt":5,"messages":[${t.mapIndexed{i,x-> com.google.gson.Gson().toJson(mapOf("id" to (id?:"m$i"),"role" to "assistant","content" to x,"outputTokens" to 3))}.joinToString(",")}]}]}"""
abstract class Aud:UiBase(){
  fun load(json:String){ val f=File(r.activity.cacheDir,"b.json"); f.writeText(json); r.runOnUiThread{ vm.importBackup(android.net.Uri.fromFile(f)) }; wait{ vm.sessions.any{it.id=="imp1"} }; r.runOnUiThread{ vm.alert=null } }
  fun open(){ r.runOnUiThread{ vm.openSession("imp1") }; r.waitForIdle() }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xxhdpi")
class Aud2A:Aud(){
  @Test fun recentOnline(){ ready(); r.runOnUiThread{ vm.selectModel("openai/gpt-4o-mini"); vm.selectModel("openai/gpt-4o-mini:online") }; r.waitForIdle()
    r.onNodeWithContentDescription("모델 전환",useUnmergedTree=true).performClick(); r.waitForIdle(); r.onNodeWithText("최근 사용").assertExists() }
  @Test fun wideTable(){ ready(); val row="| a".repeat(1500)+"|"; load(chat("$row\n|---|\n$row\n$row")); open(); r.waitForIdle() }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xxhdpi")
class Aud2B:Aud(){
  @Test fun endId(){ ready(); load(chat("hello",id="end")); open() }
  @Test fun versionId(){ ready(); load("""{"format":"nodus-backup","sessions":[{"id":"imp1","title":"t","updatedAt":5,"messages":[{"id":"a","role":"assistant","content":"one","outputTokens":1},{"id":"b","role":"assistant","content":"two","outputTokens":1,"versions":[{"id":"a","role":"assistant","content":"old"}],"versionIndex":1}]}]}"""); open()
    r.runOnUiThread{ vm.showVersion(vm.current.messages[1],0) }; r.waitForIdle() }
  @Test fun nanCost(){ ready(); load("""{"format":"nodus-backup","sessions":[{"id":"imp1","title":"t","updatedAt":9,"messages":[{"id":"a","role":"assistant","content":"one","cost":"NaN","seconds":1e999}]}]}"""); open(); val f=File(vm.getApplication<android.app.Application>().filesDir,"sessions/imp1.json"); assertEquals("t",vm.sessions.first{it.id=="imp1"}.title); assertNull(vm.current.messages[0].cost); val t0=System.nanoTime(); val saved={ f.exists() && f.readText().contains("\"updatedAt\":9") }; while(!saved() && System.nanoTime()-t0<10_000_000_000) Thread.sleep(50); println("NAN saved after ${(System.nanoTime()-t0)/1000000} ms"); assertTrue("저장 안 됨",saved()); assertFalse("NaN" in f.readText() || "Infinity" in f.readText()) }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xxhdpi")
class Aud2C:Aud(){
  fun big(font:Float){ org.robolectric.RuntimeEnvironment.setFontScale(font); ready(); val line="var a=1;".repeat(64*1024-1)
    r.runOnUiThread{ vm.openRepoFile(RepoFile(RepoLink("a/b","main","x.min.js","s"),line)) }; ms("view$font"){ r.waitForIdle() }
    ms("edit$font"){ r.onNodeWithText("직접 편집").performClick(); r.waitForIdle() } }
  @Test fun oneLine1()=big(1f)
  @Test fun oneLine2()=big(2f)
  @Test fun list(){ ready(); load(chat("- a\n".repeat(5000))); ms("list5000"){ open() } }
}
class Aud2D{
  @Test fun hexLong(){ for(n in listOf(20_000,100_000,400_000)) ms("hex$n"){ runLocalCommand("/hex "+"9".repeat(n)) } }
  @Test fun ncBytes(){ val b=ByteArray(65536){0xE0.toByte()}; repeat(3){ ms("nc"){ Netcat.report("/nc a 1","x",b,b,"") } }; val rnd=ByteArray(65536).also{java.util.Random(1).nextBytes(it)}; repeat(3){ ms("ncr"){ Netcat.report("/nc a 1","x",rnd,rnd,"") } } }
  @Test fun math(){ for(u in listOf("\\text{","^{","_{","\\sqrt{","\\frac{","{\\text{")){ val k=4900/(u.length+1); val t="\\("+u.repeat(k)+"x"+"}".repeat(k)+"\\)"; ms("math $u ${t.length}"){ renderMath(t) } }
    ms("many"){ renderMath(("\\("+"\\text{".repeat(600)+"x"+"}".repeat(600)+"\\) ").repeat(14)) } }
}
