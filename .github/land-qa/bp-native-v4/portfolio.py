"""Submit one closed-scope FULL portfolio job and retain its HTTP responses and exports."""
from hashlib import sha256
from pathlib import Path
import json
import os
import runpy
import time
from urllib.error import HTTPError
from urllib.request import Request

common = runpy.run_path(str(Path(__file__).resolve().parents[1] / 'portfolio.py'))
call = common['call']
root = Path(os.environ['QA_EVIDENCE'])
mode = os.environ['QA_BP_MODE']
if mode not in ('FULL','TAXONOMIES_ONLY'): raise ValueError(mode)
project_key = 'ELBE-BP-V4-' + ('FULL' if mode=='FULL' else 'TAX')
root.mkdir(parents=True, exist_ok=True)
source = common['PRECISE']
source_hash = '4ecfad30916cef03f44c656ed45009e31ac40d6f57837f74063fbb8aedac6691'
assert sha256(source.encode()).hexdigest() == source_hash

def write(name, obj):
    dest = root / (name + '.json')
    temp = dest.with_suffix('.tmp')
    temp.write_text(json.dumps(obj, indent=2, ensure_ascii=False) + '\n')
    temp.replace(dest)

from urllib.request import Request as HttpRequest
user_prefs=HttpRequest(common['BASE']+'/api/preferences', headers={'Authorization':'Basic '+common['AUTH'],'Accept':'application/json'})
with common['HTTP'].open(user_prefs,timeout=20) as resp:
    timeout=json.load(resp).get('llm.timeout.seconds')
assert int(timeout)==900, f'Unexpected effective timeout: {timeout}'
write('Laufgrenzen',{'actualProviderTimeoutSeconds':int(timeout),'probeTransportTimeoutSeconds':int(os.environ['QA_WIRE_READ_TIMEOUT']),
                     'analysisDeadlineSeconds':int(os.environ['TAXONOMY_ANALYSIS_RUNTIME_MAXIMUM_DURATION_SECONDS']),
                     'claimTimeoutSeconds':int(os.environ['TAXONOMY_PORTFOLIO_ANALYSIS_CLAIM_TIMEOUT_SECONDS']),
                     'contextTokens':os.environ['QA_CONTEXT'],'outputTokens':os.environ['QA_OUTPUT']})

create = call('POST','/api/projects',{'projectKey':project_key,'title':'Pegelbeobachtung an der sächsischen Elbe','description':'Eigenständige Portfolioanalyse im Geschäftsprozesse-Zweig des unveränderten siebenblättrigen Prüfkatalogs.'})
prefix = f"/api/projects/{create['id']}"
req = call('POST',prefix+'/requirements',{'requirementKey':'ELBE-BP-PROZESSE','title':'Warnportal für die sächsische Elbe','text':source})
write('Anforderung', req)
version = req['currentVersion']['id']
scope = {'taxonomyRoots':['BP'], 'mode':mode}
payload = {'analysisLanguage':'de','provider':'CUSTOM_OPENAI','maxArchitectureNodes':25,
           'idempotencyKey':project_key+'-'+os.environ['GITHUB_RUN_ID'],'requirementVersionId':version,'model':{'scope':scope}}
write('Anfrage',payload)
job = call('POST',f"{prefix}/requirements/{req['id']}/analyses",payload)
jid = job['id']
write('Auftrag',job)
started = time.monotonic()
last_minute = -1
while job['status'] in ('QUEUED','RUNNING','PENDING'):
    time.sleep(8)
    elapsed = int((time.monotonic()-started)/60)
    if elapsed>110: raise TimeoutError('The original admitted job is still running')
    try:
        job = call('GET',prefix+'/analysis-jobs/'+jid)
    except (OSError,TimeoutError):
        continue
    write('Auftrag',job)
    if elapsed!=last_minute:
        print(f"{elapsed} min · {job['status']}", flush=True)
        last_minute=elapsed
assert len(job['items'])==1
item=job['items'][0]
sid=item.get('snapshotId')
print('Portfolio status',job['status'],'item status',item['status'],'snapshot',sid,flush=True)
if not sid: raise RuntimeError('No published snapshot: '+str(job.get('errorSummary')))
snapshot_uri=f'{prefix}/snapshots/{sid}'
snapshot=call('GET',snapshot_uri);write('Snapshot',snapshot)
analysis=snapshot['analysis']
assert analysis['analysisScope']==scope
assert snapshot['summary']['requirementVersionId']==version
bench=prefix+'/architecture-workbench/'+sid
formats=[('Werkbank.json',bench),('Gesamtbericht.docx',snapshot_uri+'/decision-report/docx'),('Fachbericht.json',snapshot_uri+'/decision-report/json'),('Kompaktbericht.html',snapshot_uri+'/decision-report/html?profile=COMPACT'),('Architekturbericht.docx',snapshot_uri+'/architecture-report/docx'),('Architektur.svg',bench+'.svg'),('Architektur.pdf',bench+'.pdf'),('Architektur.vsdx',bench+'.vsdx')]
exports=root/'Exporte';exports.mkdir(exist_ok=True);log=[]
for fname,uri in formats:
    req=Request(common['BASE']+uri+('&' if '?' in uri else '?')+'language=de',headers={'Authorization':'Basic '+common['AUTH'],'Accept-Language':'de'})
    try:
        response=common['HTTP'].open(req,timeout=165)
    except HTTPError as error:
        response=error
    with response:
        body=response.read();row={'datei':fname,'status':response.status,'mime':response.headers.get_content_type(),'bytes':len(body)}
        if response.status==200:
            (exports/fname).write_bytes(body);row['sha256']=sha256(body).hexdigest()
        else: row['detail']=body.decode(errors='replace')[:650]
    log.append(row);write('Abrufe',log);print(fname,row['status'],flush=True)
view=analysis.get('architectureView') or {}
cov=analysis.get('analysisCoverage') or {}
nodes=cov.get('nodes') or {}
search=analysis.get('relationSearchReport') or {}
out={'projectJob':job['status'],'itemStatus':item['status'],'snapshotStatus':snapshot['summary']['status'],'snapshotId':sid,
     'scope':analysis['analysisScope'],'sourceSha256':source_hash,'inputCatalogue':json.loads((Path(os.environ['QA_CATALOGUE_EVIDENCE'])/'Geladene-Katalogcodes.json').read_text()),
     'rawScores':analysis.get('rawScores'),'coverageCounts':{k:v for k,v in cov.items() if k!='nodes'},
     'coverageByNode':nodes,'includedElements':[n.get('nodeCode') for n in view.get('includedElements') or []],
     'relations':view.get('includedRelationships') or [],'modelEvidence':analysis.get('nodeAssessments'),
     'relationshipSearch':{k:search.get(k) for k in ('stopReason','searchExhausted','totalCalls','progress','warnings')},
     'jobError':job.get('errorSummary'),'snapshotError':analysis.get('errorMessage'),'http':log}
write('Auswertung',out)
print(json.dumps({k:out[k] for k in ('projectJob','itemStatus','scope','coverageCounts','rawScores','includedElements')},ensure_ascii=False),flush=True)
