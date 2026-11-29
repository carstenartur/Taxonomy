"""Execute the unmodified requests produced by the product protocol, without supplying outcomes."""
from pathlib import Path
import hashlib,json,os,sys,time
from urllib.request import Request,urlopen
from urllib.error import HTTPError
src=Path(__file__).parent;out=Path(os.environ['QA_EVIDENCE'])/'responses';out.mkdir(exist_ok=True)
for key in sys.argv[1:]:
 data=(src/(key+'.json')).read_bytes(); wire=json.loads(data)
 assert wire['model']=='qa-model' and wire['temperature']==0 and wire['max_tokens']==4096
 meta={'input':key, 'sha256':hashlib.sha256(data).hexdigest(), 'started':time.time()}
 req=Request('http://127.0.0.1:18544/v1/chat/completions',data=data,headers={'Content-Type':'application/json'})
 try:r=urlopen(req,timeout=600)
 except HTTPError as e:r=e
 with r:blob=r.read();meta['http']=r.status
 (out/(key+'-raw.json')).write_bytes(blob);meta['seconds']=round(time.time()-meta['started'],2)
 response=json.loads(blob)
 if 'choices' in response:meta['finishReason']=response['choices'][0].get('finish_reason');meta['usage']=response.get('usage')
 (out/(key+'-metadata.json')).write_text(json.dumps(meta,indent=2)); print(meta,flush=True)
