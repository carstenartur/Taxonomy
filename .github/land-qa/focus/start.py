"""Start only the isolated QA application and verify authenticated HTTP readiness."""
import base64
import hashlib
import json
import os
import re
from pathlib import Path
import secrets
import subprocess
import time
from urllib.request import Request, urlopen

runtime = Path(os.environ["QA_RUNTIME"])
evidence = Path(os.environ["QA_EVIDENCE"])
url = "http://127.0.0.1:31881/taxonomy"
password = json.loads((runtime / "connection.json").read_text())["password"] if (runtime / "connection.json").exists() else secrets.token_urlsafe(26)
connection = runtime / "connection.json"
connection.write_text(json.dumps({"url": url, "username": "admin", "password": password}))
connection.chmod(0o600)
jar, = Path(os.environ["QA_PRODUCT"]).glob("taxonomy-app-*.jar")
feature_dir=jar.resolve().parent / "features"
plugin_dir=jar.resolve().parent / "plugins"
artifact_files=[jar,*sorted(feature_dir.glob('*.jar')),*sorted(plugin_dir.glob('*.jar'))]
artifacts=[{'name':str(f.relative_to(jar.parent)),'sha256':hashlib.file_digest(f.open('rb'),'sha256').hexdigest()} for f in artifact_files]
commit=subprocess.run(['git','-C',str(jar.parent),'rev-parse','HEAD'],check=True,text=True,capture_output=True)
(evidence / 'Produktstand.json').write_text(json.dumps({'sourceCommit':commit.stdout.strip() if commit.returncode==0 else None,'artifacts':artifacts,'database':'isolated hsqldb-file','applicationPort':31881,'imapPort':32993,'smtpPort':32465},indent=2))
if len(list(feature_dir.glob("taxonomy-*.jar"))) < 6:
    raise RuntimeError("Maven did not stage the six published startup features")
manifest = json.loads((evidence / 'Pruefgrenzen.json').read_text())
catalogue = Path(__file__).resolve().with_name('C3-Pruefausschnitt-Elbe.xlsx')
env = dict(os.environ, TAXONOMY_CATALOGUE_RESOURCE=catalogue.as_uri(), TAXONOMY_CATALOGUE_OVERLAY_ENABLED='false', PORT="31881", TAXONOMY_ADMIN_PASSWORD=password, LLM_PROVIDER="CUSTOM_OPENAI",
           CUSTOM_LLM_URL=os.environ.get('QA_FOCUS_MODEL_BASE', 'http://127.0.0.1:18544/v1').rstrip('/') + '/chat/completions', CUSTOM_LLM_MODEL="qa-model",
           CUSTOM_LLM_CONTEXT_WINDOW_TOKENS=os.environ.get("QA_CONTEXT", "16384"), CUSTOM_LLM_MAX_OUTPUT_TOKENS=os.environ.get("QA_OUTPUT", "1536"), TAXONOMY_LLM_TIMEOUT_SECONDS="300",
           CUSTOM_LLM_API_KEY="ephemeral-qa", SPRING_PROFILES_ACTIVE="hsqldb-file")
args = ["java", "-Xms64m", os.environ.get("QA_FOCUS_HEAP", "-Xmx560m"), "-XX:ActiveProcessorCount=2", "-XX:MaxDirectMemorySize=224m",
        "-Dloader.path=" + str(feature_dir), "-Djavax.net.ssl.trustStore=" + str(runtime / "localhost.p12"),
        "-Djavax.net.ssl.trustStorePassword=changeit", "-jar", str(jar.resolve()),
        "--taxonomy.plugins.directory=" + str(plugin_dir), "--server.address=127.0.0.1", "--server.servlet.context-path=/taxonomy",
        "--taxonomy.mail.enabled=" + ("true" if os.environ["QA_CHANNEL"]=="mail" else "false"), "--taxonomy.mail.public-base-url=" + url,
        "--taxonomy.mail.allowed-senders[0]=landesstelle@example.test",
        "--taxonomy.mail.imap.host=127.0.0.1", "--taxonomy.mail.imap.port=32993",
        "--taxonomy.mail.imap.username=taxonomy@example.test", "--taxonomy.mail.imap.password=test-only",
        "--taxonomy.mail.imap.poll-interval=PT3S",
        "--taxonomy.mail.smtp.host=127.0.0.1", "--taxonomy.mail.smtp.port=32465",
        "--taxonomy.mail.smtp.username=taxonomy@example.test", "--taxonomy.mail.smtp.password=test-only",
        "--taxonomy.mail.smtp.from=taxonomy@example.test", "--taxonomy.mail.smtp.implicit-tls=true",
        "--taxonomy.mail.queue.directory=" + str(runtime / "mail-queue")]
with (runtime / "app.log").open("wb") as log:
    app = subprocess.Popen(args, cwd=runtime, env=env, stdout=log, stderr=subprocess.STDOUT,
                           start_new_session=True)
(runtime / "app.pid").write_text(str(app.pid))
auth = "Basic " + base64.b64encode(("admin:" + password).encode()).decode()
deadline = time.monotonic() + 360
while time.monotonic() < deadline and app.poll() is None:
    try:
        with urlopen(Request(url + "/api/taxonomy", headers={"Authorization": auth, "Accept":"application/json"}), timeout=18) as response:
            data = json.load(response)
            if isinstance(data, list) and data:
                roots = sorted(r.get('code', '') for r in data)
                def walk(rows):
                    for row in rows:
                        yield row.get('code')
                        yield from walk(row.get('children') or [])
                expected = sorted(manifest['expectedCodes'])
                actual = sorted(walk(data))
                if roots != ['BP','IP','UA'] or actual != expected:
                    raise RuntimeError('Unexpected catalogue returned: ' + str(actual)[:240])
                with urlopen(Request(url + "/api/relations/count", headers={"Authorization": auth, "Accept":"application/json"}), timeout=15) as response:
                    counted = json.load(response)
                if counted.get('count') != 0:
                    raise RuntimeError('Unexpected pre-analysis relation count: ' + str(counted))
                (evidence / 'Beziehungen-vor-Analyse.json').write_text(json.dumps(counted,indent=2))
                (evidence / 'Geladene-Katalogcodes.json').write_text(json.dumps(actual,indent=2))
                (evidence / "application.json").write_text(json.dumps({"release":jar.name, "catalogueRootCount":len(data),
                    "codes":[r.get("code") for r in data], "contextPath":"/taxonomy",
                    "database":"hsqldb-file", "authentication":"admin login checked"}, indent=2))
                print("Authenticated catalogue ready, roots:", len(data), flush=True)
                break
    except (OSError, ValueError):
        pass
    time.sleep(3)
else:
    log = (runtime / "app.log").read_text(errors="replace")
    safe = [line for line in log.splitlines() if any(w in line for w in ("Caused by:", "APPLICATION FAILED", "Failed to", "Exception:"))]
    safe = [line.replace(password, "[redacted]") for line in safe if not any(s in line.lower() for s in ("password", "token", "credential", "authorized"))]
    print("\n".join(safe[-18:])[:4600])
    raise RuntimeError("Authenticated catalogue readiness check failed; local process return code " + str(app.poll()))
