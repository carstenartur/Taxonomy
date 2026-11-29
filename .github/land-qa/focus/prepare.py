from pathlib import Path
import ast
import os
import hashlib
import json
from openpyxl import load_workbook

here=Path(__file__).resolve().parent
out=Path(os.environ['QA_EVIDENCE'])
out.mkdir(exist_ok=True)
spec=json.loads((here/'Abgrenzung.json').read_text())
path=here/'C3-Pruefausschnitt-Elbe.xlsx'
book=load_workbook(path,read_only=True,data_only=True)
inventory={v['code']:v for v in spec['codes']}
actual={}
for sheet in ('Business Processes','Information Products','User Applications'):
    for r in list(book[sheet].values)[1:]:
        actual[r[0]]=r[1],r[2],r[4]
        assert r[0] in inventory and (r[1],r[2])==(inventory[r[0]]['sourceUUID'],inventory[r[0]]['title']) and r[4]==r[0][:2]
assert sorted(inventory)==sorted(actual) and len(actual)==7 and not list(book['Relations'].values)[1:]
pre=next(n for n in ast.parse((here.parent/'portfolio.py').read_text()).body if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=='PRECISE' for t in n.targets))
req=ast.literal_eval(pre.value)
assert 'Sächsischen Landesamt' in req
schema={'method':'Vor dem Lauf festgelegter, hierarchisch abgeflachter Katalogausschnitt. Gleicher fachlicher Text über Projekt und Mail. Separate Datenbank und getrennte Mailboxen. Keine vorgegebenen Kanten oder Scores.',
    'workbookSha256':hashlib.sha256(path.read_bytes()).hexdigest(),'originalCatalogueSha256':spec['sha256'],
    'expectedCodes':sorted(set(inventory)|{'BP','IP','UA'}),'caseSha256':hashlib.sha256(req.encode()).hexdigest(),
    'case':req,'positiveCandidatesToReview':['BP-1017','IP-1412','IP-2056','UA-1580'],
    'negativeControls':['BP-1911','IP-1918','UA-1604'],
    'interpretation':'Vier fachlich benachbarte Kandidaten werden auf Belege, konkrete Beiträge und Domänengrenzen hin geprüft. Korrekte Ablehnung bleibt möglich, insbesondere bei militärisch/maritim geprägten Originaldefinitionen. Personalgewinnung, Reisebestätigung und Gehaltsabrechnung sind Negativkontrollen. Eine unbewertete Kontrolle ist kein korrekter Negativbefund. Bewertungs-, Beziehungs-, Export- und Zustellergebnisse werden getrennt erfasst.'}
assert schema == json.loads((here/'Pruefgrenzen.json').read_bytes()), 'The frozen source or workbook hash changed'
original=here.parents[2]/'taxonomy-knowledge/src/main/resources/data/bilingual'/spec['original']
assert hashlib.file_digest(original.open('rb'), 'sha256').hexdigest() == spec['sha256']
target=out/'Pruefgrenzen.json'
if target.exists():
    assert json.loads(target.read_text())==schema,'Existing frozen case definition differs'
else:
    target.write_text(json.dumps(schema,ensure_ascii=False,indent=2)+'\n')
print('Vorab definierter Prüfausschnitt:',len(inventory),'Katalogblätter, 3 Wurzeln, 0 vorgegebene Beziehungen.')
