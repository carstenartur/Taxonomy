# Reproducing the published architecture excerpts

The bundled administrative edition includes two FITKO views and two GEMMA views. Their 14 selected relationship occurrences preserve the source model's relationship identity, ArchiMate type, source and target element identities, names and any explicit access or direction qualifiers. Search terms are project-authored. The original views are larger than the selected excerpts. An omitted qualifier stays absent. In particular, the stored endpoint order on an undirected association alone carries no information about transfer direction.

The private EIRA importer projects one selected organisational view from the official EIRA 7.0.0 XML. Its five selected relationships have seven distinct endpoints. Imported references retain the supplied edition, jurisdiction and digest. The Commission's ISA Product License v1.4 applies to the supplied copy and its use. [Publication and licence](https://interoperable-europe.ec.europa.eu/collection/interoperability-architecture-solutions/solution/eira/release/700) · [Attribution and data licences](../../taxonomy-knowledge/src/main/resources/catalogue/administration/models/NOTICE.md)

## Reproduction

Save the exact originals in a local directory outside build output. The importer hashes the unmodified XML bytes, including line endings. A changed publisher export requires a new catalogue edition and an explicit review of the selected view and relationship IDs.

| Local file | Exact publication |
| --- | --- |
| fitko.xml | Extract the single XML member of [FITKO's 25 September 2025 ZIP](https://docs.fitko.de/fit/assets/files/250925_archimate_export-3d2867059cca37195654ab0f67431874.zip). The ZIP SHA-256 is 9b1d865d5bf25067878fa81c9ea15182fd0b6cf598f990663cfc03ec7674de15. |
| gemma.xml | Retain the [GEMMA exchange XML](https://www.gemmaonline.nl/images/gemma/tmp/export/GEMMA.xml) downloaded from the [export listing](https://www.gemmaonline.nl/wiki/DisplayArchiMateExports). The upstream download address follows the latest export. This edition is bound to the 18 November 2026 bytes. |
| eira.xml | For a private EIRA import, obtain the XML through the [European Commission distribution](https://interoperable-europe.ec.europa.eu/collection/interoperability-architecture-solutions/solution/eira/distribution/eira-v700-open-exchange-xml). |

The [selection manifest](../../taxonomy-knowledge/src/main/resources/catalogue/administration/models/originals.json) records the three original byte sizes, digests, model identifiers, selected view membership, original relationship identifiers and retrieval vocabulary. Each node in an excerpt is an endpoint of a selected relationship. The extractor checks that each relationship actually occurs as a connection in its named view, then resolves direction from the underlying model relationship.

From the repository root, run the following Maven check with Java 25. It rebuilds the FITKO and GEMMA files independently from the original XML using a DOM reader and compares the packaged JSON byte for byte. It also checks all three original files through the application's streaming reader. Routine tests exercise the packaged graphs, wrong original bytes, association semantics and a relationship which exists in the model but is absent from its selected view.

```bash
./mvnw -pl taxonomy-knowledge -am test \
  -Dtest=BundledReferenceModelReproductionTest,PublicReferenceModelCatalogueTest \
  -Dsurefire.failIfNoSpecifiedTests=false -Dtaxonomy.reference.originals=/path/to/originals
```

For a check of just the two redistributable files, use `-Dtest=BundledReferenceModelReproductionTest` and `-Dtaxonomy.reference.bundledOriginals=/path/to/originals`. To write copies of the regenerated JSON for review, add `-Dtaxonomy.reference.output=/path/to/output`. The comparison still runs after writing the copies.

## Inspecting a relationship in the application

In **Analyze**, enable live preview, select administrative edition `bundled-2`, and enter `Die Behörde muss den Bescheid zustellen.` Expand the FITKO source, its published model and a relationship. The source and target identifiers refer to elements in the original model. For GEMMA, try `Vorgangsregistrierung über die Zaken API.` The two screenshots show the source cards as rendered by Chromium. [FITKO delivery view](../testing/public-models/screenshots/FITKO.png) · [GEMMA interface view](../testing/public-models/screenshots/GEMMA.png)
