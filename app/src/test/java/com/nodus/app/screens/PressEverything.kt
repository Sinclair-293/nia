package com.nodus.app
import android.net.Uri
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import com.nodus.app.data.*
import com.nodus.app.data.Role
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.*
/** 화면의 모든 버튼을 하나씩 실제로 누르고, 아무것도 달라지지 않는 버튼을 모은다. */
abstract class CrawlBase:SshUiBase() { override val needsServer get()=false
  val out=StringBuilder(); var clicks=0; val dead=linkedSetOf<String>(); val off=linkedSetOf<String>()
  fun walk(n:SemanticsNode,o:StringBuilder){ for((k,v) in n.config) if (k.name in setOf("Text","EditableText","InputText","ContentDescription","ToggleableState","Selected","Disabled","ProgressBarRangeInfo","Error","StateDescription")) o.append(k.name).append('=').append(v).append(';'); n.children.forEach{ walk(it,o) } }
  fun screenText():String { val o=StringBuilder(); r.onAllNodes(isRoot(),useUnmergedTree=true).fetchSemanticsNodes().forEach{ o.append("#root;"); walk(it,o) }; return o.toString() }
  fun state():String { val app=vm.getApplication<android.app.Application>(); val clip=app.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text
    return listOf(vm.settings,vm.current.id,vm.current.messages.size,vm.sessions.map{ it.id to it.pinned },vm.screen,vm.alert,vm.input,vm.pending.size,vm.artifact?.code?.hashCode(),vm.github.sheetOpen,vm.lock.rules,ShadowToast.shownToastCount(),clip,java.io.File(L).takeIf{it.exists()}?.length(),vm.usage,started).joinToString("|") }
  var started=0
  fun drain(){ val a=Shadows.shadowOf(vm.getApplication<android.app.Application>()); while(a.nextStartedActivity!=null) started++; val b=Shadows.shadowOf(r.activity); while(b.nextStartedActivityForResult!=null) started++ }
  fun settle(){ org.robolectric.shadows.ShadowLooper.idleMainLooper(); r.waitForIdle(); drain() }
  fun label(n:SemanticsNode):String { val c=n.config; return ((c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()+c.getOrNull(SemanticsProperties.Text).orEmpty().map{ it.text }).joinToString(" ").replace("\n"," ").take(70)).ifEmpty{ "(이름 없음 ${n.boundsInRoot.let{ "${it.left.toInt()},${it.top.toInt()}" }})" } }
  fun nodes()=r.onAllNodes(hasClickAction()).fetchSemanticsNodes()
  fun keyed():List<Pair<String,SemanticsNode>>{ val seen=HashMap<String,Int>(); return nodes().map{ n-> val l=label(n); val i=seen.merge(l,1,Int::plus)!!; (if(i>1) "$l #$i" else l) to n } }
  fun disabled(n:SemanticsNode)=SemanticsProperties.Disabled in n.config
  /** @return 달라졌는지 */
  fun press(key:String):Boolean? { val n=keyed().firstOrNull{ it.first==key }?.second ?: return null; if (disabled(n)) return null
    val before=screenText(); val was=state(); clicks++
    r.runOnUiThread{ n.config[SemanticsActions.OnClick].action?.invoke() }
    repeat(25){ settle(); if (screenText()!=before||state()!=was) return true; Thread.sleep(40) }; return false }
  /** [open]으로 화면을 처음 상태로 만들고 누른다. 눌러서 새로 나타난 버튼도 한 단계 더 누른다. */
  fun crawl(name:String,skip:Regex=Regex("^$"),open:()->Unit){
    open(); settle(); val first=keyed(); first.filter{ disabled(it.second) }.forEach{ off+="$name > ${it.first}" }
    val base=first.map{ it.first }.toSet(); println("CRAWL $name ${base.size}")
    for((key,node) in first) { if (disabled(node)||skip.containsMatchIn(key)) continue
      open(); settle(); val res=press(key); if (res==false) { dead+="$name > $key"+(if (node.config.getOrNull(SemanticsProperties.Selected)==true) " [선택됨]" else ""); continue }; if (res==null) { dead+="$name > $key [다시 열면 없음]"; continue }
      val fresh=keyed().filter{ it.first !in base }; fresh.filter{ disabled(it.second) }.forEach{ off+="$name > $key > ${it.first}" }
      if (fresh.size>40) { println("MANY $name > $key ${fresh.size}") }
      for((k2,n2) in fresh.take(25)) { if (disabled(n2)||skip.containsMatchIn(k2)) continue; open(); settle(); if (press(key)!=true) continue; if (press(k2)==false) dead+="$name > $key > $k2" }
    } }
  fun seed(vararg s:ChatSession){ val u=Uri.parse("content://x/seed.json"); val text=Backup.exportJson(s.toList(),Personalization()); Shadows.shadowOf(vm.getApplication<android.app.Application>().contentResolver).registerInputStreamSupplier(u){ text.byteInputStream() }; r.runOnUiThread{ vm.importBackup(u) }; wait{ vm.alert!=null }; r.runOnUiThread{ vm.alert=null }; assertEquals(s.size,vm.sessions.count{ x-> s.any{ it.id==x.id } }) }
  val code="설명\n\n```python\nprint(1)\n```\n\n```html\n<p>hi</p>\n```\n\n| a | b |\n|---|---|\n| 1 | 2 |\n"
  fun u(t:String)=ChatMessage(role=Role.USER,content=t); fun a(t:String,e:String?=null)=ChatMessage(role=Role.ASSISTANT,content=t,error=e,model="openai/gpt-4o-mini",reasoning="생각",outputTokens=10,cost=0.001)
  val one=ChatSession(title="하나",messages=listOf(u("질문"),a(code,"길이 제한").copy(versions=listOf(a("예전 답변")),versionIndex=1)),model="openai/gpt-4o-mini",updatedAt=1000)
  val two=ChatSession(title="둘",messages=listOf(u("다른 질문"),a("답")),model="openai/gpt-4o-mini",updatedAt=900)
  fun par(planned:Boolean)=ChatSession(title="병렬$planned",messages=listOf(u("셋"),ChatMessage(role=Role.ASSISTANT,content="이어 붙임",parallel=Parallel(pieces=listOf(Piece("가","할일",model="openai/gpt-4o-mini",answer=a("가 결과"),started=true,done=true),Piece("나","할일",model="openai/gpt-4o-mini",answer=a("나 결과"),started=true,done=true),Piece("다","할일",model="openai/gpt-4o-mini",answer=a("","실패"),started=true,done=true)),limit=2,merger="openai/gpt-4o-mini",goals=if(planned) listOf(Goal("목표")) else emptyList(),facts=listOf(Fact(0,"사실"))))),model="openai/gpt-4o-mini",updatedAt=800)
  lateinit var keep:AppSettings
  fun reset(id:String?,screen:Screen){ ui0{ vm.stop(); vm.cancelSecrets(); vm.cancelParallel(); vm.alert=null; vm.decline(); vm.closeArtifact(); vm.github.cancelPush(); vm.github.closeSheet(); vm.screen=Screen.CHAT }; settle()
    var k=0; while(views().size>1&&k++<5){ val v=views().last(); ui0{ for(x in listOf(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.ACTION_UP)) v.dispatchKeyEvent(android.view.KeyEvent(x,android.view.KeyEvent.KEYCODE_BACK)) }; settle() }; if (views().size>1) println("POPUP 남음")
    k=0; while(r.activity.onBackPressedDispatcher.hasEnabledCallbacks()&&k++<3){ ui0{ r.activity.onBackPressedDispatcher.onBackPressed() }; settle() }
    if (screen!=Screen.CHAT) ui0{ vm.screen=screen } else { ui0{ vm.screen=Screen.ABOUT }; settle() }
    ui0{ vm.updateSettings{ keep }; vm.pending.toList().forEach{ vm.detach(it) }; vm.input=""; if (id!=null) { if (vm.sessions.none{ it.id==id }) error("대화가 사라짐"); vm.openSession(id) }; vm.screen=screen }; settle(); var n=0; while((vm.busy||vm.preparing)&&n++<200){ settle(); Thread.sleep(20) } }
  fun ui0(b:()->Unit)=r.runOnUiThread(b)
  fun views()=org.robolectric.util.ReflectionHelpers.getField<List<android.view.View>>(org.robolectric.util.ReflectionHelpers.callStaticMethod<Any>(Class.forName("android.view.WindowManagerGlobal"),"getInstance"),"mViews").toList()
  fun start(){ ready(); com.nodus.app.data.testAuth.pass=true; keep=vm.settings }
  fun done(tag:String){ println("== $tag 누른 횟수 $clicks"); dead.forEach{ println("DEAD $it") }; off.forEach{ println("OFF $it") } }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class CrawlChat:CrawlBase() { @Test fun chat(){ start(); seed(one,two); val del=Regex("^(삭제|모두 지우기)$")
  crawl("채팅",del){ reset(one.id,Screen.CHAT) }; crawl("채팅(입력 있음)",Regex("하나|둘|대화 메뉴|새 대화|임시 대화|저장$|불러오기")){ reset(two.id,Screen.CHAT); ui0{ vm.input="안녕" } }; done("CHAT") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class CrawlPar:CrawlBase() { @Test fun par(){ start(); val p=par(false); val q=par(true); seed(p,q); ui0{ vm.updateSettings{ it.copy(parallel=true) } }; keep=vm.settings; val s=Regex("병렬(true|false)|대화 메뉴|새 대화|임시 대화|저장$|불러오기|^설정$|GitHub|모델 전환|모드 전환|OCR|파일 첨부|웹 검색")
  crawl("병렬 결과",s){ reset(p.id,Screen.CHAT) }; crawl("병렬 계획 결과",s){ reset(q.id,Screen.CHAT) }; done("PAR") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class CrawlSet:CrawlBase() { override val user="nui27"; @Test fun settings(){ start(); register(); ui0{ vm.updateSettings{ it.copy(parallel=true,githubToken="GHTOK",githubRepo="me/app",githubBranch="main") } }; keep=vm.settings; val rules=vm.lock.rules
  val s=Regex("하나|둘|대화 메뉴"); crawl("설정",Regex("서버 삭제|^삭제$|^한국어$|^English$")){ reset(null,Screen.SETTINGS); if (vm.lock.rules!=rules) { ui0{ vm.changeLock{ rules } }; wait{ vm.lock.rules==rules } } }; done("SET") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w384dp-h832dp-xhdpi")
class CrawlRest:CrawlBase() { @Test fun rest(){ start(); seed(one); ui0{ vm.updateSettings{ it.copy(githubToken="GHTOK",githubRepo="me/app",githubBranch="main") } }; keep=vm.settings
  crawl("메모리"){ reset(null,Screen.MEMORY); ui0{ vm.updatePersonalization{ Personalization(memories=listOf(MemoryItem(text="C 공부"))) } } }; crawl("정보"){ reset(null,Screen.ABOUT) }; crawl("SSH 기록"){ reset(null,Screen.SSH_LOG) }; crawl("CVE"){ reset(null,Screen.CVE); ui0{ vm.cve.input="jinja2==3.1.2" } }
  val c=Segment.Code("html","<p>hi</p>\n",true); val s=Regex("하나|대화 메뉴|새 대화|임시 대화|저장$|불러오기|^설정$|모델 전환|모드 전환|OCR|파일 첨부|웹 검색|답변 |다시 생성|에스컬|잔액|Artifacts 열기|^복사$")
  crawl("Artifacts",s){ reset(one.id,Screen.CHAT); ui0{ vm.openArtifact(c) } }
  crawl("GitHub 파일",s){ reset(one.id,Screen.CHAT); ui0{ vm.github.openSheet() }; wait{ vm.github.loadedFrom!=null } }; done("REST") } }
