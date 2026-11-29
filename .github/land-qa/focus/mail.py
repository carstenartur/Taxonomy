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
requirement = json.loads((out.parent / 'Pruefgrenzen.json').read_text())['case']
expected = {'requirement-architecture.pdf', 'requirement-architecture.vsdx', 'architecture-report.docx', 'architecture-report.json'}
now = lambda: datetime.datetime.now(datetime.timezone.utc).isoformat()
http = urllib.request.build_opener(urllib.request.ProxyHandler({}))
def write_json(name, data):
    tmp = out / (name+'.tmp')
    tmp.write_text(json.dumps(data, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    tmp.replace(out / name)

def collect_ids():
    conn = imaplib.IMAP4_SSL('127.0.0.1', 32993, ssl_context=tls, timeout=15)
    conn.login(author, 'test-only')
    conn.select(readonly=True)
    code, rows = conn.uid('SEARCH', None, 'ALL')
    if code != 'OK':
        raise RuntimeError('Cannot search local recipient INBOX')
    return conn, [int(v) for v in rows[0].split()]

if (out / 'manifest.json').exists():
    manifest = json.loads((out / 'manifest.json').read_text())
    assert manifest['requirement'] == requirement
    start = manifest['initialImapUid']
    if manifest.get('verifiedAt'):
        print('Existing email result already verified; no duplicate submission.',flush=True)
        raise SystemExit()
    # Poll the same IMAP messages again from the original recipient UID. The
    # service mailbox is isolated to this case, and the receipt carries the
    # existing status link; no second SMTP message is sent.
    manifest['files'] = []
    print('Resuming existing SMTP submission over IMAPS.',flush=True)
else:
    conn, previous = collect_ids()
    conn.logout()
    start = max(previous, default=0)
    message = EmailMessage(policy=email.policy.SMTP)
    message['From'], message['To'], message['Subject'] = author, service, subject
    message['Date'] = email.utils.format_datetime(datetime.datetime.now(datetime.timezone.utc))
    message['Message-ID'] = email.utils.make_msgid(domain='qa.local')
    message.set_content(requirement)
    (out / '01-anfrage.eml').write_bytes(message.as_bytes())
    with smtplib.SMTP_SSL('127.0.0.1', 32465, context=tls, timeout=15) as smtp:
        smtp.login(author, 'test-only')
        assert not smtp.send_message(message)
    manifest = {'initialImapUid':start, 'submitted': now(), 'sender': author, 'inbound': 'SMTP/TLS', 'retrieval': 'IMAP/TLS', 'response': 'SMTP/TLS',
                'subject': subject, 'requirement': requirement, 'receipt': None, 'result': None, 'files': []}
    write_json('manifest.json', manifest)
    print('Local SMTPS accepted the email request.', flush=True)
terminal_since = None
receipt_deadline = time.monotonic() + 600
seen, status_url, state, last_state = set(), None, None, None
history_path = out / 'statusverlauf.json'
history = json.loads(history_path.read_text()) if history_path.exists() else []
if history: last_state = history[-1].get('state')
receipt_link = re.compile(r'https?://[^\s<>]+/mail-analysis/jobs/[A-Za-z0-9_-]+')
end = time.monotonic() + 4800
while True:
    if time.monotonic() > end:
        raise TimeoutError('SMTP job still unresolved after 80 minutes; see mail/manifest.json')
    try:
        conn, uids = collect_ids()
    except (OSError, imaplib.IMAP4.error) as exc:
        print('IMAP will be retried:', type(exc).__name__, flush=True)
        time.sleep(4)
        continue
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
                if receipt_link.search(body):
                    body = receipt_link.sub('[persönlicher Statuslink entfernt]', body)
                    reply.get_body(preferencelist=('plain',)).set_content(body)
                (out / '03-ergebnis.eml').write_bytes(reply.as_bytes(policy=email.policy.SMTP))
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
        try:
            with http.open(status_url, timeout=24) as response:
                public = json.load(response)
        except (OSError, TimeoutError) as error:
            print('Waiting for the same SMTP job status:',type(error).__name__, flush=True)
            time.sleep(4)
            continue
        state = public.get('state') or public['summary']['state']
        write_json('status.json', public)
        if state != last_state:
            history.append({'time': now(), 'state': state, 'workerState': public.get('workerState')})
            write_json('statusverlauf.json', history)
            print('Queue:', state, flush=True)
            last_state = state
    if state in {'COMPLETED', 'PARTIAL', 'FAILED', 'REJECTED'}:
        manifest['terminalState'] = state
        if terminal_since is None:
            terminal_since = time.monotonic()
        write_json('manifest.json', manifest)
        if not manifest['result'] and time.monotonic() - terminal_since > 180:
            raise RuntimeError('Terminal server state '+state+' observed; final email has not arrived within 180 seconds.')
    if manifest['result'] and state in {'COMPLETED', 'PARTIAL', 'FAILED', 'REJECTED'}:
        break
    if manifest['result'] and not manifest['receipt']:
        raise RuntimeError('Submission was rejected before admission; see captured reply')
    if not status_url and not manifest['result'] and time.monotonic() > receipt_deadline:
        raise RuntimeError('No receipt/status link available after 600 seconds; final queue state is unknown.')
    time.sleep(3)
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
