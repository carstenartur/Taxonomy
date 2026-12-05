"""Compare a delivered Open Exchange XML model to a consumer's re-export."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
from xml.etree import ElementTree as ET

NS = "{http://www.opengroup.org/xsd/archimate/3.0/}"
TYPE = "{http://www.w3.org/2001/XMLSchema-instance}type"
FIELDS = {"element": ("identifier", TYPE), "relationship": ("identifier", TYPE, "source", "target"),
          "view": ("identifier",), "node": ("identifier", "elementRef"),
          "connection": ("identifier", "relationshipRef", "source", "target")}


def records(path):
    content = path.read_bytes()
    root = ET.fromstring(content)
    if root.tag != NS + "model":
        raise ValueError(f"Expected an ArchiMate exchange model in {path}")
    names = {key.get("identifier"): key.findtext(NS + "name") for key in root.iter(NS + "propertyDefinition")}
    groups = {tag: Counter(tuple(item.get(field, "") for field in fields) for item in root.iter(NS + tag))
              for tag, fields in FIELDS.items()}
    values = Counter()
    for owner in root.iter():
        for prop in owner.findall(NS + "properties/" + NS + "property"):
            for value in prop.findall(NS + "value"):
                values[(owner.get("identifier"), names.get(prop.get("propertyDefinitionRef")), value.text or "")] += 1
    groups["propertyValue"] = values
    aligned = Counter()
    for (owner, key, value), count in values.items():
        aligned[(owner, key, "".join(value.split()))] += count
    groups["propertyValueIgnoringWhitespace"] = aligned
    return hashlib.sha256(content).hexdigest(), groups


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("consumer_output", type=Path)
    parser.add_argument("--require-lossless", action="store_true")
    args = parser.parse_args()
    first_hash, first = records(args.input)
    second_hash, second = records(args.consumer_output)
    comparison = {}
    for kind in first:
        comparison[kind] = {"input": first[kind].total(), "output": second[kind].total(),
                            "missing": (first[kind] - second[kind]).total(), "added": (second[kind] - first[kind]).total()}
    print(json.dumps({"inputSha256": first_hash, "consumerOutputSha256": second_hash, "comparison": comparison}, indent=2))
    if args.require_lossless and any(group["missing"] or group["added"] for group in comparison.values()):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
