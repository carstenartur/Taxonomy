# Datenbank-Einrichtungshandbuch

Diese Anleitung erläutert, wie Sie den Taxonomy Architecture Analyzer mit verschiedenen Datenbank-Backends betreiben können. Standardmäßig verwendet die Anwendung eine eingebettete **HSQLDB**-Datenbank, die keine Einrichtung erfordert. Für den produktiven Betrieb mit externer Datenbank ist PostgreSQL mit den freigegebenen Flyway-Migrationen von JGit Core und Taxonomy vorgesehen. SQL Server und Oracle sind Kompatibilitäts-/Evaluierungsprofile; ihre vollständigen Migrations-, Upgrade- und Restore-Verträge sind nicht für Produktion abgenommen. JDBC-Treiber und Hibernate-Dialekt allein reichen nicht aus.

---

## Inhaltsverzeichnis

- [Übersicht](#übersicht)
- [Optionaler Datenbankassistent](#optionaler-datenbankassistent)
- [Daten und Einstellungen über Neustarts hinweg behalten](#persistent-installation)
- [Leeres SQL-Server- oder Oracle-Schema initialisieren](#schema-initialization)
- [PostgreSQL-Pod in Rancher oder Kubernetes](#postgresql-pod-in-rancher-oder-kubernetes)
- [HSQLDB (Standard)](#hsqldb-standard)
- [PostgreSQL](#postgresql)
- [Microsoft SQL Server (MSSQL)](#microsoft-sql-server-mssql)
- [Oracle Database](#oracle-database)
- [Neue Datenbank hinzufügen](#neue-datenbank-hinzufügen)
- [Gemeinsame Konfiguration](#gemeinsame-konfiguration)
- [Wechsel von HSQLDB zu PostgreSQL](#wechsel-von-hsqldb-zu-postgresql)
- [Weiterführende Dokumentation](#weiterführende-dokumentation)

---

## Übersicht

Die Anwendung stellt Datenbank-Backends über **Spring Profiles** bereit. Jedes Datenbankprofil konfiguriert den JDBC-Treiber, den Dialekt, den Verbindungspool sowie datenbankspezifische Spaltentyp-Zuordnungen. Die Unterstützung für Betrieb und Migration unterscheidet sich:

| Profil | Datenbank | Aktivierung | Docker-Compose-Datei | Unterstützungsgrenze |
|---|---|---|---|---|
| `hsqldb` *(Standard)* | HSQLDB (In-Process) | Keine Konfiguration erforderlich | — | In-Memory für Entwicklung/Tests; dateibasierter kontrollierter Basisbetrieb |
| `postgres` | PostgreSQL 14+ | `SPRING_PROFILES_ACTIVE=postgres` | `docker-compose-postgres.yml` | Dauerhafte externe Datenbank mit freigegebenen Migrationen |
| `mssql` | SQL Server 2019+ | `SPRING_PROFILES_ACTIVE=mssql` | `docker-compose-mssql.yml` | Kompatibilität/Evaluierung; kein vollständig abgenommener Migrationspfad |
| `oracle` | Oracle 19c+ / 23c Free | `SPRING_PROFILES_ACTIVE=oracle` | `docker-compose-oracle.yml` | Kompatibilität/Evaluierung; kein vollständig abgenommener Migrationspfad |

Alle Datenbankprofile verwenden dasselbe Entity-Modell. Die Hibernate-Annotationen `@Nationalized` und `@Lob` gewährleisten korrekte Unicode- und Langtext-Verarbeitung über alle Datenbanken hinweg.

---

## Optionaler Datenbankassistent

Beim ersten geeigneten Administratorbesuch mit eingebetteter HSQLDB bietet der
Begrüßungsdialog die Datenbankeinrichtung an. Sie können ihn schließen, Escape
drücken oder mit der aktuellen Datenbank fortfahren. Dabei bleiben aktive
Konfiguration und Anwendungsdaten erhalten. `PreferencesService` speichert die
Entscheidung serverseitig als `setup.database.dismissed` für die Installation;
sie gilt auch in einer neuen Browsersitzung. Bei In-Memory-HSQLDB gilt sie nur,
solange diese Datenbank besteht. Ein Zurücksetzen oder Neuerstellen der Daten
entfernt auch die gespeicherte Entscheidung. Administratoren können den
Assistenten unter **Werkzeuge > Datenbank einrichten** erneut öffnen.

**Voraussetzung für Host/Service:** Der gewählte Endpunkt muss zu einer logisch
zusammengehörigen, beschreibbaren Datenbank führen. Verteilen Sie Verbindungen
nicht auf unabhängig initialisierte Datenbanken hinter demselben Service. Verwenden
Sie bei Hochverfügbarkeit den vorgesehenen schreibfähigen Primary-Endpunkt oder
beschreibbaren Oracle-PDB-Service des Datenbank-Operators. Der Assistent prüft
logische Namen, Zugangsdaten und Berechtigungen; Replikation und Datenbanktopologie
prüft er nicht.

1. Wählen Sie **PostgreSQL**, **SQL Server** oder **Oracle** und eine vorhandene Verbindung oder das optionale Anlegen. Server und erreichbarer Service müssen bereits vorhanden sein. PostgreSQL legt Datenbank und eingeschränkten Benutzer an, SQL Server eine Datenbank mit Login und zugeordnetem Datenbankbenutzer. Oracle erstellt einen lokalen Anwendungsbenutzer samt Schema in einer **vorhandenen PDB**; Server und PDB legt der Assistent nicht an. Das Anlegen für PostgreSQL benötigt Version 15 oder neuer.
2. Geben Sie den **vom Taxonomy-Pod erreichbaren Host**, Port, Anwendungsdatenbank und Anwendungsbenutzer ein. Stellen Sie TLS passend zum Server ein. Geprüftes TLS benötigt Serverunterstützung, ein zum Hostnamen passendes Zertifikat und eine vertrauenswürdige CA im Taxonomy-Pod. Der optionale CA-Pfad bezeichnet eine eingebundene Serverdatei, etwa `/etc/taxonomy-db-ca/ca.crt`. Die TLS-Auswahl schaltet TLS in PostgreSQL nicht ein. Bei ausdrücklich gewählter unverschlüsselter Verbindung zeigt der Assistent einen Hinweis; ein automatisches Zurückfallen von TLS findet nicht statt.
3. Bei einer **vorhandenen Datenbank** wählen Sie **Verbindung testen**. Das Hauptergebnis zeigt Erfolg, einen diagnostizierten Fehler oder eine unbekannte Fehlerursache. Ein Erfolg bestätigt die Anmeldung über eine separate Verbindung mit den eingegebenen Einstellungen; Schemamigration und Inbetriebnahme folgen separat. Sie können Eingaben ändern und erneut testen. Hinweise zum Prüfumfang sind aufklappbar.
4. Zum **Anlegen** geben Sie einen getrennten Administratorzugang und ein Anwendungspasswort ein. Wählen Sie **Server und geplante Einrichtung prüfen**, kontrollieren Sie Namen und Aktionen und bestätigen Sie das Anlegen ausdrücklich. Oracle benötigt zusätzlich einen vorhandenen Anwendungstablespace und ein begrenztes Kontingent. Die Vorprüfung legt nichts an. Bei Änderungen zwischen Prüfung und Bestätigung ist eine neue Prüfung erforderlich. Der Abschluss prüft die Anwendungsanmeldung und datenbankspezifische Eigentums-/Zugriffsrechte; er bestätigt nicht das Vorhandensein aller Taxonomy-Tabellen.
5. Wählen Sie **Deployment-Konfiguration prüfen**. Beachten Sie zuerst [Daten und Einstellungen behalten](#persistent-installation); ein neues Ziel enthält Ihre bisherige Installation nicht. Hinterlegen Sie das Anwendungspasswort im Rancher-Secret und prüfen Sie bei SQL Server/Oracle die [Schema-Initialisierung](#schema-initialization), bevor Sie die Konfiguration übernehmen und neu starten. Downloads enthalten keines der Passwörter. Das Deployment aktiviert die neue Verbindung; bei PostgreSQL initialisieren die freigegebenen Startmigrationen das frische Schema.

### Ausgangspunkt: offizielles PostgreSQL-Image

Bei einem frischen, leeren Datenverzeichnis legt das offizielle Image `postgres:18` mit ausschließlich **`POSTGRES_PASSWORD`** den Administrator **`postgres`** und die Datenbank **`postgres`** an. Verwenden Sie diese Angaben im Administratorabschnitt und wählen Sie im Anwendungsabschnitt einen eigenen Benutzer wie **`taxonomy_app`** mit der Datenbank **`taxonomy`**. Diese Anwendungsnamen sind Vorschläge, bis das ausdrücklich bestätigte Anlegen erfolgreich war. `POSTGRES_USER=taxonomy_app` erzeugt einen Superuser und entspricht nicht dem Anlegen eines eingeschränkten Anwendungsbenutzers. Initialisierungsvariablen erzeugen auf einem bestehenden Volume keine Konten erneut. Siehe [offizielle Image-Dokumentation](https://hub.docker.com/_/postgres).

Der optionale Anlegeweg erstellt eine eingeschränkte LOGIN-Rolle und eine eigene Datenbank mit dieser Rolle als Eigentümer. Für einen neuen Benutzer wird ein PostgreSQL-Serveradministrator benötigt. Ein Nicht-Superuser kann einen geprüften, bestehenden eingeschränkten Anwendungsbenutzer verwenden, wenn er die nötigen Rechte zum Anlegen der Datenbank und zum Wechsel in die Eigentümerrolle besitzt. Administratorzugangsdaten werden niemals als Anwendungszugang übernommen. Das Anwendungspasswort wird mit [pgJDBC PasswordUtil](https://jdbc.postgresql.org/documentation/publicapi/org/postgresql/util/PasswordUtil.html) vor der Verwendung im Anlege-SQL in einen SCRAM-Verifier umgewandelt.

Sind Ressourcen zwischen Prüfung und Bestätigung hinzugekommen oder weggefallen, ändert der Assistent nichts und verlangt eine erneute Prüfung und Bestätigung.

Vorhandene Ressourcen werden nach Prüfung der Benutzerrechte und Rollenmitgliedschaften, des eingegebenen Anwendungszugangs und des Datenbankeigentums weiterverwendet. Der Assistent ändert keine vorhandenen Passwörter oder Eigentümer und löscht keine Ressourcen. Eine erfolgreiche Anmeldung folgt den Authentifizierungsregeln des Servers; bei administrativ eingestellter `trust`-Authentifizierung bestätigt sie nicht die Richtigkeit des eingegebenen Passworts.

### Voraussetzungen zum Anlegen für SQL Server und Oracle

Für **SQL Server ab 2019** SQL-Authentifizierung und einen vorübergehend verwendeten
Einrichtungsadministrator mit `sysadmin` über die Verwaltungsdatenbank `master`
nutzen. Dieser Weg richtet SQL-Server-Instanzen ein, keine Azure-SQL-Provisionierung.
Er erstellt SQL-Login und Datenbank; das Login besitzt die neue Datenbank und
verbindet sich dort als Datenbankbenutzer `dbo`. Ein zusätzliches `CREATE USER`
oder serverweite Administratorrechte für die Anwendung gehören nicht dazu.
Wiederverwendung benötigt ein passendes aktives SQL-Login ohne zusätzliche
Serverrollen/-rechte sowie dessen bestehende, beschreibbare Online-Datenbank
mit ausgeschaltetem `TRUSTWORTHY` und `DB_CHAINING`. Vorhandene Eigentümer und
Passwörter bleiben erhalten.

Für **Oracle ab 19** den vorhandenen, beschreibbaren **PDB-Service**, etwa `FREEPDB1`,
verwenden. Als Einrichtungsadministrator `SYSTEM` oder ein Konto mit aktiver
`DBA`-Rolle und Zugriff auf `SYS.DBMS_LOCK` nutzen. Fehlende Rechte werden gemeldet
und nicht automatisch erteilt. Einen vorhandenen permanenten Online-Anwendungs-
tablespace wählen, normalerweise `USERS`, sowie ein endliches Kontingent in MiB
(Standard **100 MiB**, Bereich **1–1048576 MiB**). Der Assistent legt einen lokalen
Anwendungsbenutzer samt Schema mit `CREATE SESSION`, `CREATE TABLE` und
`CREATE SEQUENCE` an. Root-/Seed-Container sowie Systemkonten und -speicher sind
ausgeschlossen. Wiederverwendung setzt ein passendes offenes lokales Passwortkonto
ohne zusätzliche Rollen/Systemrechte, denselben Tablespace und genau das gewählte
endliche Kontingent voraus. Konten werden nicht repariert und Rechte/Kontingente
nicht nachträglich geändert. Durch ein Image erzeugte `APP_USER`-Konten können
andere Rechte haben und erfüllen diese Wiederverwendungsprüfung nicht automatisch.

Beide Wege trennen [Ressourcenvorbereitung und Initialisierung der Anwendungstabellen](#schema-initialization).
Administratorpasswörter gehören nicht ins Anwendungsdeployment. Nach einem
teilweisen oder ungewissen Ergebnis muss vor einem weiteren ausdrücklich
bestätigten Anlegeversuch erneut geprüft werden; automatische Bereinigung oder
Wiederholung von Schreibzugriffen erfolgt nicht.

| Hauptergebnis | Bedeutung und nächster Schritt |
|---|---|
| Verbindung erfolgreich | Taxonomy konnte sich mit den eingegebenen Verbindungseinstellungen anmelden. Prüfen und übernehmen Sie die Deployment-Konfiguration. |
| Verbindung fehlgeschlagen | Folgen Sie der Diagnose zu DNS, abgelehnter Verbindung, TLS, Anmeldung, fehlender Datenbank, Berechtigungen oder Zeitlimit und testen Sie erneut. |
| Angaben geprüft — Plan kontrollieren | Es wurde noch nichts angelegt. Prüfen Sie pro Ressource das Anlegen oder Weiterverwenden und bestätigen Sie ausdrücklich. |
| Datenbankzugang vorbereitet | Anwendungsverbindung und datenbankspezifische Konto-/Datenbankrechte wurden geprüft. Prüfen Sie Schema-Initialisierung und Datenerhalt vor dem Übernehmen der Konfiguration. |
| Einrichtung teilweise abgeschlossen | Das Ergebnis nennt bereits angelegte Ressourcen. Prüfen Sie den aktuellen Zustand vor dem Fortfahren; es gibt keine automatische Bereinigung. |
| Ergebnis der Einrichtung ist ungewiss | Antwort oder Datenbankvorgang wurden unterbrochen. Ressourcen können bereits vorhanden sein. Prüfen Sie den Zustand vor einem weiteren Anlegeversuch. |

Bei PostgreSQL kann `CREATE DATABASE` mit dem Anlegen der Rolle keine gemeinsame Transaktion bilden. Teilweise oder ungewisse Ergebnisse sind deshalb relevante Zustände; der Assistent behauptet keinen vollständigen Rollback. Während des Anlegens sperrt er Eingaben und Navigation und wiederholt Schreibzugriffe nicht automatisch. Eine spätere Inspektion liest den Serverzustand neu und kann passende Ressourcen weiterverwenden. Siehe [CREATE DATABASE](https://www.postgresql.org/docs/18/sql-createdatabase.html).

Beim Schließen und erneuten Öffnen innerhalb derselben Seite bleiben nicht geheime Eingaben und die TLS-Auswahl erhalten. Beide Passwörter werden gelöscht; das Administratorpasswort außerdem nach erfolgreicher Vorbereitung. Ein Neuladen der Seite beginnt mit einem frischen Formular. Der Konfigurationsexport behält andere aktive beziehungsweise Standardprofile bei, ersetzt das bisherige Datenbankprofil und ergänzt bei Helm `kubernetes`. Ein bereits aktives `production` bleibt erhalten; es wird nicht automatisch ergänzt.

Meldet der Konfigurationsexport einen **Konflikt bei den Schema-Einstellungen**,
prüfen Sie vorhandene Werte für `spring.jpa.properties.hibernate.hbm2ddl.auto`,
`spring.jpa.properties.jakarta.persistence.schema-generation.database.action`
und die ältere Einstellung `spring.jpa.properties.javax.persistence.schema-generation.database.action`.
Prüfen Sie außerdem `spring.jpa.hibernate.ddl-auto` in `SPRING_APPLICATION_JSON`,
JVM-Systemeigenschaften oder Startargumenten: Diese Quellen können Vorrang vor
den erzeugten Umgebungsvariablen haben. Entfernen Sie die widersprüchlichen
Überschreibungen im Deployment oder setzen Sie sie auf `validate`. Wiederholen
Sie den Export, sobald die korrigierte Konfiguration wirksam ist. Der normale
HSQLDB-Standardwert in einer Application-Properties-Datei verhindert den Export
nicht. Der Verbindungstest bleibt auch bei einem Konflikt möglich. Die Prüfung
erfasst die aktuelle Serverkonfiguration; kontrollieren Sie vor dem Neustart auch
später ergänzte Einstellungen des Zieldeployments.

Der Betreiber übernimmt die Konfiguration und startet beziehungsweise deployt
Taxonomy anschließend bewusst neu. Der Assistent wechselt keine laufende
Datenquelle, erstellt keine Pods oder Taxonomy-Tabellen und startet die Anwendung nicht
neu. Er **überträgt keine vorhandenen HSQLDB-Daten**. Bewahren Sie die
Quelldatenbank und eine geprüfte Sicherung auf, wenn deren Datensätze erhalten
bleiben müssen; siehe [Wechsel von HSQLDB zu PostgreSQL](#wechsel-von-hsqldb-zu-postgresql).

TLS-Referenzen: [pgJDBC](https://jdbc.postgresql.org/documentation/ssl/),
[Microsoft JDBC](https://learn.microsoft.com/en-us/sql/connect/jdbc/connecting-with-ssl-encryption)
und [Oracle JDBC](https://docs.oracle.com/en/database/oracle/oracle-database/23/jjdbc/client-side-security.html).

<a id="persistent-installation"></a>
## Daten und Einstellungen über Neustarts hinweg behalten

**Prüfen Sie den aktuellen Speicher vor dem ersten Neustart oder Ändern eines
Mounts.** Anwendungseinstellungen werden in der aktiven Datenbank gespeichert.
Ein eingebundenes Volume, ein erfolgreicher Verbindungstest oder eine neu angelegte
leere Datenbank übertragen keine vorhandene Installation. Insbesondere verliert
`jdbc:hsqldb:mem:...` seine Inhalte beim Ende des Anwendungsprozesses, auch wenn
`/app/data` auf einem PVC liegt.

### Wo der Zustand gespeichert ist

| Zustand | Zu erhaltender Speicher |
|---|---|
| Gespeicherte Arbeit, Benutzer/Rollen, serverseitige Einstellungen und deren Historie | Die aktive Datenbank. Einstellungen liegen im dort gespeicherten Git-Repository `taxonomy-preferences`; auch Git-Objekte, Refs und Reflogs sind datenbankgestützt. Es gibt keinen separaten Speicher `/app/data/git`. |
| Dateibasierte HSQLDB | Alle Dateien `/app/data/taxonomydb*` auf dem Taxonomy-PVC, sofern die JDBC-URL diesen Pfad verwendet. |
| Externe PostgreSQL-, SQL-Server- oder Oracle-Datenbank | Eigener dauerhafter Speicher des Datenbankservers und datenbankeigene Sicherungen. Das Taxonomy-PVC enthält diese Datenbank nicht. |
| Aufbewahrte Quelldateien und dateibasierte Suchindizes | Die konfigurierten Pfade, normalerweise `/app/data/source-content` und `/app/data/lucene-index`. Separat eingebundene Pfade ebenfalls sichern. Ein fehlender Index wird beim Start nicht in jedem Fall vollständig neu aufgebaut. |
| Deployment-Konfiguration, Verbindungspasswörter und Vertrauensmaterial | Aufbewahrte Helm-Values/Manifeste, Secrets und ConfigMaps. Zugangsdaten gehören in Secrets; öffentliche CA-Zertifikate können in ConfigMaps liegen. Externe Identitätsanbieter separat sichern. |

Mitgelieferte ONNX-Modelle sind unveränderlicher Image-Inhalt unter
`/opt/taxonomy/models`. Eigene Modell-Mounts, ein externer Artemis-Broker und optionale
Backup-Auftragsverzeichnisse haben eigene Speicheranforderungen. Browsereinstellungen,
ungespeicherte Browseränderungen, Sitzungen und Prozess-Caches werden durch ein
Datenbankvolume nicht dauerhaft. Siehe [Betrieb und Sicherung](OPERATIONS_GUIDE.md).

### Den passenden Ausgangsfall wählen

| Bisherige Installation | Vor der Änderung |
|---|---|
| Verwerfbarer In-Memory-Test | Bewusst entscheiden, dass die bisherigen Inhalte entfallen dürfen. Neues dauerhaftes Ziel vorbereiten, dann konfigurieren und starten. |
| In-Memory-Installation mit wichtigen Daten oder Einstellungen | Den laufenden Prozess erhalten. Einstellungen und Deployment-Konfiguration festhalten und vor dem Neustart einen geprüften Übertragungs-/Wiederherstellungsweg herstellen. Das Projekt liefert keinen automatischen Export einer laufenden In-Memory-Installation und keine vollständige Übertragung zwischen Datenbanktypen. Manuell notierte Einstellungen sind keine vollständige Sicherung. |
| Vorhandene dateibasierte oder externe Datenbank | Konsistente Sicherung und isolierte Wiederherstellung prüfen. Den bisherigen dauerhaften Speicher weiterverwenden oder vor dem Verbindungswechsel in ein getrenntes dauerhaftes Ziel wiederherstellen. |

Ein leeres PVC über einem befüllten Containerverzeichnis kopiert dessen bisherige
Dateien nicht. Verwendet eine externe Datenbank bisher flüchtigen Speicher, zuerst
bei noch verfügbarem Ursprung eine konsistente datenbankeigene Sicherung erstellen,
im dauerhaften Ziel wiederherstellen und vor dem Umschalten prüfen. Bei dateibasierter
HSQLDB müssen vor einer Dateisystemsicherung **alle Schreiber** gestoppt sein;
verwenden Sie das geprüfte Verfahren zur
[kalten Wiederherstellung derselben Version](CONTAINER_IMAGE.md#5-persistenz-und-backup).
Es stellt keine bereits beendete In-Memory-Datenbank wieder her. Portabler
`.taxbackup`-Import und automatischer Wechsel von HSQLDB auf einen anderen
Datenbanktyp sind keine freigegebenen Wiederherstellungswege.

### In Rancher prüfen und vorhandene Chart-Values nutzen

Öffnen Sie im gewählten Rancher-Cluster und Namespace beim Workload die **Volumes**
und Umgebungs-/Secret-Referenzen sowie unter Speicher die **PersistentVolumeClaims**.
Die Menübezeichnungen hängen von der Rancher-Version ab. Prüfen Sie den tatsächlich
eingebundenen Pfad und Claim: Ein vorhandenes PVC beweist weder seine Verwendung
durch den Pod noch, dass die Datenbank dorthin schreibt. Prüfen Sie bei Bedarf das
Workload-YAML.

1. Tatsächlichen JDBC-Modus und Datenbank, Image/Version, Mountpfad und gebundenen
   Claim feststellen. StorageClass, Kapazität, Schreibrechte und Reclaim-Policy des
   PV prüfen. Ein Dateipfad allein bestätigt keinen dauerhaften Speicher.
2. Helm-Values/Manifeste, Secret-Referenzen und geschützte Zugangsdaten außerhalb
   des Pods sichern. **Vor** Mountänderungen oder dem Neustart einer flüchtigen
   Installation einen Wiederherstellungspunkt festhalten. Ein Kubernetes-Secret
   erhält Deployment-Zugangsdaten und ersetzt keine Anwendungsdatensicherung.
3. Für eingebettete Datei-HSQLDB eine Anwendungsinstanz, `Recreate`, eine Datei-URL
   unter `/app/data` und ein dort eingebundenes PVC nutzen. Für eine externe
   Datenbank ein eigenes Daten-PVC oder verwalteten Speicher konfigurieren;
   zusätzlich die tatsächlich genutzten lokalen Taxonomy-Quell-/Indexdateien erhalten.
4. Nach geprüftem Umschalten Anmeldung, eine zuvor gespeicherte Einstellung,
   Workspaces, Historie und typische Suchanfragen testen. Danach einen kontrollierten
   Anwendungsneustart durchführen und erneut prüfen. Datenbankwiederherstellung
   gesondert testen; kein PVC als Persistenztest löschen.

Das vorhandene Chart erhält Anwendungsdateien mit diesem Values-Ausschnitt:

```yaml
replicaCount: 1
upgrade:
  strategy: Recreate
persistence:
  enabled: true
  accessModes: [ReadWriteOnce]
  size: 10Gi
  storageClass: "" # Vorhandene Klasse wählen oder bewusst den Cluster-Standard nutzen.
```

Damit erstellt das Chart sein PVC für `/app/data`. Die Datenquelle wird dadurch
nicht geändert und eine externe Datenbank nicht gesichert. Für einen **frischen
dateibasierten HSQLDB-Basisbetrieb** `database.type=existing`,
`config.SPRING_PROFILES_ACTIVE=production,hsqldb,kubernetes` und
`config.TAXONOMY_DDL_AUTO=update` verwenden; `TAXONOMY_INIT_RELOAD_EXISTING=false`
beibehalten. Im referenzierten Secret `SPRING_DATASOURCE_URL` auf
`jdbc:hsqldb:file:/app/data/taxonomydb;hsqldb.default_table_type=cached;hsqldb.write_delay_millis=0;shutdown=true`
setzen und den vorgesehenen HSQLDB-Benutzer samt Passwort sowie die benötigten
Anmelde-Secret-Schlüssel hinterlegen. Bei `TAXONOMY_SEARCH_DIRECTORY_TYPE=local-filesystem`
auch den Indexpfad im geschützten Verzeichnis halten. Diese Einstellungen bereiten
eine neue Dateidatenbank vor; sie übertragen keine vorhandenen In-Memory-Inhalte.

Das Chart erstellt sein Anwendungs-PVC selbst; es bietet keine Einstellung
`existingClaim` und verspricht keinen Erhalt nach Helm-Deinstallation, Namespace-
oder PVC-Löschung. Die Reclaim-Policy `Delete` kann den darunterliegenden Speicher
löschen. Vor Ressourcenlöschungen Lebenszyklus und Wiederherstellung klären; ein
PVC ist kein Backup. Siehe
[Kubernetes Persistent Volumes](https://kubernetes.io/docs/concepts/storage/persistent-volumes/)
und die [vorhandene Rancher-Anleitung](https://github.com/carstenartur/Taxonomy/blob/main/deploy/helm/taxonomy/RANCHER.md).

### Speicher des Datenbank-Pods nach Image

| Datenbank-Image | Dauerhaftes Verzeichnis | Ersteinrichtung |
|---|---|---|
| Offizielles `postgres:18` | `/var/lib/postgresql` mounten; Standard: `PGDATA=/var/lib/postgresql/18/docker` | Bootstrap-Zugang aus einem Secret; anschließend separates Anwendungskonto samt Datenbank anlegen. Bis Version 17 lautet der Standardpfad `/var/lib/postgresql/data`. |
| Microsoft SQL Server unter Linux | `/var/opt/mssql` einschließlich Systemdatenbanken und geschützter Secrets oder die ausdrücklich konfigurierten Daten-/Log-/Secret-Pfade | `ACCEPT_EULA` und passend lizenziertes `MSSQL_PID` konfigurieren; Administratorpasswort aus einem Secret beziehen und Anwendungslogin samt Datenbank separat anlegen. |
| Repository-Beispiel `gvenzl/oracle-free:23-slim-faststart` | `/opt/oracle/oradata` | `ORACLE_PASSWORD` setzt SYS-/SYSTEM-Passwörter; `ORACLE_DATABASE` erstellt eine PDB. `APP_USER`/`APP_USER_PASSWORD` legen einen separaten Anwendungsbenutzer samt Schema an; alternativ den Assistenten für diesen Benutzer in einer vorhandenen PDB nutzen. |

Eigentümer und Schreibrechte müssen zum **Datenbank-Image** passen, nicht zur
Containeridentität von Taxonomy. Oracle-eigene Images verwenden andere Variablen,
etwa `ORACLE_PWD` und `ORACLE_PDB`; maßgeblich ist die konkrete Image-Anleitung.
SQL Server Developer ist für Entwicklung/Tests vorgesehen; Oracle Free hat
editionsabhängige Grenzen und Nutzungsbedingungen. Ein größeres PVC ändert weder
die Lizenz noch die Unterstützungsstufe von Taxonomy. Referenzen:
[PostgreSQL-Image](https://hub.docker.com/_/postgres),
[SQL-Server-Speicher](https://learn.microsoft.com/en-us/sql/linux/containers/configure),
[SQL-Server-Editionen](https://www.microsoft.com/licensing/guidance/SQL),
[gvenzl-Oracle-Image](https://github.com/gvenzl/oci-oracle-free),
[Oracle-eigene Images](https://github.com/oracle/docker-images/blob/main/OracleDatabase/SingleInstance/README.md).

Die [Datenbank-Pod-Anleitung](https://github.com/carstenartur/Taxonomy/blob/main/deploy/helm/taxonomy/DATABASE_PODS.md)
und die Service-Values für [PostgreSQL](https://github.com/carstenartur/Taxonomy/blob/main/deploy/helm/taxonomy/values-postgres-service.yaml),
[SQL Server](https://github.com/carstenartur/Taxonomy/blob/main/deploy/helm/taxonomy/values-mssql-service.yaml)
und [Oracle](https://github.com/carstenartur/Taxonomy/blob/main/deploy/helm/taxonomy/values-oracle-service.yaml)
nutzen das vorhandene Chart. Sie halten den Datenbankspeicher unabhängig und beschreiben DNS, TLS und
NetworkPolicies. Ein ClusterIP-Service stellt interne Adressierung bereit; für
Zugriff ausschließlich durch Taxonomy sind zusätzlich passende, durchgesetzte
NetworkPolicies erforderlich. TLS und Netzwerkisolation schützen unterschiedliche
Teile der Verbindung und müssen zur gewählten Betriebsrichtlinie passen.

<a id="schema-initialization"></a>
## Leeres SQL-Server- oder Oracle-Schema initialisieren

**Ein Konto und eine erfolgreiche Anmeldung initialisieren keine Taxonomy-Tabellen.**
Das optionale Anlegen für SQL Server/Oracle bereitet Datenbankkonten und Rechte vor.
Oracle arbeitet in einer vorhandenen PDB und erstellt den Anwendungsbenutzer samt
Schema mit begrenztem Tablespace-Kontingent. Das normale Deployment wird weiterhin
mit `TAXONOMY_DDL_AUTO=validate` exportiert; die Profile behalten
`spring.flyway.enabled=false`. Aktivieren Sie nicht die PostgreSQL-Flyway-Strecke
für diese Datenbanken. Die portablen Vertragsmigrationen allein bilden keine
vollständige Initialisierung eines leeren Schemas.

Für aufbewahrte Installationen müssen datenbankspezifische Schemaanlage, Upgrade
und Wiederherstellung für den vorgesehenen Release vor dem Deployment abgenommen
sein. Ein Validierungsfehler ist anhand dieses Verfahrens zu untersuchen. Verwenden
Sie niemals `create` oder `create-drop` zur Reparatur einer Datenbank mit zu
erhaltenden Inhalten.

Nur ein **frisches, isoliertes, verwerfbares Evaluierungsziel** darf dem
Testaufbau des Repositorys folgen: Eine einzelne Taxonomy-Instanz mit
`TAXONOMY_DDL_AUTO=create` zum Anlegen der Hibernate-Tabellen starten, erfolgreichen
Start prüfen und das Deployment **vor jedem weiteren Anwendungsneustart** auf
`TAXONOMY_DDL_AUTO=validate` umstellen. Die mitgelieferten Compose-Dateien für
SQL Server und Oracle behalten bewusst `create` und sind daher verwerfbare
Beispiele, obwohl ihre Datenbankdateien auf einem Volume liegen. Verwenden Sie
sie nicht wiederholt mit Daten, die erhalten bleiben sollen. Überschreibungen
beim Start müssen zum gewählten Modus passen. Der Helm-Export des Assistenten setzt
zusätzlich `SPRING_JPA_HIBERNATE_DDL_AUTO=validate` und
`SPRING_JPA_PROPERTIES_HIBERNATE_HBM2DDL_AUTO=validate`; allein
`TAXONOMY_DDL_AUTO` zu ändern übersteuert diese Werte nicht. Verwenden Sie eine
separate verwerfbare Initialisierungskonfiguration ohne widersprüchliche native
Hibernate-/JPA-Schemaaktionen. Anschließend die vollständige geprüfte
Validierungskonfiguration für den aufbewahrten Betrieb wiederherstellen. Diese
Schutzwerte niemals aus einer bereits zu erhaltenden Datenbankinstallation entfernen.
Der normale Assistentenexport aktiviert keinen destruktiven Initialisierungsmodus. Dieser Evaluierungsweg
begründet keine Unterstützung für produktive Migration oder Wiederherstellung.

## PostgreSQL-Pod in Rancher oder Kubernetes

Ein einfacher Ausgangspunkt ist ein separates PostgreSQL-**StatefulSet** mit
eigenem **PersistentVolumeClaim (PVC)** und **ClusterIP-Service** im selben
Namespace wie Taxonomy. Das Taxonomy-Chart und der Browserassistent erstellen keinen
PostgreSQL-Workload; der optionale Assistent kann Datenbank und Benutzer auf einem vorhandenen Server anlegen. Die vorhandene [Anleitung für Datenbank-Pods](https://github.com/carstenartur/Taxonomy/blob/main/deploy/helm/taxonomy/DATABASE_PODS.md)
und das [PostgreSQL-Values-Beispiel](https://github.com/carstenartur/Taxonomy/blob/main/deploy/helm/taxonomy/values-postgres-service.yaml)
zeigen die Verbindung zu einer separat verwalteten Datenbank.

1. **Workload und Speicher anlegen.** Öffnen Sie in Rancher die Workload-Ansicht
   des Clusters, erstellen Sie ein StatefulSet im vorgesehenen Namespace und
   binden Sie einen Volume Claim mit geeigneter StorageClass ein. Legen Sie eine
   für Ihren Release und Betrieb freigegebene PostgreSQL-Imageversion fest. Beim
   offiziellen `postgres`-Image verwendet Version 17 `/var/lib/postgresql/data`;
   Version 18 bindet das Volume unter `/var/lib/postgresql` ein und setzt
   standardmäßig `PGDATA=/var/lib/postgresql/18/docker`. Stimmen Sie den PVC-Mount
   auf Image und Konfiguration ab. Siehe [Rancher-Workloads](https://ranchermanager.docs.rancher.com/how-to-guides/new-user-guides/kubernetes-resources-setup/workloads-and-pods/deploy-workloads),
   [Kubernetes-StatefulSets](https://kubernetes.io/docs/concepts/workloads/controllers/statefulset/)
   und die [offizielle Image-Anleitung](https://hub.docker.com/_/postgres).
2. **Datenbank und Anwendungskonto erstellen**, mit dem optionalen Assistenten oben oder über Ihre Datenbankadministration. Verwenden Sie die Datenbank
   `taxonomy` und ein eigenes eingeschränktes Konto, etwa `taxonomy_app`.
   Administrator-/Bootstrap-Zugangsdaten bleiben getrennt. `POSTGRES_USER` des
   offiziellen Images erstellt einen **Superuser**; der Anwendungsname in dieser
   Variable ergibt kein eingeschränktes Anwendungskonto. Richten Sie die Rolle
   separat mit den für Startmigrationen benötigten Eigentums-/DDL-Rechten auf
   Taxonomy-Datenbank und Schema ein, ohne clusterweite Superuser-Rechte.
   `POSTGRES_DB=taxonomy` und Initialisierungsskripte wirken auf ein leeres
   Datenverzeichnis; Änderungen konfigurieren kein vorhandenes PVC nachträglich
   um. Siehe [Initialisierungsvertrag des Images](https://hub.docker.com/_/postgres).
3. **Internen Service und TLS einrichten.** Ein Service `postgres` auf TCP 5432
   ist im selben Namespace unter `postgres` erreichbar. Für einen anderen
   Namespace eignet sich etwa `postgres.database.svc.cluster.local`, angepasst
   an die DNS-Domain des Clusters. Verwenden Sie den schreibfähigen Primary-Endpunkt.
   `localhost` wäre der Taxonomy-Pod; NodePort, öffentlicher LoadBalancer oder
   HTTP-Ingress sind dafür nicht erforderlich. Aktivieren Sie TLS auf PostgreSQL,
   verwenden Sie ein Serverzertifikat für den gewählten Service-DNS-Namen und
   mounten Sie die öffentliche CA-Datei in Taxonomy. Die TLS-Auswahl im Assistenten
   konfiguriert den Datenbankserver nicht. Siehe [Service-DNS](https://kubernetes.io/docs/concepts/services-networking/dns-pod-service/)
   und [pgJDBC-Zertifikatsprüfung](https://jdbc.postgresql.org/documentation/ssl/).
4. **Taxonomy konfigurieren.** Hinterlegen Sie im Taxonomy-Namespace im durch
   `existingSecret` referenzierten Secret die Schlüssel `SPRING_DATASOURCE_URL`,
   `SPRING_DATASOURCE_USERNAME` und `SPRING_DATASOURCE_PASSWORD`. Die URL kann
   beispielsweise `jdbc:postgresql://postgres:5432/taxonomy?sslmode=verify-full&sslrootcert=/etc/taxonomy-db-ca/ca.crt`
   lauten. Wählen Sie `database.type=postgres`; lassen Sie `database.url` und
   `database.username` leer, um diese Secret-Schlüssel zu verwenden, oder
   überschreiben Sie die jeweiligen Werte bewusst in den Values. Erhalten Sie den Anmeldemodus
   samt benötigter Secret-Schlüssel, etwa `ADMIN_PASSWORD` für lokale Anmeldung
   oder `KEYCLOAK_CLIENT_SECRET` für Keycloak. Die Datenbankauswahl darf keine
   Anmelde- oder Deploymentprofile entfernen.
5. **Beide Netzwerkrichtungen freigeben.** Anwendbare NetworkPolicies müssen
   Taxonomy-Egress zur Datenbank und Datenbank-Ingress von Taxonomy auf TCP 5432
   erlauben. Auch der Cluster-DNS-Dienst muss aus Taxonomy erreichbar sein.
   Verwenden Sie die tatsächlichen Namespace- und Pod-Labels und erhalten Sie
   weitere nötige Regeln und Mounts beim Kombinieren von Values-Dateien. Siehe
   [Kubernetes-NetworkPolicies](https://kubernetes.io/docs/concepts/services-networking/network-policies/)
   und die [Chart-Beispiele](https://github.com/carstenartur/Taxonomy/blob/main/deploy/helm/taxonomy/DATABASE_PODS.md#netzwerk-und-dauerhafte-daten).
6. **Prüfen, deployen und Persistenz abnehmen.** Führen Sie den Verbindungstest
   aus dem laufenden Taxonomy-Server aus und übernehmen Sie anschließend bewusst
   die geprüfte Deployment-Konfiguration mit `TAXONOMY_DDL_AUTO=validate`. Beim
   nächsten Anwendungsstart initialisieren die freigegebenen Flyway-Strecken von
   JGit Core und Taxonomy ein frisches PostgreSQL-Schema. Der Verbindungstest
   erledigt dies nicht. Prüfen Sie den tatsächlichen Start, die Anmeldung und die
   Anwendungsfunktionen. Erhalten Sie das Datenbank-PVC unabhängig vom Taxonomy-PVC
   für `/app/data` und richten Sie geprüfte Sicherung/Wiederherstellung ein.
   Ein einzelner Datenbank-Pod bietet noch keine Hochverfügbarkeit.

---

## HSQLDB (Standard)

Die Anwendung wird mit einer eingebetteten HSQLDB-Datenbank ausgeliefert. Es ist keine Installation oder ein externer Datenbankserver erforderlich.

**Wesentliche Eigenschaften:**
- Läuft **In-Process** (gleiche JVM, kein Netzwerk-Hop)
- Verwendet einen begrenzten HikariCP-Pool (`minimum-idle=1`, `maximum-pool-size=8`)
- Nutzt standardmäßig eine In-Memory-URL für Entwicklung und Tests ohne Einrichtung
- Unterstützt für persistente Installationen eine Datei-URL; der Pool hält eine Verbindung offen, damit `shutdown=true` HSQLDB nicht während des Spring-Starts beendet
- Verwendet einen vorhandenen persistierten Katalog nach einem Neustart weiter; `TAXONOMY_INIT_RELOAD_EXISTING=true` löst bewusst ein destruktives Neuladen aus

Der In-Memory-Standard eignet sich für Entwicklung und Tests. Die Produktions-Docker-Konfiguration verwendet dateibasierte HSQLDB- und Lucene-Speicherung.

Vor einem Upgrade von 1.3 alle schreibenden Anwendungsinstanzen stoppen und eine
vollständige [Sicherung und Wiederherstellung](CONTAINER_IMAGE.md#5-persistenz-und-backup)
prüfen. Mit aktiviertem HSQLDB-Profil und aktivierter Schemamigration bereitet der
Start vorhandene Repository- und Portfolio-Daten vor, bevor Hibernate das übrige
Schema ergänzt. Repository-, Workspace- und Branch-Zuordnungen werden aus
gespeicherten Herkunftsdaten abgeleitet; bereits vollständige Zuordnungen bleiben
erhalten. Uneindeutige Repositories, kollidierende Portfolio-Schlüssel im selben Mandanten
oder widersprüchliche Elternbezüge stoppen das Upgrade. Vor der Behebung des
gemeldeten Datenkonflikts und einem erneuten Versuch die Sicherung des gestoppten
Systems wiederherstellen. Ein Upgrade-Fehler darf nicht mit `create` oder durch
Abschalten der Schemamigration umgangen werden.

Historische zentrale Portfolios bleiben über die zentrale Ansicht lesbar
(API-Clients senden `X-Taxonomy-Workspace-Id` ausdrücklich leer). Ihre
GET-/HEAD-Leserouten behalten die genaue Repository- und Branch-Zuordnung.
Neue Analysen und Änderungen benötigen weiterhin einen isolierten Workspace;
seine Auswahl verschiebt die alten zentralen Datensätze nicht dorthin.

---

## PostgreSQL

### Voraussetzungen

- PostgreSQL 14 oder höher (einschließlich Amazon RDS, Azure Database for PostgreSQL, Google Cloud SQL)
- Docker (für den Schnellstart) **oder** eine vorhandene PostgreSQL-Instanz

### Schnellstart mit Docker Compose

```bash
docker compose -f docker-compose-postgres.yml up
# Open http://localhost:8080
```

Dies startet einen PostgreSQL-16-Alpine-Container zusammen mit der Taxonomy-Anwendung. Die Daten werden in einem Docker-Volume (`postgres-data`) persistiert.
Dies ist ein **flüchtiges Evaluierungsbeispiel**: Die Compose-Datei setzt
`TAXONOMY_DDL_AUTO=create`; ein Neustart der Anwendung erstellt
Hibernate-verwaltete Tabellen erneut und kann trotz persistentem Volume Daten
löschen. Für dauerhafte Produktionsdaten sind `production,postgres` mit
`TAXONOMY_DDL_AUTO=validate`, gesicherte PostgreSQL-Daten und die
freigegebenen Migrationen zu verwenden.

```bash
# Tear down and remove data
docker compose -f docker-compose-postgres.yml down -v
```

### Umgebungsvariablen

| Variable | Erforderlich | Standard | Beschreibung |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | **Ja** | `hsqldb` | Auf `postgres` setzen |
| `TAXONOMY_DATASOURCE_URL` | Nein | `jdbc:postgresql://localhost:5432/taxonomy` | JDBC-URL |
| `SPRING_DATASOURCE_USERNAME` | Nein | `taxonomy` | PostgreSQL-Anmeldename |
| `SPRING_DATASOURCE_PASSWORD` | Nein | `taxonomy` | PostgreSQL-Passwort |
| `TAXONOMY_DDL_AUTO` | Nein | Basis `create`; Produktion `update`; Kubernetes `validate` | Mit freigegebenen PostgreSQL-Migrationen `validate` verwenden; niemals `create` auf dauerhaften Daten. |

### Beispiel: Verbindung zu einem vorhandenen Server

Im entpackten Distributionsverzeichnis mit `app.jar`, `features/` und `plugins/` ausführen.

```bash
export SPRING_PROFILES_ACTIVE=production,postgres
export TAXONOMY_DATASOURCE_URL="jdbc:postgresql://myserver.example.com:5432/taxonomy"
export SPRING_DATASOURCE_USERNAME=taxonomy_user
export SPRING_DATASOURCE_PASSWORD="${DATABASE_PASSWORD:?Set DATABASE_PASSWORD}"
export TAXONOMY_ADMIN_PASSWORD="${TAXONOMY_ADMIN_PASSWORD:?Set TAXONOMY_ADMIN_PASSWORD}"
export TAXONOMY_DDL_AUTO=validate

java -jar app.jar
```

### Zeichenkodierung

PostgreSQL verwendet standardmäßig UTF-8, sodass alle Zeichenkettenfelder ohne spezielle Annotationen korrekt gespeichert werden. Die Hibernate-Annotation `@Nationalized` hat bei PostgreSQL keine Auswirkung.

### Fehlerbehebung

| Problem | Symptom | Lösung |
|---|---|---|
| **Verbindung abgelehnt** | `Connection to localhost:5432 refused` | Überprüfen Sie, ob PostgreSQL läuft: `pg_isready -h localhost -p 5432` |
| **Authentifizierung fehlgeschlagen** | `FATAL: password authentication failed` | Prüfen Sie `SPRING_DATASOURCE_USERNAME` und `SPRING_DATASOURCE_PASSWORD` |
| **Datenbank fehlt** | `FATAL: database "taxonomy" does not exist` | Erstellen Sie diese: `CREATE DATABASE taxonomy OWNER taxonomy;` |

### Integrationstests ausführen

```bash
./mvnw -B verify -Pdatabase-postgres
```

---

## Microsoft SQL Server (MSSQL)

### Voraussetzungen

- SQL Server 2019 oder höher (einschließlich Azure SQL Database)
- Docker (für den Schnellstart) **oder** eine vorhandene SQL-Server-Instanz

### Schnellstart mit Docker Compose (nur Kompatibilitätstest)

```bash
docker compose -f docker-compose-mssql.yml up
# Open http://localhost:8080
```

Dies startet einen SQL-Server-2022-Developer-Edition-Container zusammen mit der Taxonomy-Anwendung. Die Daten werden in einem Docker-Volume (`mssql-data`) persistiert.
Der Anwendungs-Testaufbau nutzt `TAXONOMY_DDL_AUTO=create`: Das Volume allein schützt
Hibernate-Tabellen nicht bei Anwendungsneustarts. Nur für verwerfbare Ziele verwenden;
vor dem Aufbewahren von Daten [Schema-Initialisierung](#schema-initialization) lesen.
Developer Edition verleiht keine Produktionsnutzungsrechte.

```bash
# Tear down and remove data
docker compose -f docker-compose-mssql.yml down -v
```

### Umgebungsvariablen

| Variable | Erforderlich | Standard | Beschreibung |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | **Ja** | `hsqldb` | Auf `mssql` setzen |
| `TAXONOMY_DATASOURCE_URL` | Nein | `jdbc:sqlserver://localhost:1433;databaseName=taxonomy;encrypt=false;trustServerCertificate=true` | JDBC-URL |
| `SPRING_DATASOURCE_USERNAME` | Nein | `sa` | SQL-Server-Anmeldename |
| `SPRING_DATASOURCE_PASSWORD` | **Ja** | *(leer)* | SQL-Server-Passwort (muss Komplexitätsanforderungen erfüllen) |
| `TAXONOMY_DDL_AUTO` | Nein | Basis `create`; Produktion `update`; Kubernetes `validate` | Nur Kompatibilitätstest; die freigegebene PostgreSQL-Flyway-Strecke gilt hier nicht. Niemals `create` auf dauerhaften Daten. |

### Beispiel: Verbindung zu einem vorhandenen Server

Im entpackten Distributionsverzeichnis mit `app.jar`, `features/` und `plugins/` ausführen.

```bash
export SPRING_PROFILES_ACTIVE=mssql
export TAXONOMY_DATASOURCE_URL="jdbc:sqlserver://myserver.example.com:1433;databaseName=taxonomy;encrypt=true;trustServerCertificate=false"
export SPRING_DATASOURCE_USERNAME=taxonomy_user
export SPRING_DATASOURCE_PASSWORD="${DATABASE_PASSWORD:?Set DATABASE_PASSWORD}"
export TAXONOMY_DDL_AUTO=validate

java -jar app.jar
```

### Zeichenkodierung — Warum `nvarchar`?

Alle Zeichenkettenfelder verwenden die Hibernate-Annotation `@Nationalized`, die auf SQL Server auf `nvarchar`-Spalten (Unicode) abgebildet wird. Große Textfelder verwenden `@Lob` + `@Nationalized`, was `nvarchar(max)` ergibt.

### SQL-Server-Passwortanforderungen

Das Passwort muss mindestens 8 Zeichen lang sein und Zeichen aus mindestens drei der folgenden Kategorien enthalten: Großbuchstaben, Kleinbuchstaben, Ziffern, Sonderzeichen. Das Docker-Compose-Beispiel verwendet `A_Str0ng_Required_Password`.

### Fehlerbehebung

| Problem | Symptom | Lösung |
|---|---|---|
| **TLS-Fehler** | `Could not establish secure connection` | Vertrauenswürdige CA und Serverzertifikat mit passendem Hostnamen konfigurieren; Zertifikatsprüfung für Produktion nicht abschalten. |
| **Anmelde-Timeout** | `Login failed` oder Timeout | Das Profil setzt 60 Sekunden Wiederholungszeit; erhöhen Sie diese bei Bedarf |
| **Veraltetes ntext** | `ntext`-Spalten im Schema | Stellen Sie sicher, dass Hibernate 7.x + `SQLServerDialect` verwendet werden |

### Integrationstests ausführen

```bash
./mvnw -B verify -Pdatabase-mssql
```

---

## Oracle Database

### Voraussetzungen

- Oracle Database 23c Free oder Oracle Database 19c+ (einschließlich Oracle Cloud Autonomous Database)
- Docker (für den Schnellstart) **oder** eine vorhandene Oracle-Instanz

### Schnellstart mit Docker Compose (nur Kompatibilitätstest)

```bash
docker compose -f docker-compose-oracle.yml up
# Open http://localhost:8080
```

Dies startet einen Oracle-Database-23c-Free-Container zusammen mit der Taxonomy-Anwendung. Die Daten werden in einem Docker-Volume (`oracle-data`) persistiert.
Das Image legt mit `ORACLE_DATABASE` die PDB `taxonomy` und mit
`APP_USER`/`APP_USER_PASSWORD` den Anwendungsbenutzer an. `ORACLE_PASSWORD` allein
setzt nur die Administratorpasswörter. Diese Initialisierungsvariablen ändern kein
vorhandenes Datenvolume. Die Anwendung verwendet weiterhin `TAXONOMY_DDL_AUTO=create`;
das Beispiel bleibt daher trotz Volume verwerfbar. Vor dem Aufbewahren von Daten
[Schema-Initialisierung](#schema-initialization) und
[Image-Anleitung](https://github.com/gvenzl/oci-oracle-free) lesen.

> **Hinweis:** Der Oracle-Container benötigt beim ersten Start möglicherweise 1–2 Minuten, während die Datenbank initialisiert wird. Das Image `gvenzl/oracle-free:23-slim-faststart` ist für einen schnellen Start optimiert.

```bash
# Tear down and remove data
docker compose -f docker-compose-oracle.yml down -v
```

### Umgebungsvariablen

| Variable | Erforderlich | Standard | Beschreibung |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | **Ja** | `hsqldb` | Auf `oracle` setzen |
| `TAXONOMY_DATASOURCE_URL` | Nein | `jdbc:oracle:thin:@localhost:1521/taxonomy` | JDBC-URL |
| `SPRING_DATASOURCE_USERNAME` | Nein | `taxonomy` | Oracle-Anmeldename |
| `SPRING_DATASOURCE_PASSWORD` | Nein | `taxonomy` | Oracle-Passwort |
| `TAXONOMY_DDL_AUTO` | Nein | Basis `create`; Produktion `update`; Kubernetes `validate` | Nur Kompatibilitätstest; die freigegebene PostgreSQL-Flyway-Strecke gilt hier nicht. Niemals `create` auf dauerhaften Daten. |

### Beispiel: Verbindung zu einem vorhandenen Server

Im entpackten Distributionsverzeichnis mit `app.jar`, `features/` und `plugins/` ausführen.

```bash
export SPRING_PROFILES_ACTIVE=oracle
export TAXONOMY_DATASOURCE_URL="jdbc:oracle:thin:@myserver.example.com:1521/ORCLPDB1"
export SPRING_DATASOURCE_USERNAME=taxonomy_user
export SPRING_DATASOURCE_PASSWORD="${DATABASE_PASSWORD:?Set DATABASE_PASSWORD}"
export TAXONOMY_DDL_AUTO=validate

java -jar app.jar
```

### Zeichenkodierung

Oracle 23c verwendet standardmäßig **AL32UTF8**. Die Hibernate-Annotation `@Nationalized` bildet auf `NVARCHAR2` / `NCLOB` ab und gewährleistet korrekte Unicode-Speicherung unabhängig vom Zeichensatz der Datenbank.

### Reservierte Oracle-Wörter

Oracle reserviert bestimmte SQL-Schlüsselwörter (z. B. `LEVEL`, `COMMENT`, `USER`). Die Anwendung ordnet konfliktbehaftete Feldnamen über `@Column(name = "...")` sicheren Spaltennamen zu — beispielsweise `TaxonomyNode.level` → Spalte `node_level`.

Wenn Sie neue Entity-Felder hinzufügen, prüfen Sie die [Oracle Reserved Words](https://docs.oracle.com/en/database/oracle/oracle-database/23/sqlrf/Oracle-SQL-Reserved-Words.html).

### Fehlerbehebung

| Problem | Symptom | Lösung |
|---|---|---|
| **Verbindung abgelehnt** | `IO Error: The Network Adapter could not establish the connection` | Überprüfen Sie, ob Oracle läuft und der Listener aktiv ist |
| **Authentifizierung fehlgeschlagen** | `ORA-01017: invalid username/password` | Prüfen Sie, ob die Anmeldedaten mit der Oracle-Konfiguration übereinstimmen |
| **Dienst nicht gefunden** | `ORA-12514: listener does not currently know of service` | Stellen Sie sicher, dass die JDBC-URL den korrekten Dienstnamen verwendet (nicht die SID) |
| **Langsamer Start** | Container benötigt >2 Minuten | Das `faststart`-Image wird verwendet; erhöhen Sie bei Bedarf die Healthcheck-Wiederholungen |

### Dienstname vs. SID

Die Standard-URL verwendet einen **Dienstnamen**: `jdbc:oracle:thin:@localhost:1521/taxonomy`

Für Oracle-Instanzen, die eine **SID** verwenden, nutzen Sie: `jdbc:oracle:thin:@localhost:1521:ORCL`

### Integrationstests ausführen

```bash
./mvnw -B verify -Pdatabase-oracle
```

Die bestehende Oracle-Lane enthält auch die [native Oracle-Wiederherstellungsprobe](../testing/native-oracle-recovery.md):
freigegebene Core-SQL für neue Schemas, Ablehnung ungeprüfter Legacy-Adoption,
originale Git-Historie, vollständiger Anwendungsneustart und nativer Data-Pump-Import
in ein getrenntes, eingeschränktes Schema. Dafür sind echte Container-Ergebnisse
erforderlich; Kompilieren allein qualifiziert keine Altinstallation und aktiviert
keine verwalteten Oracle-Migrationen.

---

## Neue Datenbank hinzufügen

Um Unterstützung für ein neues Datenbank-Backend hinzuzufügen:

1. **Spring-Profil erstellen** — Fügen Sie eine `application-{dbname}.properties`-Datei unter `src/main/resources/` mit dem JDBC-Treiber, dem Dialekt und den Verbindungspool-Einstellungen hinzu.
2. **Docker-Compose-Datei hinzufügen** — Erstellen Sie eine `docker-compose-{dbname}.yml` mit dem Datenbank-Container und dem Anwendungsservice.
3. **Entity-Zuordnungen testen** — Führen Sie die vollständige Testsuite gegen die neue Datenbank mit Testcontainers aus, um sicherzustellen, dass `@Nationalized`, `@Lob` und benutzerdefinierte Spalten-Zuordnungen korrekt funktionieren.
4. **Reservierte Wörter prüfen** — Überprüfen Sie, ob alle `@Column(name = "...")`-Zuordnungen reservierte Wörter der Zieldatenbank vermeiden.
5. **Integrationstest hinzufügen** — Erstellen Sie eine `*{Dbname}*IT.java`-Testklasse mit dem entsprechenden Testcontainers-Setup.
6. **Diese Dokumentation aktualisieren** — Fügen Sie dieser Datei einen neuen Abschnitt mit Schnellstart, Umgebungsvariablen, Fehlerbehebung und Testanweisungen hinzu.

Das Entity-Modell allein qualifiziert kein neues Backend: Auch Migrationen der Storage-Bibliothek und der Anwendung sowie Persistenz, Upgrade und Restore müssen für die Datenbank geprüft sein.

---

## Gemeinsame Konfiguration

### Schema-Strategie (`TAXONOMY_DDL_AUTO`)

| Wert | Verhalten | Empfohlen für |
|---|---|---|
| `create` | Erstellt Hibernate-verwaltete Tabellen bei jedem Start neu und löscht den bisherigen Inhalt | Nur flüchtige Entwicklung/Tests, niemals bestehende Daten |
| `update` | Hibernate versucht additive Änderungen; kein versioniertes Migrationsverfahren | Dateibasierter HSQLDB-Compose-Basisbetrieb, nicht PostgreSQL mit verwalteten Migrationen |
| `validate` | Überprüft, ob das Schema mit dem Entity-Modell übereinstimmt; schlägt bei Abweichungen fehl | Produktion mit verwalteten Migrationen |

> **PostgreSQL:** Freigegebene Flyway-Migrationen von JGit Core und Taxonomy laufen bereits beim Start. Verwenden Sie nach geprüfter Sicherung `TAXONOMY_DDL_AUTO=validate`. Das generische `production`-Profil verwendet weiterhin `update` für die dateibasierte HSQLDB-Basis; PostgreSQL benötigt die ausdrückliche Überschreibung. SQL Server und Oracle deaktivieren diesen Flyway-Pfad bis zur Abnahme.

### HikariCP-Verbindungspool

Alle externen Datenbankprofile (PostgreSQL, MSSQL, Oracle) konfigurieren HikariCP mit denselben Standardwerten:

| Eigenschaft | Wert | Beschreibung |
|---|---|---|
| `maximum-pool-size` | 10 | Maximale gleichzeitige Verbindungen |
| `minimum-idle` | 2 | Minimale Leerlaufverbindungen |
| `connection-timeout` | 30000 ms | Maximale Wartezeit auf eine Verbindung |
| `idle-timeout` | 600000 ms | Maximale Leerlaufzeit vor dem Abbau |
| `initialization-fail-timeout` | 60000 ms | Wiederholungsfenster für die initiale Verbindung |

Überschreiben Sie diese über Umgebungsvariablen:
```bash
export SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=20
```

> **Hinweis:** Das HSQLDB-Profil verwendet einen kleinen begrenzten HikariCP-Pool (`minimum-idle=1`, `maximum-pool-size=8`). Die Leerlaufverbindung ist für einen stabilen Lebenszyklus dateibasierter Datenbanken mit `shutdown=true` erforderlich.

---

## Wechsel von HSQLDB zu PostgreSQL

Das Profil `postgres` verbindet Taxonomy mit einer **anderen Datenbank**.
Benutzer, Workspaces, Relationen, Hypothesen, Git-Packs/Refs und andere
Datensätze werden dabei nicht aus HSQLDB kopiert. Das Projekt liefert kein
automatisches datenbankübergreifendes Transferverfahren. Sichern und testen
Sie die vollständige Quelldatenbank samt zugehörigem Index und Konfiguration.
Qualifizieren Sie eine Übertragung auf einer isolierten Kopie und prüfen Sie
Zeilen und Git-Historie, Anmeldung, Workspaces und repräsentative Suche vor
einem kontrollierten Wechsel. Verwenden Sie `TAXONOMY_DDL_AUTO=create` niemals
auf einer Datenbank mit zu erhaltenden Daten.

Für eine **neue, leere** PostgreSQL-Installation geben Sie Datenbank- und
lokale Anmeldedaten sowie `SPRING_PROFILES_ACTIVE=production,postgres` an, setzen
`TAXONOMY_DDL_AUTO=validate` und lassen die freigegebenen Flyway-Strecken
von JGit Core und Taxonomy das Schema anlegen. Vor weiteren Upgrades ist eine
Sicherung nötig; Helm verwendet sicherheitshalber `Recreate`, während
Rolling-Kompatibilität release-spezifisch nachzuweisen ist. Siehe
[JGit-Speicher](JGIT_STORAGE_HIBERNATE.md) und
[Helm-Upgrade-Vertrag](https://github.com/carstenartur/Taxonomy/blob/main/deploy/helm/taxonomy/README.md#upgrade-safety-and-database-migrations).

SQL-Server- und Oracle-Compose-Dateien sind Evaluierungsumgebungen, keine
produktiven Migrationsziele und kein Ersatz für einen geprüften Datentransfer.

---

## Weiterführende Dokumentation

- [Konfigurationsreferenz](CONFIGURATION_REFERENCE.md) — Alle Umgebungsvariablen
- [Bereitstellungshandbuch](DEPLOYMENT_GUIDE.md) — Docker- und Cloud-Bereitstellung
- [Architektur](ARCHITECTURE.md) — Datenbankarchitektur und Entity-Modell

## Testarchitektur und Kompatibilitätsnachweise

`./mvnw verify` ist der begrenzte deterministische Standard-Lebenszyklus und startet
keine externe Datenbank. Die zentralen HSQLDB-Container-Tests sowie die
PostgreSQL-/MSSQL-/Oracle-Matrix sind normale Failsafe-/Testcontainers-Tests und
werden mit `-DskipITs=false` aktiviert.

Der Workflow `Database Compatibility` führt bei relevanten Pull Requests die
PostgreSQL-Diagnose- und Selenium-Tests aus, wöchentlich alle sechs Szenarien und
bei manueller Ausführung die ausgewählte Datenbankfamilie. Die lokalen Befehle
stehen in [`docs/dev/06-testing-by-change-type.md`](../dev/06-testing-by-change-type.md).

### Branch-Zuordnung von Hypothesen beim Upgrade auf 1.5.1

V43 (PostgreSQL) und der portable Schemavertrag verlangen für jede
Relationshypothese einen ausdrücklich gespeicherten Branch. Ein bereits
vorhandener Branch bleibt beim Neustart maßgeblich. Fehlt er, darf die Migration
nur den verknüpften Analyse-Snapshot oder das verknüpfte Projekt verwenden:
Repository, Workspace und kanonischer Portfolio-Scope müssen übereinstimmen.
Gleiche Analyse-Session-Zeichenfolgen, der aktuelle Workspace-Branch, der
Repository-Standardbranch oder der Review-Status belegen keine historische
Zuordnung. Evidenz übernimmt die geprüfte Repository-/Workspace-/Branch-Zuordnung
des Elternsatzes; ein zusammengesetzter Fremdschlüssel sichert sie ab.
Die zentrale Basis ist aus einem Workspace nur im ausgewählten Branch lesbar;
Änderungen bleiben auf den exakten Workspace beschränkt.

Fehlende, ungültige oder widersprüchliche Herkunftsbezüge stoppen den Start,
ohne Hypothesen oder Evidenz zu löschen. Die Meldung nennt begrenzte Zähler je
Fehlergrund und höchstens 20 numerische IDs. Die IDs bezeichnen Hypothesen;
bei einem Evidenz-Fehlergrund bezeichnen sie Evidenzsätze. Vorgehen zur Behebung:

1. Alle schreibenden Instanzen gestoppt lassen und eine geprüfte Vollsicherung
   aufbewahren.
2. Die gemeldeten IDs offline prüfen. Gespeicherte Snapshot-/Projektbezüge und
   kanonische Repository-/Workspace-/Branch-Zuordnungen aus verlässlichen
   historischen Aufzeichnungen oder Sicherungen wiederherstellen. Nur beweisbare
   Zuordnungen korrigieren; niemals pauschal `draft` oder den aktuellen Branch
   eintragen.
3. Widersprüchliche Evidenzschlüssel erst nach Prüfung des historischen
   Elternbezugs korrigieren. Anschließend den Start wiederholen; weitere
   Konflikte werden erneut in begrenzter Form gemeldet.
4. Ist die ursprüngliche Zuordnung nicht wiederherstellbar, erfordern Export,
   Archivierung oder Entfernung betroffener Hypothesen **einschließlich ihrer
   abhängigen Evidenz** eine ausdrückliche Betreiberentscheidung und eine
   aufbewahrte Sicherung. Die Migration löscht nicht automatisch. Weder die
   Migration umgehen noch die veröffentlichte V7 ändern.

Das Upgrade einer bestehenden HSQLDB bereitet diesen Vertrag vor Hibernate vor.
Die ausgelieferten Oracle- und SQL-Server-Kompatibilitätsprofile deaktivieren
Flyway; ihr portabler Initialisierer läuft ebenfalls vor Hibernate. Der normale
Runner wiederholt die idempotenten Prüfungen. Unterbrochene DDL-Phasen lassen
sich fortsetzen, auch bei Oracles eigenständig bestätigter DDL. Die bestehenden
nativen Kompatibilitätsprüfungen bleiben erforderlich; lokale HSQLDB-Ergebnisse
qualifizieren weder Oracle noch SQL Server.

SQL Server speichert neue Branch-Schlüssel als Unicode mit binärem
`BIN2`-Vergleich. Damit bleiben `Main`, `main` und nicht-ASCII-Git-Refs
unterscheidbar. Bereits vor dieser Änderung überschritt die deklarierte maximale
Breite des exakten Geschäftsschlüssels das Limit für nicht gruppierte Indizes.
Variable Deklarationen dürfen breiter sein, die tatsächlich indizierte
Schlüsselkombination darf jedoch **1.700 Bytes** nicht überschreiten. Die Migration
behält exakte Schlüssel bei und bricht bei Fehlern ab; sie ersetzt die Zuordnung
nicht durch verlustbehaftete Werte oder Hashes. Vor Verwendung dieses Profils die
native Prüfung und tatsächlichen Schlüssellängen prüfen. Siehe Microsofts
[Kapazitätsgrenzen](https://learn.microsoft.com/en-us/sql/sql-server/maximum-capacity-specifications-for-sql-server?view=sql-server-ver17)
und [Sortierung und Unicode](https://learn.microsoft.com/en-us/sql/relational-databases/collations/collation-and-unicode-support/).
