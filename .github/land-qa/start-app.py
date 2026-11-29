"""Start only the isolated QA application and verify authenticated HTTP readiness."""
import base64
import json
import os
from pathlib import Path
import secrets
import subprocess
import time
from urllib.request import Request, urlopen

runtime = Path(os.environ["QA_RUNTIME"])
evidence = Path(os.environ["QA_EVIDENCE"])
url = "http://127.0.0.1:31880/taxonomy"
password = secrets.token_urlsafe(26)
print("::add-mask::" + password, flush=True)
connection = runtime / "connection.json"
connection.write_text(json.dumps({"url": url, "username": "admin", "password": password}))
connection.chmod(0o600)
jar, = Path("taxonomy-app/target").glob("taxonomy-app-*.jar")
feature_dir=jar.resolve().parent / "features"
plugin_dir=jar.resolve().parent / "plugins"
if len(list(feature_dir.glob("taxonomy-*.jar"))) < 6:
    raise RuntimeError("Maven did not stage the six published startup features")
env = dict(os.environ, PORT="31880", TAXONOMY_ADMIN_PASSWORD=password, LLM_PROVIDER="CUSTOM_OPENAI",
           CUSTOM_LLM_URL="http://127.0.0.1:18544/v1/chat/completions", CUSTOM_LLM_MODEL="qa-model",
           CUSTOM_LLM_CONTEXT_WINDOW_TOKENS="16384", CUSTOM_LLM_MAX_OUTPUT_TOKENS="4096",
           CUSTOM_LLM_API_KEY="ephemeral-qa", SPRING_PROFILES_ACTIVE="hsqldb-file")
args = ["java", "-Xmx1500m", "-XX:ActiveProcessorCount=3",
        "-Dloader.path=" + str(feature_dir), "-Djavax.net.ssl.trustStore=" + str(runtime / "localhost.p12"),
        "-Djavax.net.ssl.trustStorePassword=changeit", "-jar", str(jar.resolve()),
        "--taxonomy.plugins.directory=" + str(plugin_dir), "--server.address=127.0.0.1", "--server.servlet.context-path=/taxonomy",
        "--taxonomy.mail.enabled=" + os.environ.get("QA_APP_MAIL_ENABLED", "true"), "--taxonomy.mail.public-base-url=" + url,
        "--taxonomy.mail.allowed-senders[0]=landesstelle@example.test",
        "--taxonomy.mail.imap.host=127.0.0.1", "--taxonomy.mail.imap.port=31993",
        "--taxonomy.mail.imap.username=taxonomy@example.test", "--taxonomy.mail.imap.password=test-only",
        "--taxonomy.mail.imap.poll-interval=PT3S",
        "--taxonomy.mail.smtp.host=127.0.0.1", "--taxonomy.mail.smtp.port=31465",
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
