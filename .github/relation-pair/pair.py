"""Replay exactly two prepared OpenAI requests on the same healthy native model."""
import hashlib
import http.client
import json
import os
import shutil
import time
from pathlib import Path

source = Path(__file__).resolve().parent
output = Path(os.environ["QA_EVIDENCE"])
manifest = json.loads((source / "inputs.json").read_bytes())
cases = ("BP-1017", "UA-1604")
assert set(manifest["cases"]) == set(cases)
prepared = {}
for case in cases:
    body = (source / (case + ".json")).read_bytes()
    assert hashlib.sha256(body).hexdigest() == manifest["cases"][case]["payloadSha256"]
    request = json.loads(body)
    assert request["model"] == "qa-model" and request["temperature"] == 0
    assert request["max_tokens"] == 2800 and isinstance(request["messages"], list)
    assert not request.get("stream", False)
    prepared[case] = body

shutil.copyfile(source / "inputs.json", output / "inputs.json")
success = []
for case in cases:
    destination = output / case
    destination.mkdir(exist_ok=False)
    body = prepared[case]
    (destination / "request.json").write_bytes(body)
    started = time.monotonic()
    meta = {"model": "qa-model", "method": "POST", "attempts": 1}
    connection = http.client.HTTPConnection("127.0.0.1", 18544, timeout=1000)
    try:
        connection.request("POST", "/v1/chat/completions", body=body, headers={"Content-Type": "application/json"})
        response = connection.getresponse()
        meta["httpStatus"] = response.status
        data = response.read()
        (destination / "response.json").write_bytes(data)
        meta["responseSha256"] = hashlib.sha256(data).hexdigest()
        parsed = json.loads(data)
        meta["modelReturned"] = parsed.get("model")
        meta["systemFingerprint"] = parsed.get("system_fingerprint")
        meta["usage"] = parsed.get("usage")
        meta["finish"] = [item.get("finish_reason") for item in parsed.get("choices", [])]
        success.append(response.status == 200 and bool(meta["usage"]) and parsed.get("model") == "qa-model")
    except Exception as error:
        meta["exception"] = type(error).__name__ + ": " + str(error)
        success.append(False)
    finally:
        connection.close()
        meta["elapsedSeconds"] = round(time.monotonic() - started, 2)
        (destination / "transport.json").write_text(json.dumps(meta, indent=2) + "\n", encoding="utf-8")
        print(case, meta)
if not all(success):
    raise SystemExit("At least one of the two calls did not produce a native HTTP 200 completion.")
