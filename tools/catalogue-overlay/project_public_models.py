#!/usr/bin/env python3
"""Regenerate the redistributable ArchiMate excerpts from exact, local XML originals."""
import argparse
import hashlib
import json
from pathlib import Path
from xml.etree import ElementTree

BASE = Path(__file__).resolve().parents[2] / "taxonomy-knowledge/src/main/resources/catalogue/administration/models"
NS = {"a": "http://www.opengroup.org/xsd/archimate/3.0/"}
TYPE = "{http://www.w3.org/2001/XMLSchema-instance}type"


def name(element):
    return element.findtext("a:name", default="", namespaces=NS)


def indexed(root, path):
    return {entry.attrib["identifier"]: entry for entry in root.findall(path, NS)}


def project(data, original):
    if len(data) != original["size"] or hashlib.sha256(data).hexdigest() != original["sha256"]:
        raise ValueError(f"Source digest or size differs for {original['scheme']}")
    model = ElementTree.fromstring(data)
    if model.attrib["identifier"] != original["modelId"]:
        raise ValueError("Unexpected original model identifier")
    nodes = indexed(model, "a:elements/a:element")
    edges = indexed(model, "a:relationships/a:relationship")
    diagrams = indexed(model, "a:views/a:diagrams/a:view")
    results = []
    for plan in original["selections"]:
        view = diagrams[plan["id"]]
        in_view = {line.get("relationshipRef") for line in view.iterfind(".//a:connection", NS)}
        if not in_view.issuperset(plan["relationships"]):
            raise ValueError(f"Selection contains relationship outside view {plan['id']}")
        selected, endpoints = [], set()
        for key in plan["relationships"]:
            edge = edges[key]
            qualifiers = {attr: edge.attrib[attr] for attr in ("accessType", "isDirected") if attr in edge.attrib}
            if name(edge):
                qualifiers["name"] = name(edge)
            source, target = edge.attrib["source"], edge.attrib["target"]
            selected.append(dict(id=key, type=edge.attrib[TYPE], source=source, target=target, qualifiers=qualifiers))
            endpoints.update((source, target))
        results.append(dict(
            scheme=original["scheme"], externalId=plan["id"], title=name(view), version=original["version"],
            publisher=original["publisher"], jurisdiction=original["jurisdiction"], sourceUri=original["sourceUri"],
            sourceSha256=original["sha256"], terms=plan["terms"],
            nodes=[dict(id=k, type=nodes[k].attrib[TYPE], name=name(nodes[k])) for k in sorted(endpoints)],
            edges=selected))
    return (json.dumps(results, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inputs", type=Path, help="directory containing fitko.xml and gemma.xml")
    parser.add_argument("--output-dir", type=Path, help="write regenerated files here; by default check packaged bytes")
    args = parser.parse_args()
    manifest = json.loads((BASE / "originals.json").read_bytes())
    for source in (s for s in manifest if s["scheme"] in ("FITKO", "GEMMA")):
        stem = source["scheme"].lower()
        payload = project((args.inputs / f"{stem}.xml").read_bytes(), source)
        filename = f"{stem}-views.json"
        if args.output_dir:
            args.output_dir.mkdir(parents=True, exist_ok=True)
            (args.output_dir / filename).write_bytes(payload)
        elif payload != (BASE / filename).read_bytes():
            raise SystemExit(f"Packaged view differs from {filename}")
        print(f"{filename}: {len(source['selections'])} views, model SHA-256 {source['sha256']}")


if __name__ == "__main__":
    main()
