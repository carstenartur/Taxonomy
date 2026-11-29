"""Read and write only the second, reduced-catalogue QA database via ordinary product endpoints."""
import hashlib,json,os,runpy,time
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request
src=Path(__file__).resolve().parents[1]
common=runpy.run_path(str(src/'portfolio.py'))
call,save=common['call'],common['save']; out=Path(os.environ['QA_EVIDENCE']);out.mkdir(exist_ok=True)
def write(name,value):
    tmp=out/(name+'.tmp');tmp.write_text(json.dumps(value,ensure_ascii=False,indent=2));tmp.replace(out/(name+'.json'))
key='ELBE-C3-AUSSCHNITT';projects=call('GET','/api/projects');project=next((p for p in projects if p['projectKey']==key),None) or call('POST','/api/projects',{'projectKey':key,'title':'Elbe – begrenzter Katalogvergleich','description':'Drei Wurzeln und sieben vorab ausgewählte echte C3-Einträge. Fachfremde Kontrollkandidaten sind enthalten.'});pid=project['id']; root=f'/api/projects/{pid}'
requirements=call('GET',root+'/requirements');req=next((r for r in requirements if r['requirementKey']=='ELBE-FACHLICH'),None) or call('POST',root+'/requirements',{'requirementKey':'ELBE-FACHLICH','title':'Portal für Hochwasserwarnungen','text':common['PRECISE']}); rid=req['id']; write('Anforderung',req); version=req['currentVersion']['id'] if isinstance(req.get('currentVersion'),dict) else req.get('currentVersionId');print('Isoliertes Projekt',pid,'Anforderung',rid,'Version',version,flush=True)
payload={'analysisLanguage':'de','provider':'CUSTOM_OPENAI','maxArchitectureNodes':25,'idempotencyKey':os.environ.get('QA_FOCUS_IDEMPOTENCY_KEY',key+'-V1'),'model':{'scope':{'taxonomyRoots':['BP','IP','UA'],'mode':'FULL'}}};
if version:payload['requirementVersionId']=version
job=call('POST',root+f'/requirements/{rid}/analyses',payload);jid=job['id'];started=time.monotonic();write('Auftrag',job)
while job['status'] in ('QUEUED','RUNNING','PENDING'):
    if time.monotonic() - started > 4800:
        raise TimeoutError('Project job still active after 80 minutes; see Auftrag.json')
    time.sleep(6)
    try:
        job=call('GET',root+'/analysis-jobs/'+jid)
    except (OSError,TimeoutError) as error:
        print('Polled job unavailable, will check same job again:',type(error).__name__,flush=True)
        continue
    write('Auftrag',job)
item=next(iter(job.get('items',[])),{}); sid=item.get('snapshotId');print('Ergebnis',job['status'],sid,flush=True)
if not sid:raise RuntimeError('No published snapshot. See Auftrag.json')
shotpath=root+'/snapshots/'+sid;shot=call('GET',shotpath); write('Snapshot',shot)
bench=root+'/architecture-workbench/'+sid
art=out/'Exporte';art.mkdir(exist_ok=True);log=[]
for fname,uri in [('Werkbank.json',bench),('Gesamtbericht.docx',shotpath+'/decision-report/docx'),('Kompaktbericht.html',shotpath+'/decision-report/html?profile=COMPACT'),('Architekturbericht.docx',shotpath+'/architecture-report/docx'),('Architektur.svg',bench+'.svg'),('Architektur.pdf',bench+'.pdf'),('Architektur.vsdx',bench+'.vsdx')]:
    mode='&' if '?' in uri else '?'; request=Request(common['BASE']+uri+mode+'language=de',headers={'Authorization':'Basic '+common['AUTH'],'Accept-Language':'de'});
    try: response=common['HTTP'].open(request,timeout=150)
    except HTTPError as e:response=e
    with response:
        body=response.read();row={'datei':fname,'status':response.status,'mime':response.headers.get_content_type(),'bytes':len(body)}
        if response.status==200:
            (art/fname).write_bytes(body);row['sha256']=hashlib.sha256(body).hexdigest()
        else:row['detail']=body.decode(errors='replace')[:500]
    log.append(row);write('Abrufe',log);print(fname,row['status'],row['bytes'],flush=True)
