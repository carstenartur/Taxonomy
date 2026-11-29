"""Use actual stage outcomes to distinguish a complete run, a retained partial result and a failed channel."""
import json
import os
from pathlib import Path

root = Path(os.environ['QA_EVIDENCE'])
def read(path, fallback=None):
    return json.loads(path.read_text()) if path.is_file() else fallback

portfolio = root/'portfolio'/'portfolio'
checks = {}
for label in ('original', 'sharpened'):
    rev = read(portfolio / f'{label}-review.json', {})
    if (rev.get('nodes') or 0) < 1 or not rev.get('sceneNodes') or rev.get('invalidLinkEndpoints'):
        status = 'missing usable retained architecture'
    elif rev['jobStatus'] == 'SUCCESS' and (rev.get('relations') or 0) > 0:
        status = 'complete architecture with recorded relations'
    else:
        status = 'partial retained architecture'
    checks['portfolio-'+label] = {'result':status, **{k:rev.get(k) for k in ('snapshotId','jobStatus','nodes','relations','sceneEdges')}}
mail = read(root/'mail'/'mail'/'manifest.json', {})
checks['mail'] = {'state':mail.get('terminalState'), 'receivedConfirmation':bool(mail.get('receipt')), 'verifiedFiles':len(mail.get('files') or []), 'verificationCompleted':bool(mail.get('verifiedAt'))}
ui = read(root/'interactive'/'interactive'/'interactive-session.json', {})
final = ui.get('actualFinalState') or {}
checks['interactive'] = {key:final.get(key) for key in ('lastAnalysisStatus','positive','modelElements','modelRelationships')}
checks['interactive']['driverError'] = ui.get('driverError')
checks['retainedBaselineUnchanged'] = read(portfolio/'outcomes.json',{}).get('originalSnapshotReplayStable')
checks['reformulation'] = {'modelRuns': [{k:r.get(k) for k in ('status','failureCode')} for r in read(portfolio/'synthesis-runs.json',[])], 'reviewedVersion':read(portfolio/'reviewed-version.json',{}).get('origin')}
criteria = [all(c['result'].startswith('complete') for k,c in checks.items() if k.startswith('portfolio-')),
            checks['mail']['state'] == 'COMPLETED' and checks['mail']['verifiedFiles'] == 4 and checks['mail']['verificationCompleted'],
            final.get('lastAnalysisStatus') == 'SUCCESS' and (final.get('modelElements') or 0) > 0 and not ui.get('driverError'),
            checks['retainedBaselineUnchanged'] is True, not (portfolio/'reformulation-error.json').exists(),
            any(r.get('status') in ('SUCCESS','COMPLETED','SUCCEEDED') for r in checks['reformulation']['modelRuns'])]
verdict = {'complete':all(criteria),'channels':checks,'interpretation':'Technical completeness; substantive conclusions require review against Pruefmassstab.md.'}
pretty = json.dumps(verdict,ensure_ascii=False,indent=2)
(root/'acceptance.json').write_text(pretty+'\n')
print(pretty,flush=True)
if not verdict['complete']: raise SystemExit('Incomplete acceptance result: consult the retained stage evidence.')
