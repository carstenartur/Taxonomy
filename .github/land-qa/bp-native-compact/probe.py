"""Submit one literal archived HTTP body. The later application job uses its own ordinary flow."""
import hashlib,json,os,time
from pathlib import Path
from urllib.request import Request,build_opener,ProxyHandler
from urllib.error import HTTPError
b=Path(os.environ['QA_EVIDENCE'])/'einzel';b.mkdir(exist_ok=True)
p=Path(__file__).with_name('request.json'); data=p.read_bytes()
sha=lambda d:hashlib.sha256(d).hexdigest()
assert sha(data)=='475f5363821f8de44a5cf39b159544c81756698a994855ad5d4d083f5a6fc645'
(b/'request.json').write_bytes(data)
t0=time.monotonic()
try:
    h=build_opener(ProxyHandler({})).open(Request('http://127.0.0.1:18544/v1/chat/completions',data=data,headers={'Content-Type':'application/json'}),timeout=930)
except HTTPError as e: h=e
with h: status,body=h.status,h.read()
elapsed=time.monotonic()-t0
(b/'response.json').write_bytes(body)
parsed=json.loads(body)
choice=(parsed.get('choices') or [{}])[0]
s=choice.get('message',{}).get('content') or ''
try: valid=json.loads(s)
except (ValueError,TypeError): valid=None
assert valid is None or isinstance(valid,dict)
report={'run':os.environ['GITHUB_RUN_ID'],'requestSha256':sha(data),'responseSha256':sha(body),'http':status,'elapsedSeconds':round(elapsed,3),'finishReason':choice.get('finish_reason'),'usage':parsed.get('usage'),'jsonObject':isinstance(valid,dict),'chars':len(s),'nonWhitespaceChars':len(''.join(s.split())),'lines':len(s.splitlines()),'parsed':valid,'rawPrefix':s[:2200]}
(b/'Messung.json').write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n')
examine=status==200 and choice.get('finish_reason')=='stop' and valid is not None
with open(os.environ['GITHUB_OUTPUT'],'a') as f:f.write('complete='+str(examine).lower()+'\n')
print(json.dumps(report,ensure_ascii=False))
