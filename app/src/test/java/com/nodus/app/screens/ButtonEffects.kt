package com.nodus.app
import android.content.Intent
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import com.google.gson.*
import com.nodus.app.data.*
import com.nodus.app.data.Role
import com.nodus.app.logic.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.*
/** 버튼마다 실제로 터치하고, 무엇이 바뀌었는지를 모두 적는다. 이름과 맞는지는 사람이 읽고 판단한다. */
abstract class EffBase:CrawlBase() {
  val intents=mutableListOf<String>(); val gson=GsonBuilder().serializeNulls().create()
  fun Intent.say():String = if(action==Intent.ACTION_CHOOSER) "CHOOSER("+(getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.say())+")" else "$action ${data?:""} ${type?:""} ${component?.shortClassName?:""} ${getStringExtra(Intent.EXTRA_TEXT)?.take(40)?:""} ${getStringExtra(Intent.EXTRA_TITLE)?:""}".trim()
  fun gather(){ val a=Shadows.shadowOf(vm.getApplication<android.app.Application>()); while(true){ intents+=(a.nextStartedActivity?:break).say() }; val b=Shadows.shadowOf(r.activity); while(true){ intents+="RESULT "+(b.nextStartedActivityForResult?:break).intent.say() } }
  fun calm(){ ShadowLooper.idleMainLooper(); r.waitForIdle(); gather() }
  fun texts():Map<String,Int>{ val m=LinkedHashMap<String,Int>(); fun w(n:SemanticsNode){ val c=n.config; val t=(c.getOrNull(SemanticsProperties.Text).orEmpty().map{it.text}+listOfNotNull(c.getOrNull(SemanticsProperties.EditableText)?.text?.let{"[$it]"})+c.getOrNull(SemanticsProperties.ContentDescription).orEmpty().map{"<$it>"}).joinToString(" ").replace("\n","/"); val s=(c.getOrNull(SemanticsProperties.ToggleableState)?.toString()?:"")+(c.getOrNull(SemanticsProperties.Selected)?.let{ if(it) "*" else "" }?:"")+(if(SemanticsProperties.Disabled in c) "(꺼짐)" else ""); if((t+s).isNotBlank()) m.merge(t+s,1,Int::plus); n.children.forEach(::w) }; r.onAllNodes(isRoot()).fetchSemanticsNodes().forEach(::w); return m }
  fun snap():Map<String,String>{ val m=LinkedHashMap<String,String>(); gson.toJsonTree(vm.settings).asJsonObject.entrySet().forEach{ (k,v)-> m["설정.$k"]=v.toString().take(160) }; gson.toJsonTree(vm.personalization).asJsonObject.entrySet().forEach{ (k,v)-> m["맞춤.$k"]=v.toString().take(120) }
    m["잠금"]=vm.lock.rules.toString(); m["화면"]=vm.screen.name; m["알림"]=vm.alert?.message?.take(120).toString(); m["토스트"]=ShadowToast.shownToastCount().toString()+":"+ShadowToast.getTextOfLatestToast(); m["클립보드"]=vm.getApplication<android.app.Application>().getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()?.replace("\n","/")?.take(70).toString()
    m["입력칸"]=vm.input.replace("\n","/").take(90); m["첨부"]=vm.pending.map{it.name}.toString(); m["Artifact"]=vm.artifact?.let{ it.code.take(20)+it.code.hashCode() }.toString(); m["GitHub"]="${vm.github.sheetOpen} ${vm.github.push?.path}"; m["대화"]=vm.current.id.take(4)+" "+vm.current.temporary+" "+vm.current.messages.map{ it.role.take(1)+":"+it.content.replace("\n","/").take(30)+(it.error?.let{" !"+it.take(30)}?:"") }; m["목록"]=vm.sessions.map{ it.title+(if(it.pinned) "^" else "") }.toString(); m["사용액"]=vm.usage.toString(); m["인텐트"]=intents.size.toString()+":"+intents.lastOrNull(); m["요청"]=java.io.File(L).takeIf{it.exists()}?.readLines()?.let{ l-> "${l.size}:"+l.lastOrNull()?.take(60) }.toString(); m["승인"]=vm.approval?.toString()?.take(80).toString(); m["바쁨"]=vm.busy.toString(); m["서버맵"]=(vm.settings.ssh?.let{ vm.serverMap.of(it).hashCode() }).toString(); return m }
  fun diff(a:Map<String,String>,b:Map<String,String>,ta:Map<String,Int>,tb:Map<String,Int>):String{ val d=b.filter{ a[it.key]!=it.value }.map{ "${it.key}: ${a[it.key]} → ${it.value}" }; val plus=tb.filter{ (ta[it.key]?:0)<it.value }.keys; val minus=ta.filter{ (tb[it.key]?:0)<it.value }.keys
    return (d+(if(plus.isNotEmpty()) listOf("+"+plus.size+plus.take(4).map{it.take(50)}) else emptyList())+(if(minus.isNotEmpty()) listOf("-"+minus.size+minus.take(3).map{it.take(40)}) else emptyList())).joinToString(" ¦ ") }
  /** 이름이 없는 스위치는 옆의 글을 이름으로 쓴다. */
  fun name(n:SemanticsNode):String { val l=label(n); if(!l.startsWith("(이름 없음")) return l; var last:String?=null; var hit:String?=null; fun w(y:SemanticsNode){ if(y.id==n.id){ hit=last; return }; if(SemanticsActions.OnClick !in y.config) y.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.let{ if(it.text.length<40||last==null) last=it.text }; y.children.forEach(::w) }; n.parent?.let(::w); return (if(hit!=null) "스위치 $hit" else l).take(70) }
  fun all():List<Pair<String,SemanticsNode>>{ val seen=HashMap<String,Int>(); return nodes().filter{ SemanticsActions.SetText !in it.config }.map{ n-> val l=name(n).replace(Regex("[$][ -]+(?=/ )|[$][0-9.]+ (?=/ 오늘)"),"잔액 "); val i=seen.merge(l,1,Int::plus)!!; (if(i>1) "$l #$i" else l) to n } }
  val eff=mutableListOf<String>(); val shown=HashSet<String>()
  fun touch(key:String,path:String,log:Boolean=true):Boolean?{ val n=all().firstOrNull{ it.first==key }?.second ?: return null; if(disabled(n)) return null; val one=r.onNode(SemanticsMatcher("id"){ it.id==n.id }); runCatching{ one.performScrollTo() }; calm(); val a=snap(); val ta=texts(); clicks++
    fun changed():Boolean{ repeat(20){ calm(); if(snap()!=a||texts()!=ta) return true; Thread.sleep(40) }; return false }
    val real=runCatching{ one.performClick() }; var ok=changed(); if(!ok){ val again=all().firstOrNull{ it.first==key }?.second; if(again!=null){ r.runOnUiThread{ again.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() }; if(changed()){ ok=true; eff+="COVERED $path > $key ${real.exceptionOrNull()?.message?.take(80)}" } } }
    // 답이나 확인이 끝날 때까지 기다린 뒤의 결과를 적는다.
    var k=0; while(ok&&k++<12){ val x=snap(); calm(); Thread.sleep(50); if(!vm.busy&&!vm.preparing&&snap()==x) break }
    if(log) { if(ok) eff+="EFF $path > $key => "+diff(a,snap(),ta,texts()).take(520) else eff+="DEAD $path > $key"+(if(n.config.getOrNull(SemanticsProperties.Selected)==true) " [이미 선택됨]" else "")+" ${real.exceptionOrNull()?.message?.take(80)?:""}" }; return ok }
  fun go(name:String,skip:Regex=Regex("^$"),deep:Boolean=true,open:()->Unit){ open(); calm(); val at=vm.screen; val first=all(); val base=first.map{it.first}.toSet(); println("CRAWL $name ${base.size}"); first.filter{disabled(it.second)}.forEach{ eff+="OFF $name > ${it.first}" }
    for((key,node) in first){ if(disabled(node)||node.config.getOrNull(SemanticsProperties.Selected)==true||skip.containsMatchIn(key)||!shown.add("${vm.screen}|$name|$key")) continue; try{ open(); calm(); val was=nodes().map{it.id}.toSet(); val res=touch(key,name); if(res==null){ eff+="GONE $name > $key"; continue }; if(!res||!deep||key in setOf("한국어","English")||vm.screen!=at) continue
        val fresh=all().filter{ it.first !in base && it.second.id !in was }; fresh.filter{disabled(it.second)}.forEach{ eff+="OFF $name > $key > ${it.first}" }; var models=0; var n=0
        for((k2,n2) in fresh){ if(disabled(n2)||n2.config.getOrNull(SemanticsProperties.Selected)==true||skip.containsMatchIn(k2)) continue; if('/' in k2&&models++>=2) continue; if(n++>=30) { eff+="MANY $name > $key ${fresh.size}"; break }; if(!shown.add("2|$key|$k2")) continue; open(); calm(); if(touch(key,name,false)!=true) continue; if(touch(k2,"$name > $key")==null) eff+="GONE $name > $key > $k2" } }catch(e:Throwable){ eff+="ERROR $name > $key ${e.javaClass.simpleName} ${e.message?.take(200)}" } } }
  fun finish(tag:String){ java.io.File("$OUT/buttons/$tag.txt").apply{ parentFile.mkdirs() }.writeText(eff.joinToString("\n")+"\n== 누름 $clicks\n"); println("== $tag 누른 횟수 $clicks DEAD ${eff.count{it.startsWith("DEAD")}} COVERED ${eff.count{it.startsWith("COVERED")}} ERROR ${eff.count{it.startsWith("ERROR")}}") }
  fun have(vararg s:ChatSession){ if(s.any{ x-> vm.sessions.none{ it.id==x.id && it.title==x.title && it.pinned==x.pinned && it.messages.map{m->m.content}==x.messages.map{m->m.content} } }) { ui0{ s.forEach{ x-> if(vm.sessions.any{it.id==x.id}) vm.deleteSession(x.id) } }; calm(); seed(*s) } }
  var nth=0
  fun fresh(id:String?,screen:Screen,vararg s:ChatSession){ ui0{ vm.getApplication<android.app.Application>().getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("x","빈칸${nth++}")); val sp=vm.javaClass.getDeclaredField("spending").apply{isAccessible=true}.get(vm) as com.nodus.app.state.Spending; sp.resetToday(); sp.switchAccount() }; ui0{ vm.updatePersonalization{ mine } }; have(*s); reset(id,screen); if(vm.lock.rules!=rules){ ui0{ vm.changeLock{ rules } }; wait{ vm.lock.rules==rules } } }
  lateinit var rules:LockRules; var mine=Personalization()
  fun boot(){ start(); rules=vm.lock.rules; mine=vm.personalization }
  val mock get()="http://127.0.0.1:${com.nodus.app.net.mockPort}/api/v1"
  fun eps()=listOf(Endpoint("mock",mock,"EPKEY",true,models=listOf(EndpointModel("openai/gpt-4o-mini"),EndpointModel("openai/gpt-4o"))),Endpoint("paid",mock,"",false,typed=listOf("m1")))
}
private const val P="w384dp-h832dp-xhdpi"
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers=P)
class EffChat:EffBase(){ @Test fun t(){ boot(); go("채팅"){ fresh(one.id,Screen.CHAT,one,two) }; finish("chat") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers=P)
class EffInput:EffBase(){ @Test fun t(){ boot(); ui0{ vm.updateSettings{ it.copy(parallel=true) } }; keep=vm.settings; go("채팅+입력"){ fresh(two.id,Screen.CHAT,one,two); ui0{ vm.input="안녕" } }
  go("임시 대화"){ fresh(null,Screen.CHAT,one); ui0{ vm.newChat(temporary=true) } }; go("비밀 확인"){ fresh(two.id,Screen.CHAT,two); ui0{ vm.input="password=hunter2hunter2 봐줘" }; calm(); r.onNodeWithContentDescription("전송").performClick(); calm() }
  go("서버 모델 채팅"){ fresh(two.id,Screen.CHAT,two); ui0{ vm.updateSettings{ it.copy(endpoints=eps(),primaryModel="@mock/openai/gpt-4o-mini") }; vm.input="안녕" } }; finish("input") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers=P)
class EffSetA:EffBase(){ @Test fun t(){ boot(); ui0{ vm.updateSettings{ it.copy(endpoints=eps(),githubToken="GHTOK",githubRepo="me/app",githubBranch="main") } }; keep=vm.settings; go("설정"){ fresh(null,Screen.SETTINGS) }; finish("setA") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers=P)
class EffSetB:EffBase(){ override val user="nui27"; @Test fun t(){ boot(); go("설정0",Regex("."),false){ fresh(null,Screen.SETTINGS) }; val old=all().map{it.first}.toSet(); register(); ui0{ vm.updateSettings{ it.copy(parallel=true) } }; keep=vm.settings; rules=vm.lock.rules
  for((tag,plan) in listOf("설정(SSH·계획)" to true,"설정(SSH·한 번)" to false)){ ui0{ vm.updateSettings{ it.copy(parallelPlan=plan,parallelAll=false,parallelLimit=3) } }; keep=vm.settings; fresh(null,Screen.SETTINGS); calm(); val now=all().map{it.first}; val skip=(old intersect now.toSet()).filter{ !it.startsWith("스위치 병렬") }.joinToString("|"){ "^"+Regex.escape(it)+"$" }; go(tag,Regex("^서버 삭제$|$skip")){ fresh(null,Screen.SETTINGS) } }; finish("setB") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers=P)
class EffFirst:EffBase(){ @Test fun t(){ boot(); ui0{ vm.updateSettings{ AppSettings() } }; keep=vm.settings; go("처음 실행"){ fresh(null,Screen.CHAT); ui0{ vm.newChat() } }; go("처음 설정",Regex("^(시스템|한국어|English)")){ fresh(null,Screen.SETTINGS) }; finish("first") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers=P)
class EffPar:EffBase(){ @Test fun t(){ boot(); ui0{ vm.updateSettings{ it.copy(parallel=true,budgetLock=false,primaryModel="openai/gpt-4o-mini") } }; keep=vm.settings; val p=par(false); val q=par(true); val bar=Regex("병렬(true|false)|대화 메뉴|새 대화|임시 대화|저장$|불러오기|^설정$|GitHub|모델 전환|모드 전환|OCR|파일 첨부|웹 검색|대화 목록|잔액")
  go("병렬 결과",bar){ fresh(p.id,Screen.CHAT,p) }; go("병렬 계획 결과",bar){ fresh(q.id,Screen.CHAT,q) }; shown.clear(); go("병렬 계획 합치기",Regex("^(?!있는 결과로).*$")){ fresh(q.id,Screen.CHAT,q) }
  fun pl(vararg t:String)="JUDGE:"+"""{"split":true,"reason":"독립된 작업","parts":["""+t.mapIndexed{i,x->"""{"title":"조각이름$i","task":"$x","messages":[],"files":[],"needs":[]}"""}.joinToString(",")+"]}§"
  go("병렬 확인 창",bar){ fresh(two.id,Screen.CHAT,two); ui0{ vm.updateSettings{ it.copy(parallelPlan=false) }; vm.input="둘 다 해줘 "+pl("IDa","IDb") }; calm(); r.onNodeWithContentDescription("병렬 작업").performClick(); wait{ vm.parallelDraft!=null } }; finish("par") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers=P)
class EffRest:EffBase(){ @Test fun t(){ boot(); ui0{ vm.updateSettings{ it.copy(githubToken="GHTOK",githubRepo="me/app",githubBranch="main") } }; keep=vm.settings; mine=Personalization(memories=listOf(MemoryItem(text="C 공부")))
  go("메모리"){ fresh(null,Screen.MEMORY) }; go("정보"){ fresh(null,Screen.ABOUT) }; go("SSH 기록"){ fresh(null,Screen.SSH_LOG) }; go("CVE"){ fresh(null,Screen.CVE); ui0{ vm.cve.clear(); vm.cve.input="jinja2==3.1.2" } }
  val s=Regex("^하나|대화 메뉴|새 대화|임시 대화|저장$|불러오기|^설정$|모델 전환|모드 전환|OCR|파일 첨부|웹 검색|답변 |다시 생성|에스컬|잔액|Artifacts 열기|^복사$|대화 목록")
  go("Artifacts",s){ fresh(one.id,Screen.CHAT,one); ui0{ vm.openArtifact(Segment.Code("html","<p>hi</p>\n",true)) } }; go("GitHub 파일",s){ fresh(one.id,Screen.CHAT,one); ui0{ vm.github.openSheet() }; wait{ vm.github.loadedFrom!=null } }
  go("GitHub 푸시",s){ fresh(one.id,Screen.CHAT,one); ui0{ vm.openArtifact(Segment.Code("html","<p>${System.nanoTime()}</p>\n",true)) }; calm(); r.onNodeWithText("GitHub Push").performClick(); calm() }; finish("rest") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers=P)
class EffSsh:EffBase(){ override val user="nui27"; @Test fun t(){ boot(); val c=ChatSession(title="셸",messages=listOf(u("봐줘"),a("해 보죠.\n\n```${SSH_BLOCK}\necho hello\n```\n")),model="openai/gpt-4o-mini",updatedAt=700); val d=ChatSession(title="위험",messages=listOf(u("봐줘"),a("해 보죠.\n\n```${SSH_BLOCK}\nrm -rf ./x\n```\n")),model="openai/gpt-4o-mini",updatedAt=700)
  val bar=Regex("^셸|^위험$|대화 메뉴|새 대화|임시 대화|저장$|불러오기|^설정$|GitHub|모델 전환|모드 전환|OCR|파일 첨부|웹 검색|대화 목록|잔액|답변 |에스컬|다시 생성")
  go("SSH 꺼짐",bar){ fresh(c.id,Screen.CHAT,c) }; ui0{ vm.setSshEnabled(true) }; keep=vm.settings; go("SSH 서버 없음",bar){ fresh(c.id,Screen.CHAT,c) }; register(); keep=vm.settings; rules=vm.lock.rules
  fun arm(){ r.mainClock.advanceTimeBy(1500); calm() }
  go("SSH 카드",bar){ fresh(c.id,Screen.CHAT,c); arm() }; go("SSH 위험 카드",bar){ fresh(d.id,Screen.CHAT,d); arm() }; go("SSH 승인 창",bar){ fresh(d.id,Screen.CHAT,d); ui0{ vm.requestSsh("rm -rf ./x",ask=false) }; arm() }
  go("SSH 잠김",bar){ fresh(c.id,Screen.CHAT,c); ui0{ vm.lock.screenOff() }; calm() }; ui0{ vm.unlock() }; go("잠긴 설정",Regex("^(?!.*(인증|잠금|해제|SSH|서버)).*$")){ fresh(null,Screen.SETTINGS); ui0{ vm.lock.screenOff() }; calm() }; finish("ssh") } }
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=[34], qualifiers="w1280dp-h800dp-land-xhdpi")
class EffWide:EffBase(){ @Test fun t(){ boot(); ui0{ vm.updateSettings{ it.copy(parallel=true) } }; keep=vm.settings; go("태블릿 채팅"){ fresh(one.id,Screen.CHAT,one,two) }; go("태블릿 설정",deep=false){ fresh(null,Screen.SETTINGS) }; finish("wide") } }
