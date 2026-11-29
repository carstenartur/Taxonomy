#!/usr/bin/env python3
"""Run the Saxon flood-warning case against the actual Taxonomy HTTP application."""
import base64
import hashlib
import json
import os
import sys
import time
import uuid
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, build_opener, ProxyHandler

RUNTIME = Path(os.environ["QA_RUNTIME"])
OUT = Path(os.environ["QA_EVIDENCE"]) / "portfolio"
OUT.mkdir(parents=True, exist_ok=True)
CONFIG = json.loads((RUNTIME / "connection.json").read_text())
BASE = CONFIG["url"].rstrip("/")
AUTH = base64.b64encode((CONFIG["username"] + ":" + CONFIG["password"]).encode()).decode()
HTTP = build_opener(ProxyHandler({}))
KEY = "LHWZ-ELBE-20261129"
SHORT = "Für das Landeshochwasserzentrum soll ein Portal Hochwasserwarnungen für die sächsische Elbe bereitstellen."
PRECISE = ("Das Landeshochwasserzentrum im Sächsischen Landesamt für Umwelt, Landwirtschaft und Geologie soll "
           "die Pegel der sächsischen Elbe beobachten, ihre zeitliche Entwicklung bewerten und Hochwasserwarnungen "
           "an beteiligte Behörden und die Öffentlichkeit übermitteln. Das Portal soll Pegel, Gewässerabschnitt, "
           "Zeitpunkt und Wasserstand in Zentimetern anzeigen. Es soll gemessene Wasserstände, Prognosen und die "
           "jeweils pegelspezifischen Alarmstufenbereiche unterscheiden. Die zuständige untere Wasserbehörde ruft "
           "Alarmstufen für den jeweiligen Flussabschnitt aus. Das Portal soll die behördliche Entscheidung "
           "getrennt von der Warninformation des Landeshochwasserzentrums darstellen.")
REASON = "Fachliche Präzisierung anhand des sächsischen Hochwassernachrichtendienstes und der Rollen der Wasserbehörden."
REFS = [
    ["Warnprozess und Beteiligte", "https://www.hochwasserzentrum.sachsen.de/umwelt/infosysteme/lhwz/hochwassernachrichten-und-alarmdienst.html"],
    ["Zuständige untere Wasserbehörde und pegelspezifische Alarmstufen", "https://www.hochwasserzentrum.sachsen.de/umwelt/infosysteme/lhwz/hochwassermeldepegel-und-alarmstufen.html"],
    ["Dresden, Prognose vom 16.09.2024 für Mittwoch im Bereich 3", "https://www.medienservice.sachsen.de/medien/news/1079735"],
    ["Tabelle 4, Dresden 18.09.2024 22:30 610 cm Bereich 3; Riesa 19.09.2024 08:15 666 cm Bereich 2", "https://www.umwelt.sachsen.de/umwelt/infosysteme/lhwz/download/Monatsbericht_2024_09.pdf"]
]


def save(name, value, runtime=False):
    path = (RUNTIME if runtime else OUT) / (name + ".json")
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    temp.replace(path)
    return value


def load(name, runtime=False):
    return json.loads(((RUNTIME if runtime else OUT) / (name + ".json")).read_text())


class ApiProblem(ValueError):
    def __init__(self, method, path, status, data):
        try:
            self.problem = json.loads(data)
        except (ValueError, UnicodeDecodeError):
            self.problem = {}
        self.status = status
        super().__init__(f"{method} {path}: HTTP {status}: {data[:1200].decode(errors='replace')}")


def call(method, path, payload=None, rev=None):
    body = json.dumps(payload, ensure_ascii=False).encode() if payload is not None else None
    headers = {"Accept": "application/json", "Accept-Language": "de", "Authorization": "Basic " + AUTH}
    if body is not None:
        headers["Content-Type"] = "application/json"
    if rev is not None:
        headers["If-Match"] = '"' + str(rev) + '"'
    req = Request(BASE + path, data=body, method=method, headers=headers)
    started = time.monotonic()
    trace = {"atEpoch": time.time(), "method": method, "path": path}
    if rev is not None:
        trace["ifMatch"] = rev
    try:
        try:
            response = HTTP.open(req, timeout=90)
        except HTTPError as err:
            response = err
        with response:
            data = response.read()
            trace.update(status=response.status, responseSha256=hashlib.sha256(data).hexdigest(),
                         contentType=response.headers.get("Content-Type"), bytes=len(data))
            if response.status >= 400:
                trace["error"] = data[:1200].decode(errors="replace")
                raise ApiProblem(method, path, response.status, data)
            return json.loads(data) if data else None
    finally:
        trace["elapsedSeconds"] = round(time.monotonic() - started, 3)
        with (OUT / "http.jsonl").open("a", encoding="utf-8") as file:
            file.write(json.dumps(trace, ensure_ascii=False) + "\n")


def initialize():
    projects = call("GET", "/api/projects")
    project = next((p for p in projects if p["projectKey"] == KEY), None)
    if project is None:
        project = call("POST", "/api/projects", {"projectKey": KEY, "title": "Hochwasserwarnungen an der sächsischen Elbe",
                       "description": "Reale Vergleichsdaten: Landeshochwasserzentrum Sachsen, September 2024."})
    pid = project["id"]
    path = f"/api/projects/{pid}/requirements"
    req = next((r for r in call("GET", path) if r["requirementKey"] == "ELBE-WARN-01"), None)
    if req is None:
        req = call("POST", path, {"requirementKey": "ELBE-WARN-01", "title": "Portal für Hochwasserwarnungen", "text": SHORT})
    coords = {"projectId": pid, "requirementId": req["id"], "url": BASE + f"/projects/{pid}/requirements/{req['id']}"}
    for runtime in (False, True):
        save("project", project, runtime)
        save("requirement", req, runtime)
        save("portfolio-start", coords, runtime)
    save("reference", {"input": SHORT, "humanRefinement": PRECISE, "references": REFS,
                       "scope": "Offizieller Prozess und historische Pegeldaten; keine amtliche C3-Zuordnung."})
    print(coords, flush=True)


def snapshot(label, pid, rid, version):
    project = f"/api/projects/{pid}"
    requirement = project + f"/requirements/{rid}"
    request = {"provider": "CUSTOM_OPENAI", "analysisLanguage": "de",
               "maxArchitectureNodes": 25, "requirementVersionId": version,
               "idempotencyKey": KEY + "-" + label + "-" + str(version)}
    roots = os.environ.get("QA_PORTFOLIO_ROOTS", "").split()
    if roots:
        request["model"] = {"scope": {"taxonomyRoots": roots, "mode": "FULL"}}
    save(label + "-admission", request)
    job = call("POST", requirement + "/analyses", request)
    ident = job["id"]
    save(label + "-job", job)
    limit = time.monotonic() + int(os.environ.get("QA_PORTFOLIO_JOB_SECONDS", "720"))
    while job["status"] in ("PENDING", "RUNNING", "QUEUED") and time.monotonic() < limit:
        time.sleep(4)
        job = save(label + "-job", call("GET", project + "/analysis-jobs/" + ident))
    item = next((i for i in job["items"] if i["requirementId"] == rid), {})
    sid = item.get("snapshotId")
    if not sid:
        raise ValueError(f"{label} did not produce a snapshot: job {ident}, {job['status']}, item {item}")
    coords = {"projectId": pid, "requirementId": rid, "versionId": version, "jobId": ident,
              "snapshotId": sid, "url": BASE + f"/projects/{pid}/requirements/{rid}/architecture?snapshotId={sid}"}
    save("portfolio-" + label, coords, True)
    save("portfolio-" + label, coords)
    detail = save(label + "-snapshot", call("GET", project + "/snapshots/" + sid))
    summary = detail["summary"]
    if roots and sorted(roots) != sorted(detail["analysis"]["analysisScope"]["taxonomyRoots"]):
        raise ValueError("Persisted catalogue root selection differs from the explicitly requested scope")
    if (summary["id"], summary["projectId"], summary["requirementId"], summary["requirementVersionId"], summary["jobId"]) != (sid, pid, rid, version, ident):
        raise ValueError("Returned snapshot/version/job identifiers differ from the requested input")
    endpoint = project + "/architecture-workbench/" + sid
    try:
        arch = call("GET", endpoint)
    except ApiProblem as ex:
        view = (detail.get("analysis") or {}).get("architectureView") or {}
        expected = f"Snapshot {sid} contains no persisted architecture view. Re-run the requirement analysis with Architecture View enabled."
        if not (ex.status == 409 and ex.problem.get("type") == "urn:taxonomy:portfolio:conflict"
                and ex.problem.get("detail") == expected and ex.problem.get("instance", "").endswith(endpoint)
                and not view.get("includedElements") and not view.get("includedRelationships")):
            raise
        arch = None
        save(label + "-workbench-unavailable", {"status": 409, "problem": ex.problem, "coordinates": coords})
    else:
        if (arch["projectId"], arch["snapshotId"], arch["requirementId"]) != (pid, sid, rid):
            raise ValueError("Workbench projection does not belong to the captured snapshot")
        save(label + "-architecture", arch)
    print(label, ident, sid, job["status"], flush=True)
    return detail, arch


def answer_questions(proposal, path):
    """Record only direct answers supported by the reference material."""
    results = []
    for question in proposal["currentRevision"].get("questions", [])[:12]:
        if question.get("state") != "OPEN":
            continue
        prompt = str(question.get("wording") or "").lower()
        schema = question.get("answerSchema") or {}
        answer = None
        other = next((name for name, meaning in (schema.get("optionMeanings") or {}).items() if meaning == "OTHER"), None)
        free_text_option = schema.get("kind") in ("MULTIPLE_CHOICE", "SINGLE_CHOICE") and other
        if schema.get("kind") == "TEXT" or free_text_option:
            if any(s in prompt for s in ("zuständig", "verantwort", "akteur", "rolle", "behörd")):
                answer = "Das LHWZ warnt. Die zuständige untere Wasserbehörde ruft Alarmstufen flussabschnittsweise aus."
            elif any(s in prompt for s in ("zielgrupp", "empfänger", "nutzer")):
                answer = "Beteiligte Behörden und die Öffentlichkeit sollen die Warninformation erhalten."
            elif any(s in prompt for s in ("daten", "mess", "pegel", "prognos", "information")):
                answer = "Gemessene Wasserstände und Prognosen je Pegel sind unterscheidbar; Alarmstufenschwellen gelten je Pegel."
        if not answer:
            results.append({"question": question.get("id"), "outcome": "unanswered", "reason": "No directly supported text answer"})
            continue
        body = {"questionId": question["id"], "action": "ANSWER", "values": [other if free_text_option else answer], "rationale": REASON}
        if free_text_option:
            body["otherText"] = answer
        rev = proposal["currentRevision"]["number"]
        try:
            proposal = call("POST", path + "/answers", body, rev)
            results.append({"question": question["id"], "answer": answer, "revision": proposal["currentRevision"]["number"]})
        except ValueError as ex:
            results.append({"question": question["id"], "error": str(ex)})
    save("answers", results)
    return proposal


def reformulate(reqpath, version, sid, preview_only=False):
    data = {"sourceVersionId": version, "snapshotId": sid, "language": "de"}
    path = reqpath + "/reformulations"
    # Some models emit no domain questions. The normal proposal path can still be exercised.
    try:
        proposal = call("POST", path, {**data, "includeAnalysisQuestions": True})
        mode = "snapshot-questionnaire"
    except ValueError as ex:
        save("questionnaire-unavailable", {"error": str(ex)})
        proposal = call("POST", path, data)
        mode = "model-synthesis"
    pid = proposal["id"]
    path += "/" + pid
    save("initial-proposal", proposal)
    save("proposal-origin", {"id": pid, "mode": mode, "sourceVersionId": version, "snapshotId": sid})
    if mode == "snapshot-questionnaire":
        proposal = answer_questions(proposal, path)
        save("answered-proposal", proposal)
        try:
            call("POST", path + "/synthesis-runs", {}, proposal["currentRevision"]["number"])
        except ValueError as ex:
            save("synthesis-admission", {"error": str(ex)})
    deadline = time.monotonic() + int(os.environ.get("QA_PORTFOLIO_REFORMULATION_SECONDS", "180"))
    while True:
        runs = save("synthesis-runs", call("GET", path + "/synthesis-runs"))
        if not runs or all(r.get("status") not in ("RUNNING", "QUEUED", "PENDING", "STARTED") for r in runs) or time.monotonic() > deadline:
            break
        time.sleep(4)
    proposal = save("model-proposal", call("GET", path))
    # The edited copy below is analyst-authored, even when synthesis produced a result.
    rev = proposal["currentRevision"]["number"]
    edited = save("human-reviewed-proposal", call("POST", path + "/revisions", {"text": PRECISE, "rationale": REASON}, rev))
    rev = edited["currentRevision"]["number"]
    preview = save("adoption-preview", call("POST", path + "/adoption-previews", {}, rev))
    content = preview["content"]
    if content.get("blockingReasons") or not content["finalText"].startswith(PRECISE):
        raise ValueError("Adoption preview blocks the review or differs from the independently reviewed text")
    if content["sourceVersionId"] != version or content["analysisSnapshotId"] != sid:
        raise ValueError("Review coordinates mismatch")
    if preview_only:
        return None
    receipt = save("adoption-receipt", call("POST", path + "/adoptions", {
        "commandId": str(uuid.uuid4()), "previewId": content["id"], "previewHash": preview["hash"],
        "confirmed": True, "acknowledgeWarnings": True, "rationale": REASON}, rev))
    if not receipt["textChanged"] or receipt["targetVersionId"] == version:
        raise ValueError("Adoption did not create a new requirement version")
    return receipt["targetVersionId"]


def evaluate(label, detail, arch):
    if arch is None:
        summary = detail["summary"]
        return save(label + "-review", {"snapshotId": summary["id"], "versionId": summary["requirementVersionId"],
                    "jobStatus": summary["status"], "provider": summary["provider"], "modelName": summary.get("modelName"),
                    "nodes": 0, "relations": 0, "sceneNodes": None, "sceneEdges": None,
                    "source": "Empty retained architecture view; workbench projection returned the documented HTTP 409",
                    "elementMappings": len(detail.get("elementMappings") or []),
                    "relationMappings": len(detail.get("relationMappings") or []), "warnings": (detail.get("analysis") or {}).get("warnings")})
    elements = list((arch.get("elements") or {}).values())
    relations = list((arch.get("relations") or {}).values())
    node_ids = {e["nodeCode"] for e in elements}
    source = arch.get("exportProvenance") or {}
    orphan = [r for r in relations if r.get("sourceCode") not in node_ids or r.get("targetCode") not in node_ids]
    # Count declared scene contents separately from the retained metadata.
    visible = arch.get("scene") or {}
    terms = {
        "measurement": ["messwert", "wasserstand", "pegel", "gauge", "water level"],
        "forecast": ["prognos", "vorhersage", "forecast"],
        "public warnings": ["öffentlich", "warnung", "public alert", "public warning"],
        "formal authority": ["untere wasserbehörde", "unteren wasserbehörde", "lower water authorit"],
        "gauge-specific warning levels": ["pegelspezif", "je pegel", "jeweiligen pegel", "gauge-specific"]}
    # Count evidence ONLY in node titles, reasons and relation evidence. Never credit echoed user text.
    probes = []
    reasons = arch.get("nodeReasons") or {}
    for elem in elements:
        code = elem["nodeCode"]
        explanation = reasons.get(code, "")
        if not isinstance(explanation, str):
            explanation = json.dumps(explanation, ensure_ascii=False)
        probes.append((code, " ".join(filter(None, [elem.get("nodeTitle"), elem.get("presenceReason"), explanation]))))
    for rel in relations:
        probes.append((rel["sourceCode"] + " -> " + rel["targetCode"], rel.get("presenceReason") or ""))
    criteria = {name: [{"reference": code, "excerpt": text[:500]} for code, text in probes
                       if any(term in text.casefold() for term in words)][:8] for name, words in terms.items()}
    summary = detail["summary"]
    result = {"snapshotId": arch["snapshotId"], "versionId": summary["requirementVersionId"],
              "jobStatus": summary["status"], "provider": summary.get("provider"), "modelName": summary.get("modelName"),
              "nodes": len(elements), "relations": len(relations), "sceneNodes": len(visible.get("nodes") or []),
              "sceneEdges": len(visible.get("edges") or []), "invalidLinkEndpoints": orphan,
              "provenance": source, "roots": sorted(set(e.get("taxonomyRoot") or "?" for e in elements)),
              "criterionTextHitsForReview": criteria,
              "method": "Text matches identify candidates for human review; neither presence nor absence proves substantive coverage."}
    save(label + "-review", result)
    return result


def analyze():
    coords = load("portfolio-start", True)
    pid, rid = coords["projectId"], coords["requirementId"]
    project = f"/api/projects/{pid}"
    reqpath = project + f"/requirements/{rid}"
    version = load("requirement", True)["currentVersionId"]
    outcomes = {}
    first = None
    try:
        first, arch = snapshot("original", pid, rid, version)
        outcomes["original"] = evaluate("original", first, arch)
    except Exception as ex:
        outcomes["originalError"] = str(ex)
    new_version = None
    if first is not None:
        try:
            new_version = reformulate(reqpath, version, first["summary"]["id"])
            outcomes["refinementSource"] = "analyst-edited proposal and reviewed adoption"
        except Exception as ex:
            outcomes["reformulationError"] = str(ex)
    if new_version is None:
        # Explicit ordinary version update preserves failure of the distinct reformulation path above.
        existing = call("GET", reqpath)
        if (existing.get("currentVersion") or {}).get("text") == PRECISE:
            new_version = existing["currentVersionId"]
        else:
            call("POST", reqpath + "/versions", {"text": PRECISE, "changeReason": REASON})
            existing = call("GET", reqpath)
            if (existing.get("currentVersion") or {}).get("text") != PRECISE:
                raise ValueError("Direct version update did not retain the independently reviewed text")
            new_version = existing["currentVersionId"]
        outcomes["refinementSource"] = "direct human-authored requirement version"
    save("outcomes", outcomes)
    try:
        second, arch = snapshot("sharpened", pid, rid, new_version)
        outcomes["sharpened"] = evaluate("sharpened", second, arch)
        if first is not None:
            a, b = first["summary"]["id"], second["summary"]["id"]
            if a == b:
                raise ValueError("Distinct requirement versions unexpectedly have the same snapshot")
            save("diff", call("GET", project + "/snapshots/diff?" + urlencode({"older": a, "newer": b})))
            previous = call("GET", project + "/snapshots/" + a)
            outcomes["originalSnapshotReplayStable"] = previous == first
    except Exception as ex:
        outcomes["sharpenedError"] = str(ex)
    save("outcomes", outcomes)
    for stage in ("original", "sharpened"):
        item = outcomes.get(stage) or {}
        print(stage, {k: item.get(k) for k in ("snapshotId", "jobStatus", "nodes", "relations")}, flush=True)
    incomplete = [name for name in ("original", "sharpened") if
                  (outcomes.get(name) or {}).get("jobStatus") != "SUCCESS"
                  or not (outcomes.get(name) or {}).get("sceneNodes")
                  or (outcomes.get(name) or {}).get("invalidLinkEndpoints")]
    if incomplete or any(k.endswith("Error") for k in outcomes) or outcomes.get("originalSnapshotReplayStable") is not True:
        raise SystemExit("An analysis, reformulation or immutable replay check was incomplete; see outcomes.json")


def review_original():
    coords = load("portfolio-original", True)
    pid, rid, version, sid = (coords[key] for key in ("projectId", "requirementId", "versionId", "snapshotId"))
    project = f"/api/projects/{pid}"
    reqpath = project + f"/requirements/{rid}"
    detail = call("GET", project + "/snapshots/" + sid)
    summary = detail["summary"]
    if (summary["id"], summary["projectId"], summary["requirementId"], summary["requirementVersionId"]) != (sid, pid, rid, version):
        raise ValueError("Baseline version differs from the requested snapshot")
    current = call("GET", reqpath)["currentVersionId"]
    report = {"snapshotId": sid, "sourceVersionId": version, "currentVersionId": current, "adoptionRequested": False}
    try:
        reformulate(reqpath, version, sid, preview_only=True)
        report["reviewedThrough"] = "adoption-preview"
    except Exception as ex:
        report["error"] = str(ex)
        raise
    finally:
        save("original-reformulation-recovery", report)


if __name__ == "__main__":
    stages = {"init": initialize, "analyze": analyze, "review-original": review_original}
    if len(sys.argv) != 2 or sys.argv[1] not in stages:
        raise SystemExit("usage: portfolio.py {init|analyze|review-original}")
    stages[sys.argv[1]]()
