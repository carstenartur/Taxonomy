"""Compare the bundled structural reference with a local copy of the official ADMBw MDG ZIP."""
import argparse
import gzip
import hashlib
import io
import json
from pathlib import Path
from xml.etree import ElementTree
from zipfile import ZipFile

FIXTURE = Path(__file__).resolve().parents[2] / "taxonomy-sparx-mapping/src/test/resources/admbw/NAFv4-ADMBw-MDG-2026.05.xml.gz"


def structure(xml):
    root = ElementTree.fromstring(xml)
    documentation = root.find("Documentation")
    if documentation is None or documentation.get("version") != "2026.05":
        raise ValueError("Expected the 2026.05 MDG technology")
    # The comparison fixture anonymises only the technology support contact.
    documentation.attrib.pop("supportURI", None)
    return ElementTree.canonicalize(ElementTree.tostring(root, encoding="unicode")).encode()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("official_zip", type=Path)
    args = parser.parse_args()
    archive = args.official_zip.read_bytes()
    if archive.startswith(b"\x1f\x8b"):
        archive = gzip.decompress(archive)
    with ZipFile(io.BytesIO(archive)) as zip_file:
        info = zip_file.getinfo("NAFv4-ADMBw-MDG-2026.05.xml")
        if info.file_size > 4 * 1024 * 1024:
            raise ValueError("Unexpected MDG document size")
        official = zip_file.read(info)
    fixture = gzip.decompress(FIXTURE.read_bytes())
    reference = structure(official)
    equal = reference == structure(fixture)
    print(json.dumps(dict(edition="2026.05", officialSha256=hashlib.sha256(official).hexdigest(),
                          fixtureSha256=hashlib.sha256(fixture).hexdigest(),
                          comparedStructureSha256=hashlib.sha256(reference).hexdigest(),
                          excludedAttribute="MDG.Technology/Documentation/@supportURI", equal=equal), indent=2))
    if not equal:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
