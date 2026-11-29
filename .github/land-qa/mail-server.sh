#!/usr/bin/env bash
set -euo pipefail
: "${QA_RUNTIME:?Set QA_RUNTIME}"
mkdir -p "$QA_RUNTIME/mail-service"
cd "$QA_RUNTIME/mail-service"
umask 077
if [[ ! -f "$QA_RUNTIME/localhost.p12" ]]; then
    keytool -genkeypair -alias localhost -keyalg EC -dname CN=localhost -ext SAN=dns:localhost,ip:127.0.0.1 \
        -storetype PKCS12 -keystore "$QA_RUNTIME/localhost.p12" -storepass changeit -validity 2
fi
keytool -exportcert -alias localhost -storepass changeit -keystore "$QA_RUNTIME/localhost.p12" \
    -rfc -file "$QA_RUNTIME/localhost.pem"
cat > LocalMail.java <<'JAVA'
import com.icegreen.greenmail.util.DummySSLServerSocketFactory;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;

public class LocalMail {
    public static void main(String[] args) throws Exception {
        System.setProperty(DummySSLServerSocketFactory.GREENMAIL_KEYSTORE_FILE_PROPERTY, args[0]);
        var servers = new GreenMail(new ServerSetup[]{
                new ServerSetup(31993, "127.0.0.1", ServerSetup.PROTOCOL_IMAPS),
                new ServerSetup(31465, "127.0.0.1", ServerSetup.PROTOCOL_SMTPS)});
        servers.setUser("taxonomy@example.test", "test-only");
        servers.setUser("landesstelle@example.test", "test-only");
        servers.start();
        Runtime.getRuntime().addShutdownHook(new Thread(servers::stop));
        new java.util.concurrent.CountDownLatch(1).await();
    }
}
JAVA
cp=$(python3 - <<'PY'
from pathlib import Path
import os
repo = Path(os.environ.get('QA_MAVEN_REPOSITORY', str(Path.home() / '.m2/repository')))
parts = ('com/icegreen/greenmail', 'org/eclipse/angus', 'jakarta/mail', 'jakarta/activation', 'org/slf4j/slf4j-api')
jars = [str(j) for p in parts for j in sorted((repo / p).rglob('*.jar'), reverse=True)
        if not j.name.endswith(('-sources.jar', '-javadoc.jar', '-tests.jar'))]
assert any('/com/icegreen/greenmail/' in jar for jar in jars), 'Maven test dependencies must be resolved first'
print(':'.join(['.', *jars]))
PY
)
javac -cp "$cp" LocalMail.java
nohup java -Xms16m -Xmx96m -XX:ActiveProcessorCount=2 -cp "$cp" LocalMail "$QA_RUNTIME/localhost.p12" \
    >"$QA_RUNTIME/mail-server.log" 2>&1 </dev/null &
echo "$!" >"$QA_RUNTIME/mail-server.pid"
python3 - <<'PY'
import os
import socket
import time
from pathlib import Path
pid = int((Path(os.environ['QA_RUNTIME']) / 'mail-server.pid').read_text())
for _ in range(100):
    os.kill(pid, 0)
    try:
        for port in (31993, 31465):
            with socket.create_connection(('127.0.0.1', port), timeout=1):
                pass
        break
    except OSError:
        time.sleep(.2)
else:
    raise SystemExit('GreenMail did not bind both loopback ports')
PY
