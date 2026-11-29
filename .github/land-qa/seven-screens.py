"""Capture the actual retained requirement and architecture workbenches before shutdown."""
import json
import os
from pathlib import Path
from playwright.sync_api import sync_playwright

runtime = Path(os.environ['QA_RUNTIME'])
out = Path(os.environ['QA_EVIDENCE']) / 'portfolio' / 'screens'
out.mkdir(parents=True, exist_ok=True)
conn = json.loads((runtime / 'connection.json').read_text())
with sync_playwright() as api:
    browser = api.chromium.launch(args=['--no-sandbox', '--disable-dev-shm-usage'])
    page = browser.new_page(locale='de-DE', viewport={'width': 1440, 'height': 1000})
    page.goto(conn['url'] + '/login?lang=de', wait_until='domcontentloaded')
    page.locator('input[name=username]').fill(conn['username'])
    page.locator('input[name=password]').fill(conn['password'])
    page.locator('input[name=password]').press('Enter')
    page.wait_for_url(lambda u: '/login' not in u)
    for stage in ('start', 'original', 'sharpened'):
        ref = runtime / f'portfolio-{stage}.json'
        if not ref.exists(): continue
        url = json.loads(ref.read_text())['url']
        response = page.goto(url, wait_until='networkidle', timeout=60000)
        if response and response.ok:
            page.screenshot(path=str(out / f'{stage}.png'))
        (out / f'{stage}.json').write_text(json.dumps({'url':url, 'httpStatus':response.status if response else None,
              'title':page.title(), 'visibleText':page.locator('body').inner_text()[:1800]}, ensure_ascii=False,indent=2))
    browser.close()
