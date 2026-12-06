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


def check_glossary_links(pdf, expected):
    """Verify the clickable area and the words painted at each physical destination."""
    glossary = next((entry[2] - 1 for entry in pdf.get_toc() if entry[1] == "Glossar"), None)
    require(glossary is not None, "Glossary chapter is missing")
    titles = {n["titleDe"]: code for code, n in expected["elements"].items()}
    headings = []
    for title, code in titles.items():
        hits = [(page, rect.y0) for page in range(glossary, len(pdf))
                for rect in pdf[page].search_for(f"{title} · {code}")]
        require(len(hits) == 1, f"Expected a single glossary entry for {code}")
        headings.append((*hits[0], code))
    headings.sort()
    references = {code: set() for code in titles.values()}
    forwards = {code: set() for code in titles.values()}
    source_starts = {1: "Die Beschaffungsstelle", 3: "Es begründet", 4: "Erst die"}
    for number, page in enumerate(pdf):
        for link in page.get_links():
            require(link["kind"] == fitz.LINK_GOTO and 0 <= link["page"] < len(pdf), "Broken internal glossary link")
            dest, point = link["page"], link["to"]
            target = pdf[dest]
            require(page.rect.contains(link["from"]) and target.rect.contains(point), "Off-page glossary link")
            words = target.get_text("words")
            # XYZ coordinates include a small lead-in above and to the left of the text.
            nearby = " ".join(w[4] for w in sorted(words, key=lambda word: word[0])
                              if point.x <= w[0] and point.y + 5 <= w[1] <= point.y + 22)
            title = pdf.xref_get_key(link["xref"], "Contents")[1]
            if number < glossary:
                require(title in titles and f"{title} · {titles[title]}" in nearby,
                        f"Wrong glossary definition for {title} on page {number + 1}")
                forwards[titles[title]].add(number)
                continue
            earlier = [code for sheet, top, code in headings if (sheet, top) < (number, link["from"].y0)]
            require(earlier, f"Backlink outside a glossary entry: {title}")
            code = earlier[-1]
            require(title.endswith(f" · S. {dest + 1}"), f"Wrong printed target page for {title}")
            require(title == normalized(page.get_textbox(link["from"])), f"Incorrect clickable text for {title}")
            label = title.rsplit(" · S.", 1)[0]
            if label == "Architekturübersicht":
                wanted = code
            elif label == "Elementbeschreibung":
                wanted = expected["elements"][code]["titleDe"]
            elif label.startswith("Anforderung, Textstelle "):
                wanted = source_starts[int(label.rsplit(" ", 1)[1])]
            else:
                relation = re.fullmatch(r"(e\d+) · (\S+) → (\S+) · (.+)", label)
                require(relation and code in relation.groups()[1:3], f"Unrelated edge for {code}: {label}")
                wanted = f"{relation[1]} · {relation[2]} → {relation[3]} · {relation[4]}"
            require(nearby.startswith(wanted), f"Incorrect physical target of {code}: {title}: {nearby!r}")
            references[code].add(label)
    passages = {"BP-1101": {3}, "BP-1964": {1, 4}, "IP-1158": {3}, "IP-2070": {3}}
    for code, links in references.items():
        required = {"Architekturübersicht", "Elementbeschreibung"}
        required.update(f"Anforderung, Textstelle {i}" for i in passages[code])
        for i, (a, kind, b) in enumerate(expected["edges"], 1):
            if code in (a, b):
                label = {"CONSUMES": "nutzt als Eingabe", "PRODUCES": "erzeugt"}[kind]
                required.add(f"e{i} · {a} → {b} · {label}")
        require(links == required, f"Missing or unrelated references for {code}: {links}")
        require(len(forwards[code]) >= 2, f"Missing forward link outside diagram for {code}")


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
        check_glossary_links(pdf, expected)
        return pages


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pdf", type=Path)
    parser.add_argument("--render-to", type=Path)
    args = parser.parse_args()
    result = check_pdf(args.pdf, args.render_to)
    print(f"Document, provenance, original requirement and catalogue fields checked on {len(result)} PDF pages.")
