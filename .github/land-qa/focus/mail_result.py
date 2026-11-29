"""Verify a real recipient's message, including an explicitly explained partial delivery."""
import email
import email.policy
import hashlib
import json
import sys
import zipfile
from pathlib import Path


def verify(out):
    manifest = json.loads((out / 'manifest.json').read_bytes())
    status = json.loads((out / 'status.json').read_bytes())['state']
    assert manifest['receipt'] and manifest['result']
    assert status in {'PARTIAL', 'COMPLETED'} and manifest['terminalState'] == status
    message = email.message_from_bytes((out / '03-ergebnis.eml').read_bytes(), policy=email.policy.default)
    text = message.get_body(preferencelist=('plain',)).get_content()
    assert str(message['Subject']) == manifest['result']['subject']
    assert text.splitlines() == manifest['result']['text'].splitlines()
    files = {row['filename']: row for row in manifest['files']}
    attachments = list(message.iter_attachments())
    assert len(attachments) == len(files) == len(manifest['files'])
    for part in attachments:
        name = part.get_filename()
        assert name in files
        content = part.get_payload(decode=True)
        assert content == (out / name).read_bytes()
        assert hashlib.sha256(content).hexdigest() == files[name]['sha256']
    if status == 'PARTIAL':
        assert 'Teilergebnis' in str(message['Subject']) and 'Teilstand' in text
    else:
        assert 'Teilergebnis' not in str(message['Subject']) and 'abgeschlossen' in text
    if not files:
        assert status == 'PARTIAL' and 'Diese Nachricht enthält keine Exportdateien.' in text
        return {'terminalState':status, 'verifiedFiles':[], 'architectureElements':None, 'delivery':'clarification only'}
    report_names = {'architecture-report.json', 'architecture-report.docx'}
    assert report_names <= files.keys()
    report = json.loads((out / 'architecture-report.json').read_bytes())
    assert report.get('businessText') == manifest['requirement']
    with zipfile.ZipFile(out / 'architecture-report.docx') as package:
        assert package.testzip() is None
        assert b'Landeshochwasserzentrum' in package.read('word/document.xml')
    elements = (report.get('architectureView') or {}).get('includedElements') or []
    if elements:
        assert files.keys() == report_names | {'requirement-architecture.vsdx','requirement-architecture.pdf'}
        assert (out / 'requirement-architecture.pdf').read_bytes().startswith(b'%PDF-')
        with zipfile.ZipFile(out / 'requirement-architecture.vsdx') as package:
            assert package.testzip() is None and 'visio/pages/pages.xml' in package.namelist()
        delivery = 'reports and diagrams'
    else:
        assert files.keys() == report_names and status == 'PARTIAL'
        assert 'kein Architekturdiagramm gespeichert' in text and 'nicht lieferbar:' in text
        assert 'PDF' in text and 'Visio' in text
        delivery = 'reports only'
    return {'terminalState':status, 'verifiedFiles':sorted(files), 'architectureElements':len(elements), 'delivery':delivery}


if __name__ == '__main__':
    print(json.dumps(verify(Path(sys.argv[1])), indent=2))
