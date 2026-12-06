# Deutschland-Stack Architekturprinzipien — Konformitätsbewertung

Diese projektinterne Zuordnung beschreibt, welche Eigenschaften von Taxonomy eine Prüfung der acht [Deutschland-Stack-Architekturprinzipien](https://deutschland-stack.gov.de/gesamtbild/#architekturprinzipien) unterstützen. Eine Behörde kann für ihre konkrete Installation die unten genannten Nachweise und offenen Abnahmeschritte heranziehen.

## 1. Offene Standards

Die REST-Schnittstelle ist mit OpenAPI beschrieben. Beim ArchiMate-Austausch gelten das konkrete Mappingprofil und die ausgewiesenen Darstellungsverluste. Für den Workbench-Export verwendet Taxonomy eine begrenzte ArchiMate-3.1-Teilmenge. [API-Referenz](API_REFERENCE.md) · [Exportprofile und Nachweise](FEATURE_MATRIX.md)

## 2. Open Source First

Der Anwendungscode steht unter der MIT-Lizenz. Für Modellgewichte, Kataloge und eingebundene Materialien gelten die jeweiligen Herkunfts- und Lizenzangaben. [Lizenz](../../LICENSE) · [Drittkomponenten](../../THIRD-PARTY-NOTICES.md)

## 3. Interoperabilität und Anschlussfähigkeit

Neben REST gibt es Importprofile unter anderem für UAF, APQC und C4. Für einen konkreten Empfänger sind Format, Richtung, Profil und Informationsverluste maßgeblich. [Framework-Import](FRAMEWORK_IMPORT.md) · [Sparx-Austausch](../features/sparx-integration-de.md)

## 4. Modularität und Wiederverwendbarkeit

Eine ausführbare Spring-Boot-Anwendung integriert Fachmodule und versionierte Erweiterungsschnittstellen. Die Modulübersicht nennt die einzelnen Zuständigkeiten und Abhängigkeiten. [Modulgrenzen](MODULE_BOUNDARIES.md)

## 5. Integration bestehender Lösungen

Keycloak kann die Anmeldung übernehmen. Bestehende Modelle lassen sich über die jeweils unterstützten Import- und Exportprofile einbeziehen. Verwaltungsquellen können als versionierter Kontext dienen. [Keycloak](KEYCLOAK_SETUP.md) · [Verwaltungsquellen](VERWALTUNGSINTEGRATION.md)

## 6. Skalierbarkeit und Zukunftsfähigkeit

Die Anwendung kann containerisiert betrieben werden. Ein externer Artemis-Broker kann Analyseaufgaben an Worker verteilen. Die allgemeine Skalierung der Webanwendung über mehrere Replikate und Hochverfügbarkeit erfordern einen gesonderten Betriebsnachweis. [Betrieb](OPERATIONS_GUIDE.md)

## 7. Sichere, effiziente, vertrauenswürdige Systeme

Die Anwendung unterscheidet READER, USER, ARCHITECT und ADMIN. Berechtigungen für einen konkreten Arbeitsbereich und OAuth-Scopes sind zusätzlich relevant. Die Betriebsfreigabe umfasst die gewählte Authentifizierung, Datenhaltung und Modellanbindung. [Sicherheit](SECURITY.md) · [Bereitstellungscheckliste](DEPLOYMENT_CHECKLIST.md)

## 8. Kooperationsorientiertes Ökosystem

Das öffentliche Repository enthält Quellcode, Build-Anweisungen und Prüfszenarien. Veröffentlichte Release-Artefakte sind einer Version zuzuordnen. [Repository](../../README.md) · [Containerbetrieb](CONTAINER_IMAGE.md)
