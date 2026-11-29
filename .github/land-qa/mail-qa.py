#!/usr/bin/env python3
"""Send one real requirement over local SMTPS and inspect receipt, job state and delivered MIME."""
import datetime
import email
import email.policy
import email.utils
import hashlib
import imaplib
import json
import os
import re
import smtplib
import ssl
import time
import urllib.parse
import urllib.request
import zipfile
from email.message import EmailMessage
from io import BytesIO
from pathlib import Path

runtime = Path(os.environ['QA_RUNTIME'])
out = Path(os.environ['QA_EVIDENCE']) / 'mail'
out.mkdir(parents=True, exist_ok=True)
tls = ssl.create_default_context(cafile=str(runtime / 'localhost.pem'))
author, service = 'landesstelle@example.test', 'taxonomy@example.test'
subject = 'Gesamtarchitektur als PDF, Word, Visio und JSON'
requirement = 'Für das Landeshochwasserzentrum soll ein Portal Hochwasserwarnungen für die sächsische Elbe bereitstellen.'
if os.environ.get('QA_MAIL_REQUIREMENT_FILE'):
    requirement = Path(os.environ['QA_MAIL_REQUIREMENT_FILE']).read_text(encoding='utf-8').strip()
    if not requirement:
        raise ValueError('The requested requirement file is empty')
expected = {'requirement-architecture.pdf', 'requirement-architecture.vsdx', 'architecture-report.docx', 'architecture-report.json'}
now = lambda: datetime.datetime.now(datetime.timezone.utc).isoformat()
http = urllib.request.build_opener(urllib.request.ProxyHandler({}))
def write_json(name, data):
    (out / name).write_text(json.dumps(data, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')

def collect_ids():
    conn = imaplib.IMAP4_SSL('127.0.0.1', 31993, ssl_context=tls, timeout=15)
    conn.login(author, 'test-only')
    conn.select(readonly=True)
    code, rows = conn.uid('SEARCH', None, 'ALL')
    if code != 'OK':
        raise RuntimeError('Cannot search local recipient INBOX')
    return conn, [int(v) for v in rows[0].split()]

conn, previous = collect_ids()
conn.logout()
start = max(previous, default=0)
message = EmailMessage(policy=email.policy.SMTP)
message['From'], message['To'], message['Subject'] = author, service, subject
message['Date'] = email.utils.format_datetime(datetime.datetime.now(datetime.timezone.utc))
message['Message-ID'] = email.utils.make_msgid(domain='qa.local')
message.set_content(requirement)
(out / '01-anfrage.eml').write_bytes(message.as_bytes())
with smtplib.SMTP_SSL('127.0.0.1', 31465, context=tls, timeout=15) as smtp:
    smtp.login(author, 'test-only')
    assert not smtp.send_message(message)
manifest = {'submitted': now(), 'sender': author, 'inbound': 'SMTP/TLS', 'retrieval': 'IMAP/TLS', 'response': 'SMTP/TLS',
            'subject': subject, 'requirement': requirement, 'receipt': None, 'result': None, 'files': []}
write_json('manifest.json', manifest)
print('Local SMTPS accepted the email request.', flush=True)
deadline = time.monotonic() + int(os.environ.get('QA_MAIL_TIMEOUT', '2400'))
seen, status_url, state, last_state, history = set(), None, None, None, []
receipt_link = re.compile(r'https?://[^\s<>]+/mail-analysis/jobs/[A-Za-z0-9_-]+')
while time.monotonic() < deadline:
    conn, uids = collect_ids()
    try:
        for uid in uids:
            if uid <= start or uid in seen:
                continue
            code, data = conn.uid('FETCH', str(uid), '(BODY.PEEK[])')
            if code != 'OK':
                continue
            raw = data[0][1]
            reply = email.message_from_bytes(raw, policy=email.policy.default)
            seen.add(uid)
            if subject not in str(reply['Subject']):
                continue
            assert reply['From'].addresses[0].addr_spec == service
            assert reply['To'].addresses[0].addr_spec == author
            assert reply['Auto-Submitted'] == 'auto-replied'
            subject_line = str(reply['Subject'])
            body = reply.get_body(preferencelist=('plain',)).get_content()
            if 'Auftrag eingegangen' in subject_line:
                match = receipt_link.search(body)
                assert match and urllib.parse.urlparse(match.group()).hostname in {'localhost', '127.0.0.1'}
                status_url = match.group() + '/status'
                # Do not archive the bearer capability from the private receipt.
                body = receipt_link.sub('[persönlicher Statuslink entfernt]', body)
                reply.set_content(body)
                (out / '02-eingangsbescheid.eml').write_bytes(reply.as_bytes(policy=email.policy.SMTP))
                manifest['receipt'] = {'received': now(), 'subject': subject_line, 'text': body}
            else:
                (out / '03-ergebnis.eml').write_bytes(raw)
                manifest['result'] = {'received': now(), 'subject': subject_line, 'text': body}
                for attachment in reply.iter_attachments():
                    name = attachment.get_filename()
                    assert name and Path(name).name == name and name not in {r['filename'] for r in manifest['files']}
                    assert name in expected, 'Unexpected attachment: ' + name
                    content = attachment.get_payload(decode=True)
                    assert content, 'Empty attachment: ' + name
                    (out / name).write_bytes(content)
                    manifest['files'].append({'filename': name, 'mediaType': attachment.get_content_type(), 'bytes': len(content),
                                              'sha256': hashlib.sha256(content).hexdigest()})
            write_json('manifest.json', manifest)
            print(subject_line, flush=True)
    finally:
        conn.logout()
    if status_url:
        with http.open(status_url, timeout=12) as response:
            public = json.load(response)
        state = public.get('state') or public['summary']['state']
        write_json('status.json', public)
        if state != last_state:
            history.append({'time': now(), 'state': state, 'workerState': public.get('workerState')})
            write_json('statusverlauf.json', history)
            print('Queue:', state, flush=True)
            last_state = state
    if manifest['result'] and state in {'COMPLETED', 'PARTIAL', 'FAILED', 'REJECTED'}:
        break
    if manifest['result'] and not manifest['receipt']:
        raise RuntimeError('Submission was rejected before admission; see captured reply')
    time.sleep(3)
else:
    raise SystemExit(f'No terminal response before the timeout; latest state: {state}')
assert state in {'COMPLETED', 'PARTIAL'}, 'Mail worker returned ' + str(state)
assert {f['filename'] for f in manifest['files']} == expected
response = manifest['result']
if state == 'PARTIAL':
    assert 'Teilergebnis' in response['subject'] and 'Teilstand' in response['text']
else:
    assert 'Teilergebnis' not in response['subject'] and 'abgeschlossen' in response['text']
assert (out / 'requirement-architecture.pdf').read_bytes().startswith(b'%PDF-')
with zipfile.ZipFile(out / 'requirement-architecture.vsdx') as visio:
    assert 'visio/pages/pages.xml' in visio.namelist()
with zipfile.ZipFile(out / 'architecture-report.docx') as document:
    assert 'Landeshochwasserzentrum' in document.read('word/document.xml').decode()
report = json.loads((out / 'architecture-report.json').read_bytes())
assert report.get('businessText') == requirement
manifest['terminalState'] = state
manifest['verifiedAt'] = now()
write_json('manifest.json', manifest)
print('Verified actual receipt, terminal state, delivered file signatures, requested text and MIME attachments.', flush=True)
