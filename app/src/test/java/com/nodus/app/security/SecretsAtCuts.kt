package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import org.junit.Assert.*
import org.junit.Test
/** 자른 자리에 걸린 비밀도 다른 조각과 Planner에게 새지 않아야 한다. 토큰은 시험용으로 만든 가짜다. */
class LeakUnit {
  private val body = (0 until 60).joinToString("") { "abcdefghijklmnopqrstuvwxyz0123456789"[(it * 7 + 3) % 36].toString() }
  private val key = "sk-or-v1-$body"
  private val pem = "-----BEGIN OPENSSH PRIVATE KEY-----\n" + (0 until 12).joinToString("\n") { "Line%02d".format(it) + "Qk1".repeat(20) } + "\n-----END OPENSSH PRIVATE KEY-----"
  private fun ans(t: String) = ChatMessage(role = Role.ASSISTANT, content = t)
  private fun work(text: String, turns: List<ChatMessage> = emptyList()) = Parallel(goals = listOf(Goal("g")), limit = 3, pieces = listOf(
    Piece("a", "task a", done = true, answer = ans(text), turns = turns), Piece("b", "task b", after = listOf(0)), Piece("c", "task c")))
  /** 키가 4글자 넘게 이어져 남았는지 */
  private fun leaked(s: String?) = s != null && body.windowed(12).any { it in s }
  private fun sweep(name: String, max: Int, build: (Parallel) -> String?): Int { var n = 0; var total = 0
    // 키가 자르는 자리를 지나가도록 한 글자씩 옮긴다
    for (at in listOf(max * 2 / 3, 5000)) for (d in 0..70) { val pre = "x ".repeat(at).take(at - d - 1) + " "; val t = pre + key + " " + "y ".repeat(max); total++; if (leaked(build(work(t)))) n++ 
      val u = "x ".repeat(max) + key.let { " $it " } + "y ".repeat(max).take(max - max * 2 / 3 - d); total++; if (leaked(build(work(u)))) n++ }
    println("LEAK $name $n / $total"); return n }
  private val q = listOf(ChatMessage(role = Role.USER, content = "do it"))
  @Test fun all() { var n = 0
    n += sweep("다음 조각에 주는 결과", 40000) { w -> Planner.message(w.pieces[1], 1, w, q)?.content?.let(Secrets::mask) }
    n += sweep("다른 조각에 주는 메모", 400) { w -> Planner.message(w.pieces[2], 2, w, q)?.content?.let(Secrets::mask) }
    n += sweep("끝났다는 소식", 400) { w -> Planner.news(w, 2, 0, emptySet())?.let(Secrets::mask) }
    n += sweep("Planner 보고", 8000) { w -> Secrets.mask(Planner.report(q, w, emptySet())) }
    n += sweep("기록 보기", 8000) { w -> Planner.trace("1", w, 2)?.let(Secrets::mask) }
    val t = Planner.trace("Line05", work("done", listOf(ans("cat key"), ChatMessage(role = Role.NOTICE, content = pem))), 2)?.let(Secrets::mask); println("LEAK 개인키 줄 찾기 ${t != null && "Qk1Qk1" in t}")
    if (t != null && "Qk1Qk1" in t) n++
    assertEquals(0, n) }
  /** 뒷부분만 남길 때 자른 자리가 키 한가운데를 지나가게 한다. */
  @Test fun tails() { var n = 0
    for ((name, before, after) in listOf(Triple("줄", "line\n", "\nnext line\n"), Triple("띄어쓰기", "a b ", " c d "), Triple("JSON", "{\"k\":\"", "\",\"n\":1,"))) {
      fun fill(unit: String, size: Int) = unit.repeat(size / unit.length + 1).take(size)
      var ssh = 0; var log = 0
      for (d in 0..70) { val end = fill(after, 8192 - d); val e = Excerpt(); e.add((fill(before, 30000 / before.length * before.length) + key + end).toByteArray()); if (leaked(Secrets.mask(e.text()))) ssh++
        val shown = e.text(); val omitted = Regex("(\\d+)바이트 생략").find(shown)!!.groupValues[1].toInt(); assertTrue("$name $d", end.takeLast(7000) in shown); assertEquals(30000 / before.length * before.length + key.length + end.length, omitted + shown.length - "\n(중간의 ${omitted}바이트 생략)\n".length)
        val l = ErrorAnalysis.fromLog(fill(before, 30000 / before.length * before.length) + key + fill(after, 7999 - d) + "x"); if (leaked(Secrets.mask(l))) log++; assertTrue("(앞부분 생략)" in l) }
      println("LEAK $name: SSH 출력 $ssh / 71, 에러 로그 $log / 71"); n += ssh + log }
    val e = Excerpt(); e.add("a".repeat(30000).toByteArray()); assertTrue(e.text().endsWith("a".repeat(8192)))
    assertEquals(0, n) }
}
