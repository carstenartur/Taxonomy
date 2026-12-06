# Ressourcenbuchung in der Vorschau

Ein isolierter Chromium-Lauf prüfte die deutsche Vorschaukarte für dieselbe Anforderung mit und ohne das Wort „nicht“. Die vollständigen Antworten stammen aus `PreviewRequirementUseCase.preview` mit dem ausgelieferten zweisprachigen C3-Katalog, allen Taxonomiewurzeln und lexikalischer Suche. Der Lauf verwendete das originale Vorschau-Panel, die produktiven JavaScript-Dateien und die deutschen Übersetzungen. Ein lokaler Adapter lieferte die aufgezeichneten Antworten. Anmeldung und Anbindung an den nativen Server lagen außerhalb dieses Laufs.

| Originalaussage | Ergebnis der Karte | Geprüfte Bedienung |
|---|---|---|
| Im Kalender wird das Gerät für die Messung verbindlich gebucht. | Zur Prüfung vorgeschlagen. Drei C3-Kandidaten für Kalender, Ressource und verbindliche Buchung. | Die Schaltfläche markierte die genaue Buchungsaussage im Eingabefeld. Chromium lud das angebotene ArchiMate-XML über den Anwendungspfad `/taxonomy` herunter. Der Inhalt stimmte bytegenau mit der ausgelieferten Datei überein. |
| Im Kalender wird das Gerät für die Messung nicht verbindlich gebucht. | Erforderlicher Schritt verneint. Als belegter Einzelkandidat blieb die Kalenderanwendung sichtbar. | Die Schaltfläche markierte die verneinte Buchungsaussage. Die ausgeschlossene Karte enthielt keinen Downloadlink. |

![Vorschau der bestätigten Buchung mit Quelltext, drei C3-Kandidaten und XML-Download](confirmed.webp)

![Vorschau der verneinten Buchung mit Quelltext und einzeln belegter Kalenderanwendung](withdrawn.webp)

[Browserfassung, unveränderte Eingaben, Antwortprüfsummen, Textauswahl und Downloadprüfung](browser-evidence.json)
