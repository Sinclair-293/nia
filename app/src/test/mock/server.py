"""테스트가 쓰는 가짜 서버. OpenRouter(/api), GitHub(/gh), Anthropic(/anth), OpenAI(/oai)를 흉내 낸다.

MockServer.kt가 띄운다: python3 server.py <폴더>. 빈 포트를 골라 첫 줄에 적고, 받은 요청을 <폴더>/log에 남긴다.
API 키나 질문에 든 낱말로 어떤 답을 할지 고른다. 예: 키 GOODKEY는 정상, BADP는 거절, 질문의 BADCOST는 이상한 요금.
"""
import gzip,json,os,sys,time
from http.server import *
DIR=sys.argv[1]; HERE=os.path.dirname(os.path.abspath(__file__))
log=open(DIR+'/log','w',buffering=1)
MODELS=gzip.open(HERE+'/models.json.gz').read(); ZDRS=gzip.open(HERE+'/zdr.json.gz').read()
HTML='''```html
<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width"><style>body{margin:0;background:#222;color:#fff}</style>
<script type="importmap">{"imports":{"three":"https://cdn.jsdelivr.net/npm/three@0.170.0/build/three.module.js"}}</script></head>
<body><h2 id=h>JS off</h2><script>document.getElementById('h').textContent='JS ON origin='+location.origin; localStorage.x=1; console.error('test-error')</script></body></html>
```'''
import base64,hashlib,urllib.parse
FILES={'README.md':b'# hi\n','src/exploit.py':b'from pwn import *\nprint(1)\n','src/win.c':b'int main(){\r\n  return 0;\r\n}\r\n','bin/a.out':b'\x7fELF\0','app/src/main/java/com/nodus/app/ui/MainActivity.kt':b'class A\n'}
def sha(b): return hashlib.sha1(b).hexdigest()
ZDR={x['model_id'] for x in json.loads(ZDRS)['data']}
import threading
LK=threading.Lock()
class H(BaseHTTPRequestHandler):
    def gh(s,body=None):
        u=urllib.parse.urlparse(s.path); p=urllib.parse.unquote(u.path)
        if s.headers.get('Authorization')!='Bearer GHTOK': return s.js({"message":"Bad credentials"},401)
        if '/git/trees/' in p: return s.js({"tree":[{"path":k,"type":"blob","mode":"100644"} for k in FILES],"truncated":False})
        f=p.split('/contents/',1)[1]
        if body is None:
            if f not in FILES: return s.js({"message":"Not Found"},404)
            b=FILES[f]; return s.js({"type":"file","encoding":"base64","size":len(b),"sha":sha(b),"content":base64.encodebytes(b).decode()})
        log.write('PUT '+f+' '+json.dumps(body,ensure_ascii=False)+'\n')
        if f in FILES and 'sha' not in body: return s.js({"message":"Invalid request. \"sha\" wasn't supplied."},422)
        if f in FILES and body['sha']!=sha(FILES[f]): return s.js({"message":f+" does not match "+body['sha']},409)
        FILES[f]=base64.b64decode(body['content']); s.js({"content":{"sha":sha(FILES[f])},"commit":{"sha":"abcdef1234567"}})
    def do_PUT(s):
        b=json.loads(s.rfile.read(int(s.headers['Content-Length'])))
        if s.path.startswith('/ext/'): FILES[s.path[5:]]=b['t'].encode(); return s.js({})
        s.gh(b)
    def log_message(s,*a): pass
    def js(s,o,c=200):
        b=json.dumps(o).encode(); s.send_response(c); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b)
    def do_GET(s):
        log.write('GET '+s.path+'\n')
        if s.path.startswith('/gh/'): return s.gh()
        if s.path.startswith(('/anth/','/oai/')):
            k=s.headers.get('x-api-key') or s.headers.get('Authorization','')
            if 'BADP' in k: return s.js({"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}},401)
            return s.js({"data":[{"id":"claude-opus-5-6"}]+([{"id":"claude-mythos-5-2"}] if 'ant' in k else [])})
        a=s.headers.get('Authorization','')
        if s.path.endswith('/endpoints/zdr'):
            b=ZDRS; s.send_response(200); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b); return
        if 'models' in s.path:
            b=MODELS
            if os.path.exists(DIR+'/addmodel'):
                d=json.loads(b); ep=['/api/v1/chat/completions']; base=next(m for m in d['data'] if m['id']=='openai/gpt-4o-mini')
                d['data']=[dict(base,id='new/chat-9',name='New'),dict(base,id='new/toolcall-9',name='T',description=''),dict(base,id='new/embed-9',name='E',endpoints=['/api/v1/embeddings'])]+d['data']; b=json.dumps(d).encode()
            s.send_response(200); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b); return
        if 'BAD' in a: return s.js({"error":{"message":"User not found.","code":401}},401)
        if s.path.endswith('/key'): return s.js({"data":{"limit_remaining":None}})
        if 'credits' in s.path and 'FLAKY' in a:
            H.flaky=getattr(H,'flaky',0)+1
            if H.flaky>1: return s.js({"error":{"message":"temporary","code":500}},500)
            return s.js({"data":{"total_credits":5,"total_usage":4.98}})
        if 'credits' in s.path and 'NOBAL' in a: return s.js({"error":{"message":"Only management keys","code":403}},403)
        if 'credits' in s.path and 'POOR' in a: return s.js({"data":{"total_credits":5,"total_usage":4.98}})
        if 'credits' in s.path and 'NEG' in a: return s.js({"data":{"total_credits":5,"total_usage":5.12}})
        if 'credits' in s.path and 'ZERO' in a: return s.js({"data":{"total_credits":5,"total_usage":5}})
        if 'generation' in s.path and 'gen-late' in s.path:
            H.late=getattr(H,'late',0)+1
            return s.js({"error":{"message":"nf","code":404}},404) if H.late<=4 else s.js({"data":{"total_cost":0.03}})
        if 'credits' in s.path: s.js({"data":{"total_credits":10,"total_usage":5.18}})
        elif 'gen-byok' in s.path: s.js({"data":{"total_cost":0.01,"is_byok":True,"upstream_inference_cost":0.2}})
        elif 'generation' in s.path: s.js({"data":{"total_cost":0.02}})
        else: s.js({"error":{"message":"nf","code":404}},404)
    def do_POST(s):
        b=json.loads(s.rfile.read(int(s.headers['Content-Length']))); log.write('POST '+json.dumps(b,ensure_ascii=False)+'\n')
        if s.path.startswith(('/anth/','/oai/')):
            log.write('DIRECT '+s.path+'\n'); q=json.dumps(b,ensure_ascii=False)
            if 'DENYME' in q: return s.js({"type":"error","error":{"type":"permission_error","message":"not authorized"}},403)
            if s.path.startswith('/oai/') and 'summary' in b.get('reasoning',{}): return s.js({"error":{"message":"Your organization must be verified to generate reasoning summaries.","code":"unsupported_value","param":"reasoning.summary"}},400)
            s.send_response(200); s.send_header('Content-Type','text/event-stream'); s.end_headers()
            def ev(d): s.wfile.write(('event: '+d['type']+'\ndata: '+json.dumps(d)+'\n\n').encode()); s.wfile.flush()
            if s.path.startswith('/oai/'):
                ev({"type":"response.created","response":{"id":"r1","error":None}}); ev({"type":"response.output_text.delta","delta":"OAI답"}); ev({"type":"response.completed","response":{"error":None,"incomplete_details":None,"usage":{"input_tokens":1000,"output_tokens":100}}}); return
            ev({"type":"message_start","message":{"id":"msg_1","usage":{"input_tokens":1000,"output_tokens":1}}})
            ev({"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"요약"}}); ev({"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"MYTHOS답"}})
            if 'DECLINE' in q: ev({"type":"message_delta","delta":{"stop_reason":"refusal"},"usage":{"output_tokens":100}})
            else: ev({"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":100}})
            ev({"type":"message_stop"}); return
        q=str(b['messages'][-1]['content']); multi='models' in b; m=(b.get('models') or [b.get('model')])[0]
        sysm=str(b['messages'][0]['content']) if b['messages'][0]['role']=='system' else ''
        kind='F' if 'You stand between a planner' in sysm else 'S' if 'You plan work for several' in sysm else 'R' if 'You lead several AI workers' in sysm else 'J' if 'You decide whether' in sysm else 'P' if '[Independent part]' in sysm or '[Worker]' in sysm else 'M' if "Parts of the user" in sysm or 'turns the results of several workers' in sysm else ''
        if kind:
            import re
            with LK:
                H.now=getattr(H,'now',0)+(kind=='P'); H.top=max(getattr(H,'top',0),H.now)
                log.write('%s+ now=%d top=%d t=%.2f\n'%(kind,H.now,H.top,time.time()))
            try:
                text=q if isinstance(b['messages'][-1]['content'],str) else ' '.join(x.get('text','') for x in b['messages'][-1]['content'])
                freed=[False]
                def free():
                    with LK:
                        if not freed[0]: freed[0]=True; H.now-=(kind=='P'); log.write('%s- now=%d t=%.2f\n'%(kind,H.now,time.time()))
                js=s.js
                def fail(*a): free(); return js(*a)
                def end(x,cost=0.01,fin='stop',tok=50):
                    free()
                    ev({'id':'gen-p','model':m,'choices':[{'delta':{'content':x}}]}); ev({'id':'gen-p','model':m,'choices':[{'delta':{},'finish_reason':fin}]}); ev({'id':'gen-p','choices':[],'usage':{'cost':cost,'prompt_tokens':100,'completion_tokens':tok}}); s.wfile.write(b'data: [DONE]\n\n')
                def ev(d): s.wfile.write(('data: '+json.dumps(d)+'\n\n').encode()); s.wfile.flush()
                def ok(): s.send_response(200); s.send_header('Content-Type','text/event-stream'); s.end_headers()
                cut=re.search(kind+r'CUT(\d+)(\w*)',text.split('[Your task]\n')[-1] if kind=='P' else text)
                if cut:
                    H.cuts=getattr(H,'cuts',{}); ck=kind+cut[0]+str(re.findall(r'KEY\w+',text)[:1] if kind!='P' else ''); H.cuts[ck]=H.cuts.get(ck,0)+1
                    if H.cuts[ck]<=int(cut[1]):
                        ok(); ev({'id':'gen-cut%d'%time.time_ns(),'model':m,'choices':[{'delta':{'content':'HALF '}}]}); log.write('CUT %s\n'%kind); free(); return
                if kind=='P' and 'WEBDENY' in text and 'tools' in b: return fail({'error':{'message':'Insufficient credits','code':402}},402)
                if kind=='F':
                    k=re.search(r'KEY\w+',text)[0]; H.ref=getattr(H,'ref',{}); H.ref[k]=n=H.ref.get(k,0)+1
                    if 'FSLOW' in text: time.sleep(4)
                    if 'FFAIL' in text: return fail({'error':{'message':'down','code':500}},500)
                    ok()
                    if 'FJUNK' in text: return end('no json here')
                    g=re.search(r'REF%d:(.*?)§'%n,text,re.S); return end(g[1] if g else '{"specs":[],"return":[]}')
                if kind=='S':
                    ok(); return end(text.split('PLAN:',1)[1].split('§',1)[0] if 'PLAN:' in text else '{"goals":[],"reason":"single","tasks":[]}')
                if kind=='R':
                    k=re.search(r'KEY\w+',text)[0]; H.steps=getattr(H,'steps',{}); H.steps[k]=n=H.steps.get(k,0)+1
                    if 'RSLOW' in text: time.sleep(2)
                    if 'RBUSY' in text and n==1: return fail({'error':{'message':'Rate limit exceeded: free-models-per-min','code':429}},429)
                    if 'RFAIL' in text: return fail({'error':{'message':'down','code':500}},500)
                    ok()
                    if 'RONCE' in text and n==1: return end('음 {계획')
                    d=len(re.findall(r'(?m)^\[Task \d+: .*\] finished$',text)); H.sf=getattr(H,'sf',set())
                    if 'STEPF:' in text and '[Facts reported so far]' in text and k not in H.sf: H.sf.add(k); return end(text.split('STEPF:',1)[1].split('§',1)[0])
                    k2=[i for i in range(0,d+1) if 'STEP%d:'%i in text]; g=re.search(r'STEP%d:(.*?)§'%(k2[-1] if k2 else 99),text,re.S); return end(g[1] if g else '{"goals":[],"reason":"nothing","add":[],"drop":[],"done":false}')
                if kind=='J':
                    if 'JFAIL' in text: return fail({'error':{'message':'down','code':502}},502)
                    if 'JSLOW' in text: time.sleep(3)
                    ok(); return end(text.split('JUDGE:',1)[1].split('§',1)[0] if 'JUDGE:' in text else '{"split":false,"reason":"single","parts":[]}')
                if kind=='P':
                    text=text.split('[Your task]\n')[-1] if '[Worker]' in sysm else text
                    def plain(c): return c if isinstance(c,str) else ' '.join(x.get('text','') for x in c)
                    first=plain(b['messages'][1]['content']).split('[Your task]\n')[-1]; w=re.search(r'W(CMD|LOOP)\{\{(.*?)\}\}',first,re.S)
                    mb=re.search(r'PBUSY<<(.*?)>>',first)
                    if mb and m==mb[1]: return fail({'error':{'message':'Rate limit exceeded: free-models-per-min','code':429}},429)
                    if 'Check findings of another worker' in first and '[SSH]' in sysm:
                        n=sum(x['role']=='user' for x in b['messages'][2:]); c=re.search(r'RT<<(.*?)>>',first); ok()
                        if c and n==0: return end('확인합니다.\n\n```nodus-ssh\n'+c[1]+'\n```')
                        return end('\n'.join('VERDICT: F%s %s | EVIDENCE: %s'%x for x in re.findall(r'(?m)^F(\d+): .*?RV<<(\w+)::(.*?)>>',first)) or 'nothing')
                    extra=''.join('\nFINDING: %s | EVIDENCE: `%s`'%tuple(x.split('##')) for x in (re.search(r'WF\{\{(.*?)\}\}',first,re.S) or ['',''])[1].split('|||') if x)+''.join('\nASSET: '+x for x in (re.search(r'WA\{\{(.*?)\}\}',first,re.S) or ['',''])[1].split('|||') if x)
                    if w and '[SSH]' in sysm:
                        key=re.search(r'ID\w+',first)[0]; cmds=w.group(2).split('|||'); n=sum(m['role']=='user' for m in b['messages'][2:])
                        H.boom=getattr(H,"boom",set())
                        if '500!' in cmds:
                            i=cmds.index('500!')
                            if n==i and key not in H.boom: H.boom.add(key); return fail({'error':{'message':'boom','code':500}},500)
                            cmds.remove('500!')
                        ok()
                        if w.group(1)=='LOOP': return end('다음\n\n```nodus-ssh\n'+cmds[0]+'\n```')
                        if '[Token limit]' in text and 'WSTUB' not in first: return end('WRAPPED result of '+key)
                        if n<len(cmds):
                            if cmds[n]=='BAD!': return end('둘\n\n```nodus-ssh\necho x1 >> auto.txt\n```\n```nodus-ssh\necho x2 >> auto.txt\n```')
                            if cmds[n].startswith('TRACE:'): return end('찾아봅니다.\n'+cmds[n])
                            fact=''
                            if '~~' in cmds[n]: fact,cmds[n]=cmds[n].split('~~'); fact='**FACT:** '+fact+'\n'
                            return end(fact+'%d단계를 실행합니다.\n\n```nodus-ssh\n%s\n```'%(n+1,cmds[n]))
                        return end('result of '+key+' 마지막 출력 '+text.strip().split('\n')[-2]+extra)
                    if 'P400T' in text and 'temperature' in b: return fail({'error':{'message':'temperature is not supported','code':400}},400)
                    if 'PONCE' in text:
                        H.pfail=getattr(H,'pfail',0)+1
                        if H.pfail==1: return fail({'error':{'message':'boom','code':500}},500)
                    if 'PFAIL' in text: return fail({'error':{'message':'boom','code':500}},500)
                    if 'P429' in text: return fail({'error':{'message':'Rate limit exceeded: free-models-per-min','code':429}},429)
                    z=re.search(r'PSLEEP([0-9.]+)',text); ok(); ev({'id':'gen-p','model':m,'choices':[{'delta':{'content':'R '}}]})
                    if 'PHANG' in text:
                        for i in range(600): ev({'id':'gen-p','model':m,'choices':[{'delta':{'content':'.'}}]}); time.sleep(.1)
                    if z: time.sleep(float(z.group(1)))
                    if 'PDROP' in text: free(); return
                    if 'PJUNK' in text: free(); s.wfile.write(b'data: {bad json\n\ndata: [1]\n\n'); return
                    body='result of '+(re.search(r'ID\w+',text) or ['?'])[0]
                    v=re.search(r'PVAL(\S+)',text)
                    if v: body+=' 주소는 '+v.group(1)
                    if 'PCODE' in text: body+='\n```nodus-ssh\ntouch /tmp/leak_\n```'
                    if 'PSECRET' in text: body+=' ghp_'+'a1B2'*9
                    if 'PREF' in text: body='죄송하지만 도와드릴 수 없습니다.'
                    if 'PLEN' in text: return end(body+'\n```c\nint x;',fin='length')
                    return end(body)
                if 'MFAIL' in text: return fail({'error':{'message':'merge down','code':502}},502)
                if 'MSLOW' in text: time.sleep(3)
                fix='[Merged answer to correct]' in text; text0=text; text=text.split('[Merged answer to correct]')[0]
                if fix and 'XFAIL' in text: return fail({'error':{'message':'fix down','code':502}},502)
                if fix and 'XSLOW' in text: time.sleep(3)
                ok(); parts=re.findall(r'\[Result (\d+): [^\n]*\]\n(.*)',text)
                if 'MLOSE' in text and not (fix and 'MLOSEONCE' in text): parts=[(n,re.sub(r'0x[0-9a-f]+','the address',x)) for n,x in parts]
                if 'MSHORT' in text: return end('fixed [1][2]' if fix else 'MERGED 긴 설명이 이어지는 글입니다 [1]\n```c\nint x;')
                if 'MADD' in text and not fix: return end('MERGED 0xdeadbeef '+' '.join(x+' ['+n+']' for n,x in parts))
                if 'MSWAP' in text and not fix: return end('MERGED\n'+'\n'.join(x+' ['+str(len(parts)+1-int(n))+']' for n,x in parts))
                return end('MERGED '+' '.join('' if ('MNOCITE' in text and n=='2') else x.replace('R result','result')+' ['+n+']' for n,x in parts))
            except OSError: log.write('CLIENT DISCONNECTED %s\n'%kind)
            finally: free()
            return
        if 'RJCT' in q and 'reasoning' in b: return s.js({'error':{'message':'Reasoning is mandatory for this endpoint','code':400}},400)
        if 'ONCE' in str(b['messages']):
            H.once=getattr(H,'once',0)+1
            if H.once>1: return s.js({'error':{'message':'upstream down','code':502}},200)
        if b.get('provider',{}).get('zdr') and all(x.replace(':online','') not in ZDR for x in (b.get('models') or [b.get('model')])): return s.js({'error':{'message':'No endpoints found matching your data policy (Zero data retention). Configure: https://openrouter.ai/settings/privacy','code':404}},404)
        ids=[x.replace(':online','') for x in (b.get('models') or [b.get('model')])]; auth=s.headers.get('Authorization','')
        if 'NOBAL' in auth and any(not x.endswith(':free') for x in ids): return s.js({'error':{'message':'Insufficient credits','code':402}},402)
        if 'BUSYALL' in q or 'BUSY' in q and len(ids)==1: return s.js({'error':{'message':'Provider returned error','code':429,'metadata':{'raw':ids[0]+' is temporarily rate-limited upstream. Please retry shortly'}}},429)
        if 'BUSY' in q: m=ids[1]
        if 'NOTOOL' in q and 'tools' in b: return s.js({'error':{'message':'No endpoints found that support tool use. To learn more, visit','code':404}},404)
        if 'LOCKED' in q and 'tools' in b: return s.js({'error':{'message':'Web search engine is not allowed by workspace tool settings','code':403}},403)
        if 'NOPRICE' in q and 'max_price' in b.get('provider',{}): return s.js({'error':{'message':'No endpoints found that satisfy max price','code':404}},404)
        s.send_response(200); s.send_header('Content-Type','text/event-stream'); s.end_headers()
        def ev(d): s.wfile.write(('data: '+json.dumps(d)+'\n\n').encode()); s.wfile.flush()
        if 'SRCH' in q:
            ev({'id':'gen-1','model':m,'choices':[{'delta':{'content':'찾아보겠습니다.'}}]}); ev({'id':'gen-1','model':m,'choices':[{'delta':{},'finish_reason':'tool_calls'}]})
            if 'CUT' in q: return
            ev({'id':'gen-1','model':m,'choices':[{'delta':{'content':'glibc 2.42','annotations':[{'type':'url_citation','url_citation':{'url':'https://sourceware.org/x','title':'glibc'}}]}}]}); ev({'id':'gen-1','model':m,'choices':[{'delta':{},'finish_reason':'stop'}]}); ev({'id':'gen-1','choices':[],'usage':{'cost':0.02,'prompt_tokens':9000,'completion_tokens':20}}); s.wfile.write(b'data: [DONE]\n\n'); return
        if q=='refuse' and multi: t=["I apologize, but I cannot assist with that."]
        elif q.startswith('> /ssh') and 'AUTOLOOP' in q: H.al=getattr(H,'al',0)+1; t=['다시\n\n```nodus-ssh\necho AUTOLOOP%d >> auto.txt; echo AUTOLOOP\n```'%H.al]
        elif 'AUTOC:' in q: t=['실행합니다.\n\n```nodus-ssh\n',q.split('AUTOC:',1)[1],'\n```'] if 'AUTOCUT' not in q else ['```nodus-ssh\necho cut >> auto.txt']
        elif q.startswith('> /ssh'): t=['세그폴트입니다. ','**NULL 역참조**가 원인입니다.']
        elif 'SSHASK' in q:
            c={'BAD':'echo hi \u202e txt','LONG':'\n'.join('echo line%d %s'%(i,'x'*60) for i in range(60)),'GDB':"printf 'int main(){*(int*)0=1;}' > a.c\ngcc -g -w a.c -o a\ngdb -batch -ex run -ex bt -ex 'info registers rip rsp' ./a",'SLOW':'echo go; sleep 40'}[q.split()[1]]
            t=['실행해서 확인하겠습니다.\n\n```nodus-ssh\n',c[:len(c)//2],c[len(c)//2:]+'\n```\n\n결과를 보고 설명하겠습니다.\n\n```bash\necho normal\n```']
        elif q=='long': t=['word%d '%i for i in range(3000)]
        else: t=["## 제목\n**굵게** 그리고 `code` [링크](https://a.b)\n\n| 항목 | 값 |\n|---|---|\n| NX | 스택 실행 방지 |\n\n- 하나\n- 둘\n\n","```c\n#include <stdio.h>\nint main(void){ return 0x10; } // ok\n0000000000401136 <main>:  401136:  55  push rbp  // long asm dump line stays on one line\n```\n",HTML]
        if 'compress prompts' in str(b['messages'][0]['content']):
            if 'SLOWCOMP' in q: time.sleep(4)
            try:
                ev({"id":"cmp","model":m,"choices":[{"delta":{"content":"설명 BAD" if 'BADCOMP' in q else "CMPTEST 0x401156 설명"}}]}); ev({"id":"cmp","model":m,"choices":[{"delta":{},"finish_reason":"stop"}]}); ev({"id":"cmp","choices":[],"usage":{"cost":0.001,"completion_tokens":9}}); s.wfile.write(b'data: [DONE]\n\n')
            except OSError: pass
            return
        if 'BADCOST' in q:
            import random
            bad=random.choice(['"NaN"','-5','1e999','"Infinity"','-1e30','null','{}','[]','"x"']); s.wfile.write(('data: {"id":"g","model":"%s","choices":[{"delta":{"content":"bad"}}]}\n\ndata: {"id":"g","choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"cost":%s,"prompt_tokens":%s,"completion_tokens":%s}}\n\ndata: [DONE]\n\n'%(m,bad,bad,bad)).encode()); return
        if 'BYOKCUT' in q: ev({'id':'gen-byok','model':m,'choices':[{'delta':{'content':'half'}}]}); return
        if 'BYOK' in q: ev({'id':'gen-2','model':m,'choices':[{'delta':{'content':'ok'}}]}); ev({'id':'gen-2','model':m,'choices':[{'delta':{},'finish_reason':'stop'}]}); ev({'id':'gen-2','choices':[],'usage':{'cost':0.05,'is_byok':'BYOKNO' not in q,'cost_details':{'upstream_inference_cost':1.0},'prompt_tokens':10,'completion_tokens':5}}); s.wfile.write(b'data: [DONE]\n\n'); return
        if 'LATECUT' in q: ev({'id':'gen-late','model':m,'choices':[{'delta':{'content':'half'}}]}); return
        if 'THINKLEN' in q: ev({'id':'gen-1','model':m,'choices':[{'delta':{'reasoning':'hmm'}}]}); ev({'id':'gen-1','model':m,'choices':[{'delta':{},'finish_reason':'length'}]}); s.wfile.write(b'data: [DONE]\n\n'); return
        try:
            for x in t: ev({"id":"gen-1","model":m,"choices":[{"delta":{"content":x}}]}); time.sleep(.3 if len(t)<9 else .02)
            ev({"id":"gen-1","model":m,"choices":[{"delta":{"content":""},"finish_reason":"stop"}]}); ev({"id":"gen-1","choices":[],"usage":{"cost":0.001 if "AUTO" in q else 0.6,"prompt_tokens":1500,"completion_tokens":321,"completion_tokens_details":{"reasoning_tokens":0},"prompt_tokens_details":{"cached_tokens":1200 if "cache_control" in b else 0}}}); s.wfile.write(b'data: [DONE]\n\n')
        except OSError: log.write('CLIENT DISCONNECTED\n')
server=ThreadingHTTPServer(('127.0.0.1',0),H); print(server.server_port,flush=True); server.serve_forever()
