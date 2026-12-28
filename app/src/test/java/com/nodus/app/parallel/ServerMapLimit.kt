package com.nodus.app
import com.nodus.app.data.Asset
import com.nodus.app.logic.*
import org.junit.Assert.*
import org.junit.Test
/** 지도의 글자 수 제한만 본다. 값은 뜻 없는 이름이다. */
class MapCut {
  val parts=List(200){ Asset("file","item-$it","","plain note number $it",1000L-it) }
  val kinds=listOf("finding","fact")
  @Test fun nothingLost(){ for(max in listOf(3000,4000,8000)){ val all=parts+kinds.flatMap{ k-> List(10){ Asset(k,"note-$k-$it","","text $it",500L-it) } }
    val out=Evidence.map(all,max); println("MAX $max len=${out.length} parts=${out.lines().count{ it.startsWith("- file") }} "+kinds.map{ k-> k to out.lines().count{ it.startsWith("- $k ") } })
    assertTrue("한도",out.length<=max); kinds.forEach{ k-> assertEquals(k,10,out.lines().count{ it.startsWith("- $k ") }) }; assertTrue("최근 것부터","item-0:" in out); assertTrue("빠졌다고 알림","not shown" in out) } }
  @Test fun small(){ val all=parts.take(5)+Asset("finding","x"); assertEquals(6,Evidence.map(all,4000).trim().lines().size); assertFalse("not shown" in Evidence.map(all,4000)); assertEquals("",Evidence.map(emptyList(),4000)) }
  @Test fun longOne(){ val all=listOf(Asset("finding","L".repeat(3900)),Asset("finding","short"))+parts; val out=Evidence.map(all,4000); assertTrue("긴 것 하나가 나머지를 막지 않는다","finding short" in out && out.length<=4000) }
  @Test fun saved(){ val full=List(300){ Asset("file","item-$it",time=1000L-it) }; val notes=kinds.flatMap{ k-> List(10){ Asset(k,"$k-$it") } }
    val m=Evidence.merge(full,notes,300); assertEquals(300,m.size); kinds.forEach{ k-> assertEquals(k,10,m.count{ it.kind==k }) }; assertEquals("오래된 자산부터 버린다",List(280){ "item-$it" },m.filter{ it.kind=="file" }.map{ it.name })
    val many=Evidence.merge(emptyList(),List(500){ Asset("fact","f$it") }+List(300){ Asset("file","p$it") },300); println("MANY "+many.groupingBy{ it.kind }.eachCount()); assertEquals(300,many.size) }
}
