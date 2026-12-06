# Digitale Souveränität

## Souveränitätskriterien

Die Betreiber entscheiden, wo Anforderungsdaten, Suchindex, Git-Historie und Modellserver liegen. Die Anwendung lässt sich lokal betreiben. Beim Einsatz eines externen generativen Anbieters werden die für den Auftrag zusammengestellten Inhalte an dessen Endpunkt übertragen. [KI-Transparenz](AI_TRANSPARENCY.md) · [Datenschutz](DATA_PROTECTION.md)

## openCode-Kompatibilität

Der Anwendungscode steht öffentlich unter der MIT-Lizenz. Zum Prüfen einer Veröffentlichung oder Nachnutzung stehen Build-Anweisungen, Drittanbieterhinweise und die Artefakte der jeweiligen Version zur Verfügung. Die Aufnahme bei openCode ist eine Entscheidung der Plattform. [Lizenz](../../LICENSE) · [Drittanbieterhinweise](../../THIRD-PARTY-NOTICES.md)

## Deutsche Verwaltungscloud (DVC) Kompatibilität

Für eine Bewertung der Deutschen Verwaltungscloud stehen ein Container-Image, ein Helm-Chart, eine Readiness-Probe und Betriebsanleitungen zur Verfügung. Die Anwendung prüft Zugriffe auf Repository und Arbeitsbereich. Ein Betreiber muss Mandantentrennung, Verfügbarkeit und Wiederanlauf für seine Installation nachweisen. Ein externer Artemis-Broker kann Analyseaufgaben an Worker verteilen. [Bereitstellung](DEPLOYMENT_GUIDE.md) · [Repository-Topologie](REPOSITORY_TOPOLOGY.md) · [Betrieb](OPERATIONS_GUIDE.md)

## Nachnutzbarkeit durch Behörden

Oberfläche und Benutzerhilfe stehen auf Deutsch und Englisch bereit. Eine Behörde kann unter anderem Datenbank, lokale Anmeldung oder Keycloak, Modellserver und Arbeitsbereiche konfigurieren. Für die Weitergabe von Modellen gelten die dokumentierten Exportprofile. [Konfiguration](CONFIGURATION_REFERENCE.md) · [Exportgrenzen](FEATURE_MATRIX.md) · [Verwaltungsquellen](VERWALTUNGSINTEGRATION.md)

## Konfiguration für souveränen Betrieb

Für einen abgeschotteten Betrieb Image, Abhängigkeiten und benötigte Modellartefakte vorab bereitstellen. Lokale Suche und Ähnlichkeitsbewertung können vorab provisionierte ONNX-Embeddings mit ausgeschaltetem Download verwenden. Generative Relationsanalyse und Neuformulierung benötigen einen erreichbaren Modellserver, beispielsweise einen eigenen OpenAI-kompatiblen Dienst über `CUSTOM_OPENAI`. Der Betreiber bestimmt Netzwerkzugriffe, Sicherung und Wiederanlauf. Bei gehosteten Modellen ist die vereinbarte Verarbeitung an Endpunkt und Vertrag zu prüfen. [Modellbereitstellung](../testing/multilingual-model-provisioning.md) · [KI-Anbieter](AI_PROVIDERS.md) · [Checkliste](DEPLOYMENT_CHECKLIST.md)

## Deutschland-Stack Architekturprinzipien

Die projektinterne Zuordnung nennt je Prinzip eine implementierte Eigenschaft und die zugehörigen Nachweise. [Deutschland-Stack-Prinzipien](DEUTSCHLAND_STACK_CONFORMITY.md)

## Verwandte Dokumentation

[Sicherheit](SECURITY.md) · [Datenschutz](DATA_PROTECTION.md) · [Barrierefreiheit](ACCESSIBILITY.md) · [Wissenskonservierung](USE_CASE_WISSENSKONSERVIERUNG.md)
