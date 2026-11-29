"""Surface small attributable metrics without publishing the runtime or credentials."""
import json
import os
import sys
from pathlib import Path

stage = sys.argv[1]
root = Path(os.environ['QA_EVIDENCE'])
def read(file):
    return json.loads(file.read_text()) if file.is_file() else {}

summary = {'stage':stage}
if stage=='model':
    summary.update(read(root/'model'/'backend.json'))
elif stage.startswith('portfolio'):
    base = root/'portfolio'/'portfolio'
    for name in ('original','sharpened'):
        rev = read(base / (name+'-review.json'))
        res = read(base / (name+'-snapshot.json'))
        if res or rev:
            a = res.get('analysis') or {}
            summary[name] = {k: rev.get(k) for k in ('snapshotId','jobStatus','nodes','relations','sceneNodes','sceneEdges')}
            summary[name].update(primary=a.get('errorMessage'),scope=a.get('analysisScope'),unknown=(a.get('analysisCoverage') or {}).get('unknownNodes'))
    summary['review'] = read(base/'reviewed-version.json')
    summary['synthesis'] = [{k:r.get(k) for k in ('status','failureCode','failureReason')} for r in (read(base/'synthesis-runs.json') or [])]
elif stage=='mail':
    manifest = read(root/'mail'/'mail'/'manifest.json')
    summary.update(status=read(root/'mail'/'mail'/'status.json').get('state'), receipt=bool(manifest.get('receipt')),
       subject=(manifest.get('result') or {}).get('subject'),files=[f['filename'] for f in manifest.get('files',[])])
elif stage=='interactive':
    sess = read(root/'interactive'/'interactive'/'interactive-session.json')
    state = sess.get('actualFinalState') or sess.get('failureState') or {}
    summary.update({k:state.get(k) for k in ('lastAnalysisStatus','positive','modelElements','modelRelationships','scope','recoveryState')})
    summary['driverError'] = sess.get('driverError')
else:
    raise ValueError(stage)
value=json.dumps(summary,ensure_ascii=False,indent=2)
(root/f'{stage}.json').write_text(value+'\n')
print(value,flush=True)
if os.environ.get('GITHUB_STEP_SUMMARY'):
    with open(os.environ['GITHUB_STEP_SUMMARY'],'a',encoding='utf-8') as report:
        report.write('### '+stage+'\n\n```json\n'+value+'\n```\n\n')
