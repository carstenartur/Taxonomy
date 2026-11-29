"""Run each real portfolio milestone independently so its records are available before the next one."""
import sys
import time
from urllib.parse import urlencode

import portfolio as app


def retained(label, version, project, requirement):
    detail, workbench = app.snapshot(label, project, requirement, version)
    outcome = app.evaluate(label, detail, workbench)
    print('RETAINED', label, {k: outcome.get(k) for k in ('snapshotId', 'jobStatus', 'nodes', 'relations')}, flush=True)
    return detail


stage = sys.argv[1]
if stage == 'baseline':
    app.initialize()
coords = app.load('portfolio-start', True)
pid, rid = coords['projectId'], coords['requirementId']
reqpath = f'/api/projects/{pid}/requirements/{rid}'
version = app.load('requirement', True)['currentVersionId']
if stage == 'baseline':
    retained('original', version, pid, rid)
elif stage == 'review':
    baseline = app.load('portfolio-original', True)
    original = app.load('original-snapshot')
    if original['summary']['id'] != baseline['snapshotId']:
        raise ValueError('Stored baseline snapshot identity differs from the reviewed result')
    try:
        new_version = app.reformulate(reqpath, version, baseline['snapshotId'])
        origin = 'source-based human revision and reviewed adoption of proposal'
    except Exception as error:
        app.save('reformulation-error', {'message': str(error)})
        # Keep failures visible; exercise the ordinary creation of the same human-authored version.
        current = app.call('GET', reqpath)
        if (current.get('currentVersion') or {}).get('text') != app.PRECISE:
            app.call('POST', reqpath + '/versions', {'text': app.PRECISE, 'changeReason': app.REASON})
            current = app.call('GET', reqpath)
        if (current.get('currentVersion') or {}).get('text') != app.PRECISE:
            raise ValueError('Human-authored fallback version was not retained') from error
        new_version = current['currentVersionId']
        origin = 'ordinary human-authored version after recorded reformulation failure'
    proposal_origin = (app.OUT / 'proposal-origin.json')
    if proposal_origin.is_file():
        ident = app.load('proposal-origin')['id']
        limit = time.monotonic() + 240
        while True:
            runs = app.save('synthesis-runs', app.call('GET', reqpath + '/reformulations/' + ident + '/synthesis-runs'))
            if all(r.get('status') not in ('RUNNING','QUEUED','PENDING','STARTED') for r in runs): break
            if time.monotonic() >= limit: raise TimeoutError('Prior synthesis still running; no second analysis will be submitted')
            time.sleep(4)
    if new_version == version: raise ValueError('Revised requirement has the original version ID')
    app.save('reviewed-version', {'origin': origin, 'versionId': new_version, 'snapshotId': baseline['snapshotId']})
elif stage == 'revised':
    baseline = app.load('original-snapshot')
    new_version = app.load('reviewed-version')['versionId']
    refined = retained('sharpened', new_version, pid, rid)
    a, b = baseline['summary']['id'], refined['summary']['id']
    if a == b: raise ValueError('Distinct requirement versions share a snapshot')
    app.save('diff', app.call('GET', f'/api/projects/{pid}/snapshots/diff?' + urlencode({'older': a, 'newer': b})))
    replay = app.call('GET', f'/api/projects/{pid}/snapshots/{a}')
    outcomes = {label: app.load(label + '-review') for label in ('original', 'sharpened')}
    outcomes['refinementSource'] = app.load('reviewed-version')['origin']
    outcomes['originalSnapshotReplayStable'] = replay == baseline
    app.save('outcomes', outcomes)
    if not outcomes['originalSnapshotReplayStable']:
        raise ValueError('Retained baseline changed after second analysis')
else:
    raise SystemExit('Use baseline, review or revised')
