"""Validate the PROC-001 PDF and optionally render every full page for editorial review.

Usage: python check_pdf.py architektur.pdf [--render-to DIRECTORY]
Requires PyMuPDF. The human reviewer reads the rendered pages at their actual size.
"""
import argparse
import json
import re
from datetime import datetime, timezone
from pathlib import Path

import fitz

HERE = Path(__file__).resolve().parent


def normalized(value):
    return " ".join(value.split())


def require(condition, message):
    if not condition:
        raise ValueError(message)


def check_pdf(path, render_to=None):
    expected = json.loads((HERE / "expected.json").read_text())
    requirement = normalized((HERE / expected["requirementFile"]).read_text())
    if render_to is not None:
        render_to.mkdir(parents=True, exist_ok=True)
    with fitz.open(path) as pdf:
        created = pdf.metadata.get("creationDate") or ""
        require(re.fullmatch(r"D:\d{14}(?:Z|[+]00'00')", created),
                "PDF creation time with its UTC offset is missing")
        export_minute = datetime.strptime(created[2:16], "%Y%m%d%H%M%S").strftime("%d.%m.%Y, %H:%M UTC")
        require(pdf.metadata.get("creator"), "PDF generator is missing")
        require(pdf.metadata.get("title"), "PDF title is missing")
        require(pdf.metadata.get("author") == expected["exportAccount"], "Wrong PDF export account")
        require(pdf.xref_get_key(pdf.pdf_catalog(), "Lang")[1].startswith("de"),
                "German PDF language declaration missing")
        pages = []
        for number, page in enumerate(pdf, start=1):
            require(abs(page.rect.width - 595.28) < 1 and abs(page.rect.height - 841.89) < 1,
                    f"PROC-001 page {number} has an unexpected paper size or orientation")
            spans = [span for block in page.get_text("dict")["blocks"] if block["type"] == 0
                     for line in block["lines"] for span in line["spans"] if span["text"].strip()]
            require(spans, f"Blank page {number}")
            for span in spans:
                area = fitz.Rect(span["bbox"])
                require(page.rect.contains(area), f"Page {number}: clipped text {span['text']!r}")
            pages.append(normalized(page.get_text()))
            require(f"Seite {number} von {len(pdf)}" in pages[-1], f"Wrong page number on page {number}")
            if number > 1:
                body = [s for s in spans if s["bbox"][1] > 48 and s["bbox"][3] < page.rect.height - 48]
                substantive = [s["text"].strip() for s in body if "(Fortsetzung)" not in s["text"]]
                require(substantive and not substantive[0].startswith("Beleg im Anforderungstext,"),
                        f"Page {number} begins with a detached quote reference")
                require(sum(len(s["text"].strip()) for s in body) > 160,
                        f"Page {number} is an orphan continuation with too little content")
            if number == 1:
                require(any(s["size"] >= 18 for s in spans), "Report title has no print hierarchy")
            if number > 1:
                require(any(s["size"] >= 10 and "Bold" not in s["font"] for s in spans),
                        f"Page {number} lacks legible body text")
            if render_to is not None:
                page.get_pixmap(dpi=125, alpha=False).save(render_to / f"seite-{number:02d}.png")
        require(requirement in pages[0], "Full unabridged original requirement missing on the first page")
        require(f"Erstellt am {export_minute}" in pages[0], "Printed export time differs from PDF metadata")
        all_text = " ".join(pages)
        for value in ("Architektur", expected["exportAccount"], expected["storedBy"],
                      expected["projectKey"], expected["requirementKey"], expected["snapshotId"],
                      "assistant-source-fragments", "Taxonomy", "Teilergebnis"):
            require(value in all_text, f"Missing provenance or status: {value}")
        saved = datetime.fromisoformat(expected["analysisStoredAt"]).astimezone(timezone.utc)
        require(saved.strftime("%d.%m.%Y, %H:%M UTC") in all_text, "Wrong analysis timestamp")
        register = expected["requirementEvidence"]
        require(f'{register["withEvidence"]} von {register["nonblankPassages"]}' in all_text,
                "Wrong number of assessed, nonblank source passages")
        require("Im Entwurf offen " + register["openClause"] in all_text,
                "Open management-approval clause missing or presented as fulfilled")
        require("Prüfhinweise (Fortsetzung) Dokumentherkunft" not in all_text,
                "Obsolete continuation marker on the provenance page")
        for subject, predicate, target in expected["edges"]:
            labels = {"PRODUCES": "erzeugt", "CONSUMES": "nutzt als Eingabe"}
            require(f"{subject} → {target} · {labels[predicate]}" in all_text,
                    f"Missing direction or type of {subject} {predicate} {target}")
        for identifier, node in expected["elements"].items():
            for value in (identifier, node["titleDe"], node["source"], node["reference"]):
                if value:
                    require(normalized(value) in all_text, f"Missing {identifier} field in PDF: {value}")
            if node["source"]:
                position = all_text.index(normalized(node["source"]))
                preceding = re.findall(r"\b(?:BP|IP)-\d{4}\b", all_text[:position])
                require(preceding[-1:] == [identifier], f"Source attributed to wrong element: {identifier}")
        for token in ("Requirement-scoped contribution proposals", "SOURCE_ONLY:", "SOURCE_LIMIT:",
                      "RELATION_SEARCH_PARTIAL:", "Proposed, separately checked against requirement",
                      "LLM_SUPPORTED", "OUTGOING", "VERIFIED", "SOURCE_LIMIT", " | Conditions:",
                      "Target contribution:", "Source contribution:", "Conditions: /", "| Frage:",
                      "Bedingung: | Alternativgruppe:", "Exportinventar -", "\ufffd"):
            require(token not in all_text, f"Internal label, empty field or invalid character in reader text: {token}")
        require("…" not in pages[0] and "..." not in pages[0], "The overview truncates content")
        return pages


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pdf", type=Path)
    parser.add_argument("--render-to", type=Path)
    args = parser.parse_args()
    result = check_pdf(args.pdf, args.render_to)
    print(f"Document, provenance, original requirement and catalogue fields checked on {len(result)} PDF pages.")
