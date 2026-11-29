"""Summarize actual retained evidence and render the generated artifacts without an extra model call."""
from pathlib import Path
from tempfile import TemporaryDirectory
import hashlib, json, os, shutil, subprocess, zipfile
from xml.etree import ElementTree
import fitz
from PIL import Image, ImageDraw, ImageOps
from playwright.sync_api import sync_playwright

root=Path(os.environ['QA_EVIDENCE'])
spec=json.loads((root/'Pruefgrenzen.json').read_text())
def read(path): return json.loads(path.read_text()) if path.is_file() else {}
def digest(path): return hashlib.sha256(path.read_bytes()).hexdigest()
job=read(root/'Auftrag.json'); shot=read(root/'Snapshot.json'); a=shot.get('analysis') or {}
view=a.get('architectureView') or {}
coverage=(a.get('analysisCoverage') or {}).get('nodes') or {}
items=view.get('includedElements') or []; edges=view.get('includedRelationships') or []
scores=a.get('scores') or {}; assessments=a.get('nodeAssessments') or {}; case=spec['case']
current=read(root/'Anforderung.json').get('currentVersion') or {}
assert not current or current.get('text')==case
if shot:
 assert shot['summary']['requirementVersionId']==current['id']
 assert view.get('originalRequirementText') in (None,case)
def result(code):
 rows=assessments.get(code) or []
 if isinstance(rows,dict): rows=[rows]
 return {'code':code,'assessmentState':coverage.get(code,{}).get('state'),'score':scores.get(code),
         'containedInGraph':any(e.get('nodeCode')==code for e in items),
         'reason':(a.get('reasons') or {}).get(code),'coverage':coverage.get(code), 'evidence':[
             {'status':r.get('evidenceStatus'),'quote':r.get('requirementQuote'),
              'quoteOccursVerbatim':(r.get('requirementQuote') in case if r.get('requirementQuote') else None),
              'assessment':r.get('requirementStatus'),'reason':r.get('nodeContribution') or r.get('rationale')} for r in rows]}
mail=read(root/'mail'/'manifest.json'); last_mail=read(root/'mail'/'status.json')
manifest={'caseSha256':spec['caseSha256'],'projectStatus':job.get('status'), 'snapshotId':shot.get('summary',{}).get('id'),
 'modelBinding':{k:v for k,v in (a.get('modelBinding') or {}).items() if k in ('commit','semanticRevision','providerId','modelName')},
 'architecture':{'elements':len(items),'relationships':len(edges),'elementCodes':[e.get('nodeCode') for e in items],
                 'edges':[{'source':e.get('sourceCode'),'type':e.get('relationType'),'target':e.get('targetCode'),'reason':e.get('includedBecause') or e.get('derivationReason')} for e in edges]},
 'professionallyAdjacentCandidates':[result(c) for c in spec['positiveCandidatesToReview']],
 'outOfScopeControls':[result(c) for c in spec['negativeControls']],
 'coverage':{k:v for k,v in (a.get('analysisCoverage') or {}).items() if k!='nodes'},
 'warnings':a.get('warnings',[]),'relationSearch':{k:v for k,v in (a.get('relationSearchReport') or {}).items() if k in ('result','totalCalls','stopReason','warnings')},
 'documentResponses': read(root/'Abrufe.json'),
 'mail':{'submitted':bool(mail.get('submitted')),'actualReceipt':bool(mail.get('receipt')),'actualFinalMessage':bool(mail.get('result')),
         'observedState':last_mail.get('state'),'terminalState':mail.get('terminalState'),'verifiedAt':mail.get('verifiedAt'),
         'attachedFiles':mail.get('files') or []},'artifacts':[]}
stage='Nach-Mailpruefung' if mail else 'Vor-Mailpruefung'
out=root/'Ansichten'
out.mkdir(exist_ok=True)
def render(source,channel):
 dest=out/channel/source.stem; dest.mkdir(parents=True,exist_ok=True)
 entry={'path':str(source.relative_to(root)),'sha256':digest(source),'size':source.stat().st_size}
 suffix=source.suffix.lower()
 if suffix in ('.docx','.vsdx'):
    with zipfile.ZipFile(source) as package:
        assert not package.testzip()
        member='word/document.xml' if suffix=='.docx' else 'visio/pages/pages.xml'
        data=ElementTree.fromstring(package.read(member));entry['packageValid']=True
        if suffix=='.docx':
            words=' '.join(t.text or '' for t in data.iter() if t.tag.endswith('}t'))
            entry['mentionsCase']=('Landeshochwasserzentrum' in words)
    with TemporaryDirectory() as profile:
        try:
            r=subprocess.run(['soffice','-env:UserInstallation='+Path(profile).as_uri(),'--headless','--convert-to','pdf','--outdir',str(dest),str(source)],stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=110)
        except (OSError,subprocess.TimeoutExpired) as exc:
            entry['renderError']=type(exc).__name__;return entry
    pdf=dest/(source.stem+'.pdf')
    if not pdf.exists():entry['renderError']='LibreOffice did not produce a PDF';return entry
 elif suffix=='.pdf':pdf=source
 elif suffix in ('.svg','.html'):
    if suffix=='.svg': ElementTree.parse(source)
    with sync_playwright() as pw:
        browser=pw.chromium.launch(executable_path=shutil.which('google-chrome'),args=['--no-sandbox','--disable-gpu','--disable-dev-shm-usage'])
        page=browser.new_page(viewport={'width':1280,'height':900},locale='de-DE')
        page.goto(source.as_uri(),wait_until='load')
        if suffix=='.svg': page.locator('svg').first.screenshot(path=str(dest/'Browser.png'))
        else: page.screenshot(path=str(dest/'Browser.png'))
        browser.close()
    entry['preview']=str((dest/'Browser.png').relative_to(root));return entry
 elif suffix=='.json':
    data=read(source);entry['jsonKeys']=list(data)[:30]
    if source.name=='architecture-report.json':entry['textMatches']=data.get('businessText')==case
    return entry
 else: return entry
 with fitz.open(pdf) as doc:
    entry['pages']=len(doc); thumbnails=[]
    for i,p in enumerate(doc):
        if i>=12 and i!=len(doc)-1: continue
        pic=p.get_pixmap(matrix=fitz.Matrix(1.1,1.1),alpha=False);img=Image.frombytes('RGB',[pic.width,pic.height],pic.samples)
        img.save(dest/f'Seite-{i+1:02d}.png')
        tile=Image.new('RGB',(205,245),'white');img.thumbnail((200,218));tile.paste(img,((205-img.width)//2,8));ImageDraw.Draw(tile).text((7,225),f'{i+1} / {len(doc)}',fill='#222');thumbnails.append(tile)
    if thumbnails:
       cols=min(4,len(thumbnails));rows=(len(thumbnails)+cols-1)//cols;sheet=Image.new('RGB',(cols*208,rows*248),'#d1d5db')
       for i,im in enumerate(thumbnails):sheet.paste(im,((i%cols)*208,(i//cols)*248))
       sheet.save(dest/'Kontaktbogen.jpg',quality=84);entry['preview']=str((dest/'Kontaktbogen.jpg').relative_to(root))
 return entry
for dirname in ('Exporte','mail'):
 for file in sorted((root/dirname).glob('*')):
    if file.suffix.lower() not in ('.docx','.vsdx','.pdf','.svg','.html','.json') or file.name in ('status.json','manifest.json','statusverlauf.json','monitor.json'):continue
    record=out/dirname/file.stem/'Datei.json'
    data=read(record)
    if not data or data.get('sha256')!=digest(file) or data.get('renderError'):
        try:data=render(file,dirname)
        except Exception as error:data={'path':str(file.relative_to(root)),'sha256':digest(file),'renderError':type(error).__name__+': '+str(error)[:220]}
        record.parent.mkdir(parents=True,exist_ok=True);record.write_text(json.dumps(data,ensure_ascii=False,indent=2))
    manifest['artifacts'].append(data)
(root/(stage+'.json')).write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n')
print(stage,'Portfolio:',manifest['projectStatus'],'Elemente/Beziehungen:',len(items),len(edges),'Mail:',manifest['mail']['observedState'],len(manifest['mail']['attachedFiles']),'Dateien.',flush=True)
