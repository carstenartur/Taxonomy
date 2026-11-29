"""Render and inspect the files delivered by the application for this public test case."""
import base64
import hashlib
import io
import json
import os
import re
import shutil
import sqlite3
import subprocess
import tempfile
import textwrap
import zipfile
from pathlib import Path
from urllib import request, parse
from xml.etree import ElementTree as ET

from PIL import Image, ImageChops, ImageDraw, ImageFont, ImageStat

evidence = Path(os.environ["QA_EVIDENCE"]).resolve()
out = evidence / "exports"
out.mkdir(parents=True, exist_ok=True)
runtime = Path(os.environ["QA_RUNTIME"]).resolve() / "export-inspection"
runtime.mkdir(parents=True, exist_ok=True)
case_words = ("hochwasser", "warnportal", "warninformation", "pegel", "messwert", "prognose",
              "wasserbehörde", "elbe", "dresden", "riesa", "zeitpunkt", "lfu", "lhwz", "alarmstuf")
docs = []
seen = {}
cards = []
pdf_cmd = Path("taxonomy-reporting/src/main/java/com/taxonomy/reporting/render/decision/VisioDrawingPdf.java")
font_file = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"

def run(args, *, timeout=150, **kwargs):
    return subprocess.run(list(map(str, args)), check=True, timeout=timeout, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, **kwargs).stdout

def terms(text):
    # Preserve literal distinctions. Presence of a word does not imply factual correctness.
    folded = text.casefold()
    return [word for word in case_words if word.casefold() in folded]

def sheet(paths, name, title):
    # Small contact sheets in addition to the separate, full-resolution rendered pages.
    w, h, cols = 420, 338, min(len(paths), 3)
    canvas = Image.new("RGB", (cols*w, 44+((len(paths)+cols-1)//cols)*h), "#f2f2f2")
    draw = ImageDraw.Draw(canvas)
    font = ImageFont.truetype(font_file, 15)
    draw.text((8, 11), title, fill="#222222", font=font)
    for i, path in enumerate(paths):
        with Image.open(path) as original:
            image = original.convert("RGB")
        image.thumbnail((w-16, h-36))
        x, y = i%cols*w, 44+i//cols*h
        canvas.paste(image, (x+(w-image.width)//2, y))
        draw.text((x+8, y+h-27), path.stem, fill="#333333", font=font)
    dest = out / name
    canvas.save(dest, quality=78, optimize=True)
    return dest

def display_jpeg(path):
    # Only this synthetic public case's rendered documents enter this log (never UI, MIME, or session data).
    data = base64.b64encode(path.read_bytes()).decode()
    print("EXPORT-VISUAL-BEGIN", path.name)
    for line in textwrap.wrap(data, 2800):
        print("EXPORT-VISUAL-CHUNK", line)
    print("EXPORT-VISUAL-END", path.name)

def pdf(path, directory, record):
    info = run(["pdfinfo", path]).decode()
    count = int(re.search(r"^Pages:\s+(\d+)", info, re.M).group(1))
    record["pages"] = count
    extracted = run(["pdftotext", "-layout", path, "-"]).decode("utf-8", "replace")
    (directory / "text.txt").write_text(extracted)
    page_texts = extracted.split("\f")[:count]
    record["sourceTerms"] = terms(extracted)
    record["pagesWithoutCaseVocabulary"] = [i+1 for i,t in enumerate(page_texts) if not terms(t)]
    record["hasPartialStatus"] = "PARTIAL" in extracted
    record["hasSourceLabel"] = bool(re.search(r"Ausgangsanforderung|Ursprungsanforderung|Originalanforderung|source requirement|ursprüngliche Anforderung", extracted, re.I))
    record["textLength"] = len(extracted.strip())
    blanks, paths = [], []
    for number in range(1, count+1):
        stem = directory / f"Seite-{number:03d}"
        run(["pdftoppm", "-f", number, "-l", number, "-singlefile", "-scale-to", "1350", "-png", path, stem])
        target = stem.with_suffix(".png")
        with Image.open(target) as image:
            pixels = image.convert("L")
            if ImageStat.Stat(pixels).stddev[0] < 2:
                blanks.append(number)
        paths.append(target)
    record["visuallyBlankPages"] = blanks
    for start in range(0,len(paths),9):
        name = f"{directory.name}-bogen-{start//9+1:02d}.jpg"
        item = sheet(paths[start:start+9], name, f"{record['source']}  ·  {start+1}–{min(start+9,count)} / {count}")
        if not start:
            cards.append(item)

def native_archi(path, directory, record):
    # Match the project's pinned Archi release; render imported Exchange diagrams with Archi's own exporter.
    package = next(p for p in json.loads(Path(".mvn/product-artifacts.json").read_text())["artifacts"]
                   if p["id"]=="archi-linux-x64")
    install = runtime/"archi"
    archive = runtime/"archi.tgz"
    if not install.exists():
        run(["curl","--fail","--silent","--show-error","--location","--max-time","110",
             "--max-filesize",str(package["maxBytes"]),"-o",archive,package["source"]],timeout=120)
        if hashlib.sha256(archive.read_bytes()).hexdigest() != package["sha256"]:
            raise ValueError("Pinned Archi checksum mismatch")
        install.mkdir()
        run(["tar","-xzf",archive,"-C",install])
    archi=next(p for p in install.rglob("Archi") if p.is_file() and os.access(p,os.X_OK))
    report_dir=runtime/(directory.name+"-archi")
    returned=runtime/(directory.name+"-roundtrip.xml")
    run(["xvfb-run","--auto-servernum",archi,"-nosplash","-consoleLog","-application","com.archimatetool.commandline.app",
         "-data",str(runtime/"ArchiWorkspace"),"--abortOnException","--xmlexchange.import",path,
         "--xmlexchange.export",returned,"--html.createReport",report_dir,"-vmargs","-Xmx384m","-XX:ActiveProcessorCount=2"],timeout=140)
    if not returned.exists(): raise ValueError("Archi did not export the imported model")
    nodes=ET.parse(path).getroot()
    view_ids={e.get("identifier") for e in nodes.iter() if e.tag.rsplit("}",1)[-1]=="view"}
    images=[p for p in report_dir.rglob("*.png") if p.stem in view_ids]
    if not images:
        # HTML export may prepend or normalize exchange IDs; select documented report image directory only.
        images=[p for p in report_dir.rglob("*.png") if p.parent.name=="images" and p.stat().st_size>2500
                and any(re.fullmatch(r"id-[a-f0-9]{12,}", part) for part in p.relative_to(report_dir).parts[:-1])]
    record["archiVersion"]=package["version"]
    record["nativeViewImages"]=len(images)
    record["rendering"]="Archi imported and re-exported the Exchange model; its generated HTML report supplied the view images."
    outputs=[]
    for i, image in enumerate(sorted(images),1):
        target=directory/f"Archi-{i:03d}.png"
        shutil.copyfile(image,target)
        outputs.append(target)
    for i in range(0,len(outputs),9):
        sheet_path=sheet(outputs[i:i+9],directory.name+f"-Archi-{i//9+1:02d}.jpg",path.name+" · Archi "+package["version"])
        if not i: cards.append(sheet_path)

def inspect(path, folder):
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    key = f"{folder.name}/{path.relative_to(folder)}"
    if digest in seen:
        docs.append({"source":key,"identicalTo":seen[digest],"sha256":digest})
        return
    folder_key = re.sub(r"[^A-Za-z0-9_.-]", "-", f"{folder.name}-{path.stem}")[-85:]
    directory = out / (folder_key+"-"+digest[:7])
    directory.mkdir(exist_ok=True)
    record = {"source":key,"sha256":digest,"bytes":path.stat().st_size}
    seen[digest] = key
    docs.append(record)
    suffix = path.suffix.lower()
    if suffix == ".pdf":
        pdf(path,directory,record)
    elif suffix in (".vsdx", ".docx"):
        with zipfile.ZipFile(path) as z:
            if suffix == ".vsdx":
                pages = ET.fromstring(z.read("visio/pages/pages.xml"))
                record["nativePageNames"] = [x.get("Name") or x.get("NameU") for x in pages if x.tag.endswith("}Page")]
                dest = directory / "visio.pdf"
                # The app's independent LibreOffice consumer keeps every drawing page, including side pages.
                run(["java", pdf_cmd, path.resolve(), dest.resolve()],timeout=240)
            else:
                document = ET.fromstring(z.read("word/document.xml"))
                record["paragraphs"] = sum(1 for e in document.iter() if e.tag.endswith("}p"))
                record["tables"] = sum(1 for e in document.iter() if e.tag.endswith("}tbl"))
                record["embeddedImages"] = sum(1 for name in z.namelist() if name.startswith("word/media/"))
                profile = directory / ".office"
                try:
                    run(["soffice","-env:UserInstallation="+profile.as_uri(),"--headless","--norestore","--convert-to","pdf:writer_pdf_Export","--outdir",directory,path])
                finally:
                    shutil.rmtree(profile,ignore_errors=True)
                dest = directory / (path.stem+".pdf")
        pdf(dest,directory,record)
    elif suffix == ".qea":
        with sqlite3.connect(path.as_uri()+"?mode=ro", uri=True) as db:
            record["integrity"] = db.execute("pragma integrity_check").fetchone()[0]
            record["nativeTables"] = {t:db.execute("SELECT COUNT(*) FROM "+t).fetchone()[0]
                                      for t in ("t_object","t_connector","t_diagram","t_diagramobjects")}
            record["diagramNames"] = [v[0] for v in db.execute("SELECT Name FROM t_diagram ORDER BY Diagram_ID")]
            record["sourceTerms"] = terms(" ".join(str(v) for values in db.execute("select Name,Note from t_object") for v in values))
            record["rendering"] = "SQLite structure inspected. Native Enterprise Architect rendering not exercised."
    elif suffix == ".svg":
        svg = ET.parse(path).getroot()
        text = " ".join("".join(item.itertext()) for item in svg.iter() if item.tag.endswith("}text"))
        record["sourceTerms"] = terms(text)
        record["viewBox"] = svg.get("viewBox")
        target = directory / "Grafik.png"
        run(["rsvg-convert","--keep-aspect-ratio","-w","1500","-h","1700","-b","white","-o",target,path],timeout=90)
        cards.append(sheet([target], directory.name+"-uebersicht.jpg",key))
    elif suffix == ".xml":
        model = ET.parse(path).getroot()
        element = lambda tag: [n for n in model.iter() if n.tag.rsplit("}",1)[-1]==tag]
        record["elements"] = len(element("element"))
        record["relationships"] = len(element("relationship"))
        record["views"] = len(element("view"))
        record["sourceTerms"] = terms(" ".join(model.itertext()))
        record["rendering"] = "Original ArchiMate Exchange file, model and diagram references inspected."
        ids = {node.get("identifier") for node in element("element")}
        record["missingEndpoints"] = [r.get("identifier") for r in element("relationship") if r.get("source") not in ids or r.get("target") not in ids]
        if record["views"]:
            native_archi(path, directory, record)
    elif suffix in (".html",".htm"):
        text = re.sub("<[^>]+>"," ",path.read_text())
        record["sourceTerms"] = terms(text)
        profile = directory / ".browser"
        target = directory / "Browser.png"
        try:
            chrome = shutil.which("google-chrome") or shutil.which("chromium") or shutil.which("chromium-browser")
            run([chrome,"--headless","--no-sandbox","--disable-gpu","--disable-dev-shm-usage",
                 "--user-data-dir="+str(profile),"--hide-scrollbars","--window-size=1280,975",
                 "--screenshot="+str(target), path.as_uri()],timeout=60)
        finally:
            shutil.rmtree(profile,ignore_errors=True)
        cards.append(sheet([target], directory.name+"-uebersicht.jpg",key))

def download_inputs():
    credentials = json.loads((Path(os.environ["QA_RUNTIME"])/"connection.json").read_text())
    base = credentials["url"].rstrip("/")
    if parse.urlsplit(base).hostname not in ("localhost","127.0.0.1","::1"):
        raise ValueError("The synthetic test application must listen on loopback")
    token = base64.b64encode((credentials["username"]+":"+credentials["password"]).encode()).decode()
    class LocalOnly(request.HTTPRedirectHandler):
        def redirect_request(self,*args):
            return None
    http = request.build_opener(request.ProxyHandler({}),LocalOnly())
    receipts=[]
    def fetch(endpoint,target,body=None,workspace=None):
        headers={"Authorization":"Basic "+token,"Accept-Language":"de","Content-Type":"application/json"}
        if workspace is not None: headers["X-Taxonomy-Workspace-Id"] = str(workspace)
        request_doc = request.Request(base+endpoint, data=None if body is None else json.dumps(body,ensure_ascii=False).encode(), headers=headers)
        try:
            with http.open(request_doc,timeout=180) as response:
                data=response.read()
                kind=response.headers.get_content_type()
                if kind=="text/html" and target.suffix not in (".html",".htm"):
                    raise ValueError("unexpected HTML response")
                target.parent.mkdir(parents=True,exist_ok=True)
                target.write_bytes(data)
                receipts.append({"file":target.name,"status":response.status,"bytes":len(data),"type":kind,"endpoint":endpoint})
        except Exception as exc:
            receipts.append({"file":target.name,"status":getattr(exc,"code",None),"error":type(exc).__name__,"endpoint":endpoint})
    state_file=evidence/"interactive"/"analysis-state.json"
    if state_file.exists():
        state=json.loads(state_file.read_text())
        view=dict(state.get("currentArchView") or {})
        original=state.get("lastAnalyzedText")
        scores=state.get("currentScores") or {}
        target=state_file.parent/"exporte"
        if view.get("includedElements") and original:
            view.setdefault("originalRequirementText",original)
            if not view.get("analysisStatus") and state.get("lastAnalysisStatus"): view["analysisStatus"]=state["lastAnalysisStatus"]
            for ext, id in (("pdf","pdf"),("svg","svg"),("vsdx","visio"),("archimate.xml","archimate"),("sparx.zip","sparx")):
                fetch("/api/diagram/current/"+id+"?locale=de",target/("arbeitsansicht."+ext),view)
        ref=state.get("analysisReference")
        if ref or scores and original:
            report={"analysisReference":ref,"language":"de"} if ref else {
                "businessText":original,"scores":scores,"minScore":20,"reasons":state.get("currentReasons") or {},"language":"de"}
            if not ref and state.get("currentNodeAssessments"): report["nodeAssessments"]=state["currentNodeAssessments"]
            for id,ext in (("html","html"),("docx","docx"),("json","json")):
                fetch("/api/report/"+id,target/("architekturbericht."+ext),report,ref.get("workspaceId") if ref else None)

    # Each known coordinate was produced by this run. Keep the starting and refined results separate.
    portfolio=evidence/"portfolio"
    for stage in ("original","sharpened"):
        ref=Path(os.environ["QA_RUNTIME"])/f"portfolio-{stage}.json"
        if not ref.exists(): continue
        p=json.loads(ref.read_text())
        if not p.get("snapshotId") or not p.get("projectId"): continue
        workbench=portfolio/f"{stage}-architecture.json"
        projection=json.loads(workbench.read_text()) if workbench.exists() else {}
        workspace=projection.get("workspaceId") if isinstance(projection,dict) else None
        endpoint=f"/api/projects/{int(p['projectId'])}/architecture-workbench/{parse.quote(str(p['snapshotId']),safe='')}"
        target=portfolio/"exporte"/stage
        report=f"/api/projects/{int(p['projectId'])}/snapshots/{parse.quote(str(p['snapshotId']),safe='')}/decision-report/"
        for ext in ("docx","html"):
            # A partial snapshot without a renderable graph still has its source and decision record.
            fetch(report+ext+"?language=de&profile=COMPACT",target/(stage+"-Kompaktbericht."+ext),workspace=workspace)
        for ext in ("pdf","svg","vsdx","archimate.xml","archimate.zip"):
            fetch(endpoint+"."+ext+("?language=de" if ext in ("pdf","svg","vsdx") else ""),target/(stage+"."+ext),workspace=workspace)
    (out/"Abrufe.json").write_text(json.dumps(receipts,ensure_ascii=False,indent=2))

download_inputs()
folders = [evidence / key for key in ("portfolio","mail","interactive")]
for folder in folders:
    if not folder.is_dir():
        continue
    for path in sorted(folder.rglob("*")):
        if not path.is_file():
            continue
        suffix = path.suffix.lower()
        if suffix not in (".docx",".vsdx",".qea",".pdf",".svg",".xml",".html",".htm"):
            continue
        # Actual returned report/diagram files only. Do not render authentication pages or copied UI.
        if suffix in (".html",".htm") and not re.search(r"report|bericht",path.name,re.I):
            continue
        if suffix == ".xml" and "archimate" not in path.name.lower():
            continue
        try:
            inspect(path,folder)
        except Exception as issue:
            record = docs[-1] if docs and docs[-1].get("source") == f"{folder.name}/{path.relative_to(folder)}" else {}
            record["inspectionError"] = type(issue).__name__+": "+str(issue)[:360]
            if record not in docs: docs.append(record)

(out/"Pruefinventar.json").write_text(json.dumps(docs,ensure_ascii=False,indent=2))
for record in docs:
    print("EXPORT-CHECK", json.dumps(record,ensure_ascii=False))
for card in cards:
    display_jpeg(card)
if not docs:
    print("EXPORT-CHECK No application-produced visual exports were available in the three evidence directories.")
