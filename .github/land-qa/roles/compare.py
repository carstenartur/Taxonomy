"""Paired, independent generations. Persist the original model output even if it is inconclusive."""
import hashlib,json,os,time
from pathlib import Path
from urllib.request import Request,urlopen
from urllib.error import HTTPError
src=Path(__file__).resolve().parent
out=Path(os.environ['QA_EVIDENCE'])/'role-comparison'
out.mkdir(parents=True,exist_ok=True)
pairs=[('before','Anfrage-vorher.json'),('after','Anfrage-nachher.json')]
profiles=[json.loads((src/path).read_bytes()) for _,path in pairs]
assert all(j['model']=='qa-model' and j['temperature']==0 for j in profiles)
assert all(profiles[0][k]==profiles[1][k] for k in profiles[0] if k!='messages')
assert profiles[0]['messages']!=profiles[1]['messages']
for (kind,path),body in zip(pairs,profiles):
 body['max_tokens']=4096
 request=json.dumps(body,ensure_ascii=False).encode()
 h=hashlib.sha256(request).hexdigest()
 started=time.time()
 req=Request('http://127.0.0.1:18544/v1/chat/completions',data=request,headers={'Content-Type':'application/json'})
 try:r=urlopen(req,timeout=500)
 except HTTPError as exc:r=exc
 with r: status=r.status; blob=r.read()
 (out/(kind+'-raw.json')).write_bytes(blob)
 result=json.loads(blob)
 row={'profile':kind,'model':body['model'],'schema':body['response_format']['json_schema']['name'],'sha256Request':h,'status':status,'seconds':round(time.time()-started,2),'outputLimit':4096,'usage':result.get('usage')}
 if result.get('choices'):
  c=result['choices'][0];row['finishReason']=c.get('finish_reason')
  try:row['modelAssessment']=json.loads(c['message']['content'])
  except ValueError:row['modelAssessment']=None
 (out/(kind+'.json')).write_text(json.dumps(row,ensure_ascii=False,indent=2))
 print(kind,row['status'],row.get('finishReason'),row['seconds'],flush=True)
