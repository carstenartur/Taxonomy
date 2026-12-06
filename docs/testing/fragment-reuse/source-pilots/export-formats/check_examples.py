"""Check the PROC-001 exports against the original snapshot excerpt in expected.json.

Usage: python check_examples.py DIRECTORY
Dependencies: lxml, openpyxl, PyMuPDF. Pass an extracted copy of examples.zip.
If DIRECTORY/archi/returned.xml exists, also verify an independent Archi round trip.
"""
import base64
import csv
import json
import re
import sys
import zipfile
from pathlib import Path

import fitz
import openpyxl
from lxml import etree, html

HERE = Path(__file__).resolve().parent
OUT = Path(sys.argv[1])
EXPECTED = json.loads((HERE / "expected.json").read_text())
ELEMENTS = EXPECTED["elements"]
EDGES = sorted(tuple(edge) for edge in EXPECTED["edges"])
FIELDS = ("source", "reference", "edition")


def equal(actual, expected, context):
    if actual != expected:
        raise ValueError(f"{context}: {actual!r} != {expected!r}")


def check_elements(values, context):
    equal(sorted(values), sorted(ELEMENTS), context + " element IDs")
    for key, expected in ELEMENTS.items():
        equal(tuple(values[key]), tuple(expected[f] for f in FIELDS), context + " " + key)


def check_edges(edges, context):
    equal(sorted(edges), EDGES, context + " directed edges")


def prop_values(properties, prefix="taxonomy.catalogue"):
    return [properties.get(prefix + name.title()) for name in FIELDS]


def xml_in_zip(archive, member):
    with zipfile.ZipFile(OUT / archive) as package:
        return etree.fromstring(package.read(member))


def archimate(path):
    root = etree.parse(path)
    defs = {d.get("identifier"): d.findtext("{*}name") for d in root.iterfind(".//{*}propertyDefinition")}
    ids, elements = {}, {}
    for node in root.iterfind(".//{*}element"):
        props = {defs[p.get("propertyDefinitionRef")]: p.findtext("{*}value")
                 for p in node.iterfind("./{*}properties/{*}property")}
        key = props["taxonomy.id"]
        ids[node.get("identifier")] = key
        elements[key] = prop_values(props)
        equal(props["taxonomy.catalogueUuid"], ELEMENTS[key]["uuid"], path.name + " UUID")
    check_elements(elements, path.name)
    edges = []
    for edge in root.iterfind(".//{*}relationship"):
        rel = edge.findtext("{*}name")
        equal(edge.get("accessType"), {"CONSUMES": "Read", "PRODUCES": "Write"}[rel], "ArchiMate Access")
        edges.append((ids[edge.get("source")], rel, ids[edge.get("target")]))
    check_edges(edges, path.name)
    overview = next(view for view in root.iterfind(".//{*}view") if view.get("identifier").endswith("6c617965726564"))
    equal(len(overview.findall("{*}node")), len(ELEMENTS), path.name + " overview figures")
    equal(len(overview.findall("{*}connection")), len(EDGES), path.name + " overview connections")


def visio():
    page = xml_in_zip("modell.vsdx", "visio/pages/page1.xml")
    ids, nodes, connectors = {}, {}, {}
    for shape in page.iterfind(".//{*}Shape"):
        props = {}
        for row in shape.iterfind("./{*}Section[@N='Property']/{*}Row"):
            name = bytes.fromhex(row.get("N")[1:]).decode()
            props[name] = row.find("./{*}Cell[@N='Value']").get("V")
        key = props.get("taxonomy.id")
        if key in ELEMENTS:
            ids[shape.get("ID")] = key
            nodes[key] = prop_values(props)
        elif "taxonomy.sourceId" in props:
            connectors[shape.get("ID")] = props
    check_elements(nodes, "Visio shape data")
    edges = []
    for sheet, props in connectors.items():
        glue = {c.get("FromCell"): ids[c.get("ToSheet")] for c in page.iterfind(".//{*}Connect")
                if c.get("FromSheet") == sheet}
        equal(glue, {"BeginX": props["taxonomy.sourceId"], "EndX": props["taxonomy.targetId"]}, "Visio glue")
        edges.append((glue["BeginX"], props["taxonomy.type"], glue["EndX"]))
    check_edges(edges, "Visio")


def reports():
    for prefix, expected_sheets in (("entscheidung", ["Requirement trace"]), ("modell", ["Elemente", "Beziehungen"])):
        with (OUT / (prefix + ".csv")).open(encoding="utf-8-sig", newline="") as source:
            csv_rows = list(csv.DictReader(source))
        book = openpyxl.load_workbook(OUT / (prefix + ".xlsx"), read_only=False, data_only=False)
        equal(book.sheetnames, expected_sheets, prefix + " sheet names")
        xlsx_rows = []
        for sheet in book:
            rows = list(sheet.values)
            xlsx_rows.extend(dict(zip(rows[0], r)) for r in rows[1:])
            if prefix == "modell" and (not sheet.auto_filter.ref or not sheet.freeze_panes):
                raise ValueError(f"{sheet.title}: filter or frozen header missing")
        book.close()
        for fmt, records in (("CSV", csv_rows), ("XLSX", xlsx_rows)):
            name = prefix + "." + fmt
            node_rows = [r for r in records if r["row_kind"] == "architecture_element"]
            equal(len(node_rows), len(ELEMENTS), name + " element rows")
            check_elements({r["id"]: [r.get("catalogue_" + f) or None for f in FIELDS] for r in node_rows}, name)
            check_edges([(r["catalogue_from"], r["relation"], r["catalogue_to"])
                         for r in records if r["row_kind"] == "architecture_relation"], name)
            for row in node_rows:
                equal(row["catalogue_uuid"], ELEMENTS[row["id"]]["uuid"], name + " UUID")
                equal(row["snapshot_id"], EXPECTED["snapshotId"], name + " retained snapshot")
    arch = json.loads((OUT / "entscheidung.json").read_text())["architecture"]["diagram"]
    check_elements({n["id"]: [(n.get("catalogueOrigin") or {}).get(f) for f in FIELDS] for n in arch["nodes"]}, "JSON")
    check_edges([(e["sourceId"], e["relationType"], e["targetId"]) for e in arch["edges"]], "JSON")
    for filename in ("architektur.docx", "entscheidung.docx", "entscheidung.html"):
        if filename.endswith(".docx"):
            doc = xml_in_zip(filename, "word/document.xml")
        else:
            doc = html.parse(OUT / filename).getroot()
            image = next(img for img in doc.iter("img") if all(key in img.get("alt", "") for key in ELEMENTS))
            figure = base64.b64decode(image.get("src").split(",", 1)[1], validate=True)
            with zipfile.ZipFile(OUT / "architektur.docx") as word:
                if figure not in [word.read(path) for path in word.namelist() if path.startswith("word/media/")]:
                    raise ValueError("Architecture DOCX and HTML overview differ")
        rows = [["".join(c.itertext()).strip() for c in r if etree.QName(c).localname in ("tc", "td")]
                for r in doc.iter() if etree.QName(r).localname == "tr"]
        sources = {r[0]: r[1:] for r in rows if len(r) == 4 and r[0] in ELEMENTS
                   and any(key in r[1:] for key in [ELEMENTS["BP-1101"]["reference"], ELEMENTS["BP-1101"]["edition"]])}
        equal(sources, {k: [v[f] for f in FIELDS] for k, v in ELEMENTS.items() if v["source"]}, filename)
        for key, node in ELEMENTS.items():
            if not any(key in row and node["title"] in row for row in rows):
                raise ValueError(f"{filename}: no element inventory for {key}")
        if filename.endswith(".docx"):
            check_edges([(r[1],r[3],r[2]) for r in rows if len(r) == 6 and r[1] in ELEMENTS and r[2] in ELEMENTS], filename)


def figures():
    svg = etree.parse(OUT / "modell.svg")
    evidence = {g.get("data-evidence-id"): "".join(g.itertext())
                for g in svg.xpath('//*[@data-evidence-kind="node"]')}
    equal(set(evidence), set(ELEMENTS), "SVG inventory")
    for code, node in ELEMENTS.items():
        for name in FIELDS:
            if node[name] and re.sub(r"\s+", "", node[name]) not in re.sub(r"\s+", "", evidence[code]):
                raise ValueError(f"SVG: missing {name} for {code}")
    lines = (OUT / "modell.mmd").read_text().splitlines()
    origins = [json.loads(s.split("%% catalogue ", 1)[1]) for s in lines if "%% catalogue " in s]
    by_code = {item["element"]: item["origin"] for item in origins}
    check_elements({k: [by_code.get(k, {}).get(f) for f in FIELDS] for k in ELEMENTS}, "Mermaid embedded origin")
    rel = [json.loads(s.split("%% relationship ", 1)[1]) for s in lines if "%% relationship " in s]
    check_edges([(e["sourceId"], e["relationType"], e["targetId"]) for e in rel], "Mermaid")
    with fitz.open(OUT / "modell.pdf") as pdf:
        texts = [p.get_text() for p in pdf]
    for code in ELEMENTS:
        if code not in texts[0]:
            raise ValueError(f"PDF overview: missing {code}")
    appendix = re.sub(r"\s+", "", "".join(texts[1:]))
    for code, element in ELEMENTS.items():
        for f in FIELDS:
            if element[f] and re.sub(r"\s+", "", element[f]) not in appendix:
                raise ValueError(f"PDF inventory: missing {f} for {code}")


def sparx():
    with zipfile.ZipFile(OUT / "modell.sparx.zip") as package:
        manifest = json.loads(package.read("manifest.json"))
        xmi = etree.fromstring(package.read("architecture.xmi"))
    xmi_nodes = {}
    for tags in xmi.iterfind(".//elements/element/tags"):
        props = {tag.get("name"): tag.get("value") for tag in tags}
        if props.get("taxonomy.sourceId") in ELEMENTS:
            xmi_nodes[props["taxonomy.sourceId"]] = prop_values(props)
    check_elements(xmi_nodes, "Sparx XMI element tags")
    check_elements({v["sourceId"]: prop_values(v["attributes"], "tag:taxonomy.catalogue")
                    for v in manifest["elements"]}, "Sparx handoff")
    check_edges([(e["source"],e["sourceType"],e["target"]) for e in manifest["relations"]], "Sparx handoff")



def structurizr():
    text = (OUT / "modell.dsl").read_text()
    fields = re.compile(r'"(taxonomy\.\w+)" "([^"]*)"')
    elements = {}
    ids = {}
    for local_id, props_text in re.findall(r'(\w+) = element [^\n]+\n\s*properties \{([^}]+)', text):
        props = dict(fields.findall(props_text))
        ids[local_id] = props["taxonomy.id"]
        elements[props["taxonomy.id"]] = prop_values(props)
    check_elements(elements, "Structurizr properties")
    check_edges([(ids[a], rel, ids[b]) for a, b, rel in re.findall(r'(\w+) -> (\w+) "([^"]+)"', text)], "Structurizr")


archimate(OUT / "modell.archimate.xml")
if (OUT / "archi/returned.xml").is_file():
    archimate(OUT / "archi/returned.xml")
visio()
reports()
figures()
sparx()
structurizr()
print("PROC-001 verified: four elements, two directed relations and two original catalogue sources.")
