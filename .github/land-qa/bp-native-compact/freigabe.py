"""Require scrutiny of the actual API response and a decision tied to this response and this run."""
import json,time,os,base64
from pathlib import Path
from urllib.request import Request,urlopen
from urllib.error import HTTPError
e=Path(os.environ['QA_EVIDENCE']); result=json.loads((e/'einzel/Messung.json').read_text())
accepted=False; decision=None
if os.environ['CHECK_COMPLETE']=='true':
    uri='https://api.github.com/repos/'+os.environ['GITHUB_REPOSITORY']+'/contents/.github/land-qa/bp-native-compact/decision.json?ref=qa%2Flandeshochwasser-20261129'
    for _ in range(180):
        try:
            with urlopen(Request(uri+'&ts='+str(time.time_ns()),headers={'Authorization':'Bearer '+os.environ['GH_TOKEN'],'Accept':'application/vnd.github+json','User-Agent':'saxony-qualified-qa'}),timeout=12) as r:
                f=json.load(r)
            cur=json.loads(base64.b64decode(f['content']))
            if str(cur.get('run'))==result['run'] and cur.get('responseSha256')==result['responseSha256']:
                decision=cur;accepted=cur.get('eligible') is True;break
        except HTTPError as err:
            if err.code not in (404,429,500,502,503):raise
        time.sleep(6)
    if decision is None: raise RuntimeError('No product-validated and domain-reviewed verdict within 18 minutes; no portfolio job submitted')
else: decision={'eligible':False,'reason':'No complete native JSON response with finish_reason=stop.'}
(e/'Freigabe.json').write_text(json.dumps(decision,ensure_ascii=False,indent=2)+'\n')
with open(os.environ['GITHUB_OUTPUT'],'a') as f:f.write('approved='+str(accepted).lower()+'\n')
print(json.dumps(decision,ensure_ascii=False))
