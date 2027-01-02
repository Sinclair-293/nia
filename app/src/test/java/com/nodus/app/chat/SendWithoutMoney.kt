package com.nodus.app
import com.nodus.app.data.*
import com.nodus.app.logic.*
import androidx.compose.ui.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class Fix57Search:ArtBase() { override val user="nui23"
  fun key(k:String){ ui{ vm.saveApiKey(k) }; wait{ !vm.checkingKey && vm.balance!=null && vm.settings.apiKey==k } }
  fun paid(l:String)=":online" in l || "\"openrouter:web_search\"" in l
  fun told()=vm.current.messages.count{ it.role==Role.NOTICE && "검색하지 않고" in it.content }
  fun sent(n:Int)=posts().drop(n).filter{ "\"stream\"" in it }
  /** 가짜 서버는 무료 모델에도 요금을 매겨 잔액이 마이너스가 되므로 보낼 때마다 0으로 되돌린다 */
  fun zero(){ key("OTHERKEY"); key("ZEROKEY"); assertEquals(0.0,vm.balance!!.remaining,1e-9) }
  /** 잔액이 0이면 무료 모델의 채팅은 되지만 돈이 드는 검색은 보내지 않는다 */
  @Test fun broke(){ ready(); ui{ vm.setSshEnabled(false) }; val good=vm.settings.apiKey; val free=vm.catalog.first{ it.isFree && it.chat && it.tools && !it.restricted }.id; val none="prime-intellect/intellect-4:free"
    for(model in listOf(free,none).distinct()) for(mode in listOf("AUTO","ALWAYS")) {
      key("ZEROKEY"); assertEquals(0.0,vm.balance!!.remaining,1e-9); ui{ vm.newChat(); vm.updateSettings{ it.copy(webSearch=mode,primaryModel=model,fallbackModel="",autoFallback=false,parallel=false,budgetLock=false) } }
      var n=posts().size; ui{ vm.input="질문"; vm.send() }; quiet(); println("FREE $model $mode ${sent(n).size} ${sent(n).map(::paid)} told=${told()} ${vm.alert?.message}"); assertEquals(1,sent(n).size); assertFalse(sent(n).any(::paid)); assertFalse("[Web search]" in sent(n)[0]); assertEquals(1,told()); assertNull(vm.current.messages.last().error); assertNull(vm.alert)
      zero(); n=posts().size; ui{ vm.regenerate() }; quiet(); assertEquals(1,sent(n).size); assertFalse(sent(n).any(::paid)); assertEquals(1,told())
      zero(); n=posts().size; ui{ vm.input="또 질문"; vm.send() }; quiet(); assertFalse(sent(n).any(::paid)); assertEquals(2,told())
      // 충전하면 다시 검색한다
      key(good); n=posts().size; ui{ vm.input="셋째"; vm.send() }; quiet(); assertEquals(1,sent(n).size); assertTrue(paid(sent(n)[0])); assertEquals(2,told()) } }
  /** 한도 잠금으로 남은 금액이 검색 한 번 값보다 적을 때도 같다 */
  @Test fun limit(){ ready(); ui{ vm.setSshEnabled(false) }; val free=vm.catalog.first{ it.isFree && it.chat && it.tools && !it.restricted }.id
    ui{ vm.newChat(); vm.updateSettings{ it.copy(webSearch="AUTO",primaryModel=free,fallbackModel="",parallel=false,budgetLock=true,dailyLimit=vm.usage.today+0.01,totalLimit=1000.0) } }; val n=posts().size; ui{ vm.input="질문"; vm.send() }; quiet(); println("LIMIT ${vm.alert?.message}"); assertEquals(1,sent(n).size); assertFalse(paid(sent(n)[0])); assertEquals(1,told()) }
  /** 병렬 작업의 조각도 명령을 실행하지 않을 때 같다 */
  @Test fun pieces(){ ready(); ui{ vm.setSshEnabled(false) }; val free=vm.catalog.first{ it.isFree && it.chat && it.tools && !it.restricted }.id
    for(mode in listOf("AUTO","ALWAYS")) { key("ZEROKEY"); ui{ vm.newChat(); vm.updateSettings{ it.copy(webSearch=mode,primaryModel=free,fallbackModel="",parallel=true,parallelPlan=false,parallelAll=false,parallelLimit=2,parallelMore=emptyList(),parallelMerge=free,parallelJudge=free,budgetLock=false) } }; val n=posts().size
      draft("둘 "+plan("IDa","IDb")); zero(); r.waitForIdle(); println("PIECES $mode ${vm.alert?.message}"); r.onNodeWithText("병렬 실행").performClick(); try{ done() }catch(e:Throwable){ throw AssertionError("busy=${vm.busy} draft=${vm.parallelDraft!=null} alert=${vm.alert?.message} last=${vm.current.messages.lastOrNull()?.role} models=${vm.parallelDraft?.pieces?.map{it.model}}",e) }; println("PIECES $mode ${sent(n).size} ${sent(n).map(::paid)}"); assertTrue(sent(n).size>=3); assertFalse(posts().drop(n).any(::paid)) } }
  /** 잔액이 마이너스여도 무료 모델은 보내 보되 돈이 드는 것은 붙이지 않는다. 서버가 막으면 이유를 알린다 */
  @Test fun negative(){ ready(); ui{ vm.setSshEnabled(false) }; val free=vm.catalog.first{ it.isFree && it.chat && it.tools && !it.restricted }.id
    for(mode in listOf("AUTO","ALWAYS")) { key("OTHERKEY"); key("NEGKEY"); assertTrue(vm.balance!!.remaining<0); ui{ vm.newChat(); vm.updateSettings{ it.copy(webSearch=mode,primaryModel=free,fallbackModel="openai/gpt-4o",autoFallback=false,parallel=false,budgetLock=false) } }; val n=posts().size; ui{ vm.input="질문"; vm.send() }; quiet(); println("NEG $mode ${sent(n).size} ${vm.alert?.message}"); assertEquals(1,sent(n).size); assertFalse(paid(sent(n)[0])); assertFalse("openai/gpt-4o" in sent(n)[0]); assertNull(vm.alert); assertNull(vm.current.messages.last().error) }
    val e=com.nodus.app.state.describeError(com.nodus.app.net.ApiException(402,"Insufficient credits"),null); println("NEG $e"); assertTrue("마이너스" in e) }
}
