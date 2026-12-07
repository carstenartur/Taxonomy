"""Verify a native capture and print its observed results; uses only Python 3's standard library."""

import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import zipfile


def read(path):
    return json.loads(path.read_bytes())


def sha(data):
    return hashlib.sha256(data).hexdigest()


def canonical_schema(node):
    if isinstance(node, list):
        return [canonical_schema(item) for item in node]
    if not isinstance(node, dict):
        return node
    result = {key: canonical_schema(value) for key, value in node.items()}
    required = result.get("required")
    if isinstance(required, list) and all(isinstance(item, str) for item in required):
        result["required"] = sorted(required)
    return result


def canonical_request(path):
    request = read(path)
    if "response_format" in request:
        request["response_format"] = canonical_schema(request["response_format"])
    return json.dumps(request, ensure_ascii=False, separators=(",", ":"), sort_keys=True).encode()


def exchange(spool, name):
    request = spool / "requests" / name
    response = spool / "responses" / name
    receipt = read(spool / "receipts" / name)
    assert receipt["requestId"] == request.stem and receipt["outcome"] == "delivered"
    assert sha(request.read_bytes()) == receipt["requestSha256"]
    assert sha(response.read_bytes()) == receipt["responseSha256"]
    return request, read(response), receipt


def checked_calls(capture, original):
    spool = capture / "spool"
    mappings = [json.loads(s) for s in (capture / "matches.jsonl").read_text().splitlines()]
    matched = {pair["request"]: pair for pair in mappings}
    assert len(matched) == len(mappings) == len({pair["originalRequest"] for pair in mappings})
    calls = []
    files = {path.name for path in (spool / "requests").glob("*.json")}
    assert files == {path.name for path in (spool / "receipts").glob("*.json")}
    assert files == {path.name for path in (spool / "responses").glob("*.json")}
    assert set(matched) <= files
    for name in sorted(files):
        req, reply, receipt = exchange(spool, name)
        mode = "fresh"
        if name in matched:
            prior, answer, old = exchange(original / "spool", matched[name]["originalRequest"])
            assert old["freshForRequestId"] == prior.stem
            assert answer["content"] == reply["content"]
            normalized = canonical_request(req)
            assert normalized == canonical_request(prior)
            assert sha(normalized) == matched[name]["semanticRequestSha256"]
            assert receipt["responder"] == "exact-request-recorded-replay"
            assert "freshForRequestId" not in receipt
            mode = "replay"
        else:
            assert receipt["freshForRequestId"] == req.stem
            assert receipt["responder"] == reply["responder"] != "exact-request-recorded-replay"
        calls.append({"mode": mode, "responder": receipt["responder"],
                      "schema":read(req)["response_format"]["json_schema"]["name"]})
    return calls


def checked_exports(directory, snapshot_id):
    files = {path.name: sha(path.read_bytes()) for path in sorted(directory.iterdir())}
    for name in ("architecture.archimate.zip", "architecture.visio.zip"):
        with zipfile.ZipFile(directory / name) as archive:
            assert archive.testzip() is None
            manifest = json.loads(archive.read("manifest.json"))
            if name.endswith("archimate.zip"):
                entry, checksum = "model.archimate.xml", manifest["xmlSha256"]
            else:
                entry, checksum = "diagram.vsdx", manifest["artifact"]["sha256"]
            assert sha(archive.read(entry)) == checksum
            source = manifest.get("provenance") or manifest["handoff"]["authority"]
            assert source["taxonomy.snapshotId"]["value"] == snapshot_id
    assert len(files) == 12
    return files


def result(capture, original, source):
    calls = checked_calls(capture, original)
    report_dir = capture / "PROC-001" / "V1"
    series = []
    for path in sorted(report_dir.glob("[0-9]*/snapshot.json"), key=lambda p: int(p.parent.name)):
        snapshot = read(path)
        analysis = snapshot["analysis"]
        evidence = analysis["requirementEvidence"]
        summary = snapshot["summary"]
        steps = evidence["workflowSteps"]
        assert evidence["sourceSha256"] == sha(source.read_bytes())
        assert summary["provider"] == "CUSTOM_OPENAI" and summary["modelName"] == "assistant-path-review"
        for step in steps:
            span = step["source"]
            assert source.read_text()[span["start"]:span["end"]] == span["exactText"]
        series.append({"id": summary["id"], "status": summary["status"], "sha256": sha(path.read_bytes()),
                       "relationCalls": read(path.parent / "observation.json")["relationCalls"],
                       "catalogueEdges": analysis["architectureView"]["totalRelationships"],
                       "workflowSteps": steps})
    assert len(series) > 0
    report = read(report_dir / "exports" / "report.json")
    assert evidence == report["requirementEvidence"] == report["architecture"]["requirementEvidence"]
    assert series[-1]["id"] == report["architecture"]["evidence"]["snapshotId"]
    return {"calls": len(calls), "responseTypes": dict(Counter(c["mode"] for c in calls)),
            "schemas": dict(Counter(c["schema"] for c in calls)),
            "freshResponders": dict(Counter(c["responder"] for c in calls if c["mode"] == "fresh")),
            "snapshots": series, "exports": checked_exports(report_dir / "exports", series[-1]["id"])}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", type=Path)
    parser.add_argument("original", type=Path, help="The original native-evidence.tar.xz capture after extraction")
    parser.add_argument("source", type=Path)
    args = parser.parse_args()
    print(json.dumps(result(args.capture, args.original, args.source), ensure_ascii=False, indent=2))
