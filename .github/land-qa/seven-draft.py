"""Unconstrained model comparison for one unchanged free-text requirement, before Java application jobs."""
import json
import os
import time
from pathlib import Path
from urllib.request import Request, build_opener, ProxyHandler

out=Path(os.environ['QA_EVIDENCE'])/'free-draft';out.mkdir(parents=True,exist_ok=True)
original='Für das Landeshochwasserzentrum soll ein Portal Hochwasserwarnungen für die sächsische Elbe bereitstellen.'
messages=[{'role':'system','content':'Du hilfst einer Fachstelle, eine neue Anforderung so zu formulieren, dass ein Architekturteam mit ihr arbeiten kann. Schreibe in klarem Deutsch. Ordne Vermutungen und offene Entscheidungen als solche ein.'},
          {'role':'user','content':'Verfasse aus diesem unveränderten Auftrag einen eigenständigen fachlichen Anforderungs- und Architekturentwurf. Beschreibe einen konkreten Ablauf, Beteiligte, benötigte Informationen und Übergaben. Stelle höchstens drei Rückfragen. Nenne keine vorgeblich belegten Zuständigkeiten oder Zahlen, wenn sie im Auftrag fehlen.\n\n'+original}]
body={'model':'qa-model','temperature':0,'max_tokens':900,'messages':messages}
(out/'request.json').write_text(json.dumps(body,ensure_ascii=False,indent=2)+'\n')
http=build_opener(ProxyHandler({}));start=time.monotonic();raw=json.dumps(body,ensure_ascii=False).encode()
with http.open(Request('http://127.0.0.1:18544/v1/chat/completions', data=raw,headers={'Content-Type':'application/json'}),timeout=420) as r:
    response=r.read();code=r.status
(out/'response.json').write_bytes(response)
reply=json.loads(response);choice=reply['choices'][0];answer=choice['message']['content'];usage=reply['usage']
assert code==200 and usage['completion_tokens']>0 and isinstance(answer,str) and answer.strip()
(out/'Entwurf.md').write_text('# Frei formulierter Modellentwurf\n\n'+answer+'\n',encoding='utf-8')
report={'provenance':'Separate direct model comparison. Same unchanged original German requirement. No taxonomy snapshot, catalogue mappings or authority facts were supplied. Java application evidence is captured in the mail, portfolio and interactive stages.',
        'httpStatus':code,'finishReason':choice['finish_reason'],'model':reply.get('model'),'usage':usage,'seconds':round(time.monotonic()-start,2),'source':original}
(out/'provenance.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')
print(json.dumps(report,ensure_ascii=False),flush=True)
