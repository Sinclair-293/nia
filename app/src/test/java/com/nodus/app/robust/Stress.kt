package com.nodus.app
import com.nodus.app.logic.*
import com.nodus.app.net.*
import com.nodus.app.data.*
import org.junit.Test
class StressTest {
  private fun t(name:String, f:()->Any?) { val s=System.nanoTime(); val r=runCatching(f); val ms=(System.nanoTime()-s)/1_000_000; if(ms>60||r.isFailure) println("STRESS $name ${ms}ms ${r.exceptionOrNull()?.javaClass?.simpleName ?: "ok"}") }
  @Test fun all() {
    val n=6_000
    val inputs=mapOf(
      "stars" to "*".repeat(n), "dstar" to "**a ".repeat(n/4), "dstarX" to ("**"+"a".repeat(n)), "under" to "_".repeat(n), "tick" to "`".repeat(n), "tickA" to "`a".repeat(n/2),
      "br" to "[".repeat(n), "brp" to "[a](".repeat(n/4), "link" to "[a](https://x(".repeat(n/13), "url" to "https://"+"a".repeat(n), "urlP" to "[a](https://"+"(a)".repeat(n/3), "tilde" to "~~a".repeat(n/3),
      "dollar" to "$".repeat(n), "dollarA" to "\$a ".repeat(n/3), "bs" to "\\(".repeat(n/2), "bs2" to "\\[a".repeat(n/3), "frac" to "$$"+"\\frac{".repeat(n/6)+"$$", "nest" to "$$"+"x^{".repeat(3000)+"}".repeat(3000)+"$$", "caret" to "$$"+"^".repeat(n)+"$$",
      "pipe" to "|".repeat(n)+"\n"+"|-".repeat(n/2)+"\n", "sep" to "a|b\n"+"-| ".repeat(n/3)+"x", "hash" to "# "+" #".repeat(n/2)+"x", "sp" to " ".repeat(n)+"x", "nl" to "\n".repeat(n), "dig" to "1".repeat(n), "digdot" to "1.".repeat(n/2), "ko" to "가".repeat(n), "b64" to "aB3/".repeat(n/4), "fence" to "```\n".repeat(n/4), "fence2" to "````\n```\n".repeat(n/9), "quote" to "\"".repeat(n), "mark" to "[[1]]".repeat(n/5), "gt" to "> ".repeat(n/2))
    val fns=linkedMapOf<String,(String)->Any?>("math" to {renderMath(it)}, "segments" to {parseSegments(it)}, "inline" to {com.nodus.app.ui.inlineText(it)}, "inlineMath" to {com.nodus.app.ui.inlineText(renderMath(it))},
      "tidy" to {Compression.tidy(it)}, "mask" to {Compression.mask(it)?.restore(it)}, "fenced" to {fencedAs(it,"")}, "nc" to {Netcat.parse("/nc h 1 $it")}, "local" to {runLocalCommand("/hex $it")}, "mem" to {parseMemoryCommand("/memory $it")}, "refuse" to {RefusalDetector.isRefusal(it,null)}, "machine" to {hasMachineCode(it)}, "asm" to {com.nodus.app.ui.highlight(it,"asm")},"c" to {com.nodus.app.ui.highlight(it,"c")},"python" to {com.nodus.app.ui.highlight(it,"python")},"html" to {com.nodus.app.ui.highlight(it,"html")}, "doc" to {ArtifactPreview.document("js",it)}, "join" to {FollowUp.join("```c\n",it)}, "approve" to {needsApproval(it)}, "crlf" to {isAllCrlf(it)}, "backup" to {Backup.decodeSession(it)})
    for((fn,f) in fns) for((k,v) in inputs) t("$fn/$k"){f(v)}
    // 목록에 없는 직접 연결 모델
    println("STRESS plan unknown=" + SpendPlanner.plan(0, listOf(null), 100_000, 0.01) + " direct=" + Provider.of("anthropic/claude-mythos-9"))
  }

  @Test fun scale() {
    for (n in listOf(2000,4000,8000,16000)) {
      t2("[ x$n"){ com.nodus.app.ui.inlineText("[".repeat(n)) }
      t2("\\( x$n"){ renderMath("\\(".repeat(n)) }
    }
    for (n in listOf(500,1000,2000,3000,5000)) { t2("url() x$n"){ com.nodus.app.ui.inlineText("[a](https://"+"(a)".repeat(n)+")") }; t2("url plain $n"){ com.nodus.app.ui.inlineText("[a](https://x.com/"+"a".repeat(n)+")") } }
  }
  private fun t2(name:String,f:()->Any?){ val s=System.nanoTime(); val r=runCatching(f); println("SCALE $name ${(System.nanoTime()-s)/1_000_000}ms ${r.exceptionOrNull()?.javaClass?.simpleName ?: "ok"}") }
}
