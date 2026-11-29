"""Keep one real channel running while independent Actions steps publish its first responses."""
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import time
from urllib.request import build_opener, ProxyHandler

base=Path(os.environ['QA_RUNTIME']);ev=Path(os.environ['QA_EVIDENCE']);http=build_opener(ProxyHandler({}))
action, stage=sys.argv[1:3]
channel={'automatic-mail':'mail','baseline':'portfolio','revised':'portfolio','user-interface':'interactive'}[stage]
work=base/'stage-progress'/stage; work.mkdir(parents=True,exist_ok=True)
out=ev/'progress';out.mkdir(parents=True,exist_ok=True)
status=work/'terminal.json';started=work/'started.json'

def save(p, obj):
    temp=p.with_suffix('.tmp');temp.write_text(json.dumps(obj,ensure_ascii=False,indent=2)+'\n');temp.replace(p)

def observe():
    source={'automatic-mail': 'mail/manifest.json','baseline':'portfolio/original-job.json',
            'revised':'portfolio/sharpened-job.json','user-interface':'interactive/interactive-session.json'}[stage]
    path=ev/channel/source
    record={'stage':stage,'elapsedSeconds':round(time.time()-json.loads(started.read_text())['start'],1),'observedFile':source}
    if path.exists():
        try: doc=json.loads(path.read_bytes())
        except ValueError: doc={}
        if stage=='automatic-mail':
            record.update(receipt=bool(doc.get('receipt')),files=[x['filename'] for x in doc.get('files',[])],result=(doc.get('result') or {}).get('subject'))
        elif stage=='user-interface':
            record['lastBrowserObservation']=(doc.get('observations') or [{}])[-1].get('stage')
        else:
            record.update(job=doc.get('id'),status=doc.get('status'),items=[{k:i.get(k) for k in ('status','snapshotId')} for i in doc.get('items',[])])
    try:
        with http.open('http://127.0.0.1:18544/metrics',timeout=3) as r: metrics=r.read().decode()
        record['modelCounters']={line.split()[0]:line.split()[-1] for line in metrics.splitlines() if line.startswith('llamacpp:') and len(line.split())==2 and any(w in line for w in ('tokens_total','requests_processing','requests_deferred'))}
    except OSError as error:record['metricsError']=type(error).__name__
    if status.exists(): record['driverExit']=json.loads(status.read_bytes())['exitCode']
    print(json.dumps(record,ensure_ascii=False),flush=True)
    return record

if action=='start':
    limit=int(sys.argv[3]);cmd=sys.argv[4:];assert cmd
    if started.exists():raise SystemExit('Stage already submitted')
    save(started,{'stage':stage,'start':time.time(),'deadlineSeconds':limit})
    with (work/'driver.log').open('wb') as log:
        subprocess.Popen([sys.executable,__file__,'supervise',stage,str(limit),*cmd],start_new_session=True,stdin=subprocess.DEVNULL,stdout=log,stderr=subprocess.STDOUT)
elif action=='supervise':
    limit=int(sys.argv[3]);cmd=sys.argv[4:]
    process=subprocess.Popen(cmd,start_new_session=True)
    try:code=process.wait(timeout=limit)
    except subprocess.TimeoutExpired:
        os.killpg(process.pid,signal.SIGTERM)
        try:process.wait(timeout=5)
        except subprocess.TimeoutExpired:os.killpg(process.pid,signal.SIGKILL);process.wait()
        code=124
    save(status,{'exitCode':code,'ended':time.time()})
elif action in ('checkpoint','finish'):
    end=time.monotonic()+(int(sys.argv[3]) if action=='checkpoint' else json.loads(started.read_text())['deadlineSeconds']+60)
    while True:
        r=observe()
        milestone=(r.get('receipt') or r.get('job') or r.get('lastBrowserObservation'))
        if status.exists() or time.monotonic()>=end or action=='checkpoint' and milestone:break
        time.sleep(10 if action=='checkpoint' else 45)
    save(out/(stage+'-'+action+'.json'),r)
    if action=='finish':
        if not status.exists():raise SystemExit('Stage driver did not report a terminal result')
        print((work/'driver.log').read_text(errors='replace')[-4200:]);raise SystemExit(json.loads(status.read_bytes())['exitCode'])
else:raise SystemExit('Use start/checkpoint/finish')
