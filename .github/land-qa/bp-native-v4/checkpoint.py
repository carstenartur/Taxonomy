"""Archive the first real relation response without assuming it is accepted by the product."""
import json
import os
import time
from pathlib import Path
root=Path(os.environ['QA_EVIDENCE'])
runtime=Path(os.environ['QA_RUNTIME'])
start=time.monotonic()
while True:
    terminal=(runtime/'portfolio.rc').is_file()
    found=[]
    for f in sorted((root/'wire').glob('*/transport.json')):
        try:
            req=json.loads((f.parent/'request.json').read_text())
            status=json.loads(f.read_text())
            res=json.loads((f.parent/'response.json').read_text())
        except (OSError,ValueError): continue
        phase=req.get('response_format',{}).get('json_schema',{}).get('name','')
        if phase.startswith('relation_') and status.get('upstreamStatus')==200 and res.get('choices'):
            found.append({'phase':phase,'exchange':f.parent.name,'durationSeconds':status.get('elapsedSeconds'),
                          'finishReason':res['choices'][0].get('finish_reason'),'usage':res.get('usage')})
    if found or terminal or time.monotonic()-start>3300:
        (root/'Zwischenbefund.json').write_text(json.dumps({'jobAlreadyEnded':terminal,'firstRealRelationResponse':found[:1],'elapsedSeconds':round(time.monotonic()-start,2)},indent=2)+'\n')
        print('Real completed relation response:',bool(found),'portfolio job already ended:',terminal,flush=True)
        break
    time.sleep(10)
