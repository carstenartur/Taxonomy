"""Independent, source-backed candidate check on the unchanged seven catalogue entries. No scores supplied."""
from pathlib import Path
import hashlib,json,os,time
from urllib.request import Request,urlopen
from urllib.error import HTTPError
here=Path(__file__).resolve().parent
out=Path(os.environ['QA_EVIDENCE'])/'independent-candidates'
out.mkdir(parents=True,exist_ok=True)
data=json.loads((here/'candidates.json').read_bytes())
system="""Du prüfst für eine Architektin genau einen Katalogeintrag gegen eine Anforderung. Ordne zuerst die spezifische Hauptfunktion des Eintrags ein. Prüfe, ob die Anforderung diese Funktion tatsächlich verlangt oder von ihr abhängt. Eine allgemeine Ähnlichkeit zwischen dem Wort „Information“ oder „Daten“ und einem Eintrag reicht dafür nicht. Wähle BELEGT, wenn eine konkrete Textstelle den spezifischen Beitrag trägt, FACHFREMD bei sachfremder Hauptfunktion und OFFEN bei möglicher, unzureichend belegter Nutzung. Antworte kurz. Das Feld textbeleg enthält ein wortgetreues Zitat oder eine leere Zeichenfolge für FACHFREMD oder OFFEN."""
schema={'type':'object','properties':{'urteil':{'type':'string','enum':['BELEGT','OFFEN','FACHFREMD']},'textbeleg':{'type':'string'},'begruendung':{'type':'string'}},'required':['urteil','textbeleg','begruendung'],'additionalProperties':False}
for n in data['entries']:
 prompt={'anforderung':data['source'],'eintrag':n}
 body={'model':'qa-model','messages':[{'role':'system','content':system},{'role':'user','content':json.dumps(prompt,ensure_ascii=False)}],'temperature':0,'max_tokens':350,'response_format':{'type':'json_schema','json_schema':{'name':'independent_catalogue_check','strict':True,'schema':schema}}}
 req=json.dumps(body,ensure_ascii=False).encode();t=time.monotonic()
 try:r=urlopen(Request('http://127.0.0.1:18544/v1/chat/completions',data=req,headers={'Content-Type':'application/json'}),timeout=220)
 except HTTPError as e:r=e
 with r:raw=r.read();status=r.status
 row={'status':status,'code':n['code'],'requestSha256':hashlib.sha256(req).hexdigest(),'seconds':round(time.monotonic()-t,2),'response':json.loads(raw)}
 (out/(n['code']+'.json')).write_text(json.dumps(row,ensure_ascii=False,indent=2))
 print(n['code'],status,flush=True)
