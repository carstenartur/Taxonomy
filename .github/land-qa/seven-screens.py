"""Capture the retained requirement and the exact saved workbench for each snapshot."""
import json
import os
from pathlib import Path
from urllib.parse import urlencode
from playwright.sync_api import sync_playwright

runtime = Path(os.environ['QA_RUNTIME'])
out = Path(os.environ['QA_EVIDENCE']) / 'portfolio' / 'screens'
out.mkdir(parents=True, exist_ok=True)
conn = json.loads((runtime / 'connection.json').read_text())
errors = []
with sync_playwright() as api:
    browser = api.chromium.launch(executable_path=os.environ.get('QA_BROWSER_EXECUTABLE'),
                                  args=['--no-sandbox', '--disable-dev-shm-usage'])
    page = browser.new_page(locale='de-DE', viewport={'width': 1440, 'height': 1000})
    page.goto(conn['url'] + '/login?lang=de', wait_until='domcontentloaded')
    page.locator('input[name=username]').fill(conn['username'])
    page.locator('input[name=password]').fill(conn['password'])
    page.locator('input[name=password]').press('Enter')
    page.wait_for_url(lambda u: '/login' not in u)
    for stage in ('start', 'original', 'sharpened'):
        ref = runtime / f'portfolio-{stage}.json'
        if not ref.exists():
            continue
        source = json.loads(ref.read_text())
        if stage == 'start':
            url = source['url']
            ready = '#requirementKey:not(:empty)'
        else:
            pins = urlencode({'projectId': source['projectId'], 'snapshotId': source['snapshotId'], 'lang': 'de'})
            url = f"{conn['url']}/architecture/workbench?{pins}"
            ready = '#snapshotEmptyState:visible, #architectureCanvas [data-node-id]:visible'
        observation = {'url': url, 'snapshotId': source.get('snapshotId')}
        try:
            response = page.goto(url, wait_until='domcontentloaded', timeout=60000)
            observation['httpStatus'] = response.status if response else None
            if not response or not response.ok:
                raise RuntimeError('The requested page did not respond successfully')
            surface = page.locator(ready).first
            surface.wait_for(state='visible', timeout=60000)
            page.screenshot(path=str(out / f'{stage}.png'))
            observation.update(title=page.title(), visibleText=page.locator('body').inner_text()[:1800])
        except Exception as exc:
            observation['error'] = str(exc)
            errors.append(stage)
        (out / f'{stage}.json').write_text(json.dumps(observation, ensure_ascii=False, indent=2))
    browser.close()
if errors:
    raise SystemExit('Missing retained workbench screenshots: ' + ', '.join(errors))
