"""Download both actual Java decision-report renders as soon as the first snapshot exists."""
import hashlib
import json
from io import BytesIO
from urllib.parse import quote
from urllib.request import Request
from zipfile import ZipFile

import portfolio as app

ref=app.load('portfolio-original',True)
sid=quote(ref['snapshotId'],safe='');project=int(ref['projectId'])
folder=app.OUT/'exporte'/'original';folder.mkdir(parents=True,exist_ok=True)
results=[]
for ext in ('docx','html'):
    endpoint=f'/api/projects/{project}/snapshots/{sid}/decision-report/{ext}?language=de&profile=COMPACT'
    req=Request(app.BASE+endpoint,headers={'Authorization':'Basic '+app.AUTH,'Accept-Language':'de'})
    with app.HTTP.open(req,timeout=100) as response:
        data=response.read();mime=response.headers.get_content_type();code=response.status
    if ext=='docx':
        with ZipFile(BytesIO(data)) as doc: assert 'word/document.xml' in doc.namelist()
    else:
        assert mime=='text/html' and b'<html' in data.lower()
    (folder/f'original-Kompaktbericht.{ext}').write_bytes(data)
    results.append({'path':endpoint,'httpStatus':code,'mimeType':mime,'bytes':len(data),'sha256':hashlib.sha256(data).hexdigest()})
    print('Actual baseline report',ext,code,len(data),flush=True)
(folder/'early-reports.json').write_text(json.dumps(results,indent=2)+'\n')
