# Installed Archi return regression pair

Verbatim workbench export and Archi 5.10.0 returned XML from CI run 40861589895,
artifact 12891409813. Source commit: `730a22cb5eefbdd8a88d4cf67a67f7b0ffe23356`.

- Artifact archive SHA-256: `6c36e887907bc6691ca4bdefc0cbecae350d45e75dbd4b9da0b729387fa7818d`
- Original XML SHA-256: `79071f0e3f9539da70a9fc0e186224921249c2ca3a362a89367caf84645004d8`
- Returned XML SHA-256: `9f47f84201c342a489d2cd76bd3f11c7db81dd90bc772e7168889e3cfa5ff169`

The actual `ArchitectureSnapshotExportService` produced an authored frozen
projection, then pinned Archi imported/exported it. This is prior installed-product
evidence, not a fresh execution of the changed return importer, live analysis or
human acceptance. The original product comparator recorded 204 transformations.
The new adapter additionally reports declaration-ID rewrites and explicit Diagram
types and retains the original export losses.


## Archi 5.12.0 Unicode reference

An unmodified Archi 5.12.0 imported the then-current `archimate-v4/model.archimate.xml`
fixture, preserved here as `archi-5.12-reference-original.xml`, and exported `archi-5.12-reference-returned.xml` using its command-line
XML exchange application. Two names, belonging to the model and its layered view,
lost their final ASCII space. The five omitted node labels each matched the name
of the referenced element. The original and return digests match the published
[consumer comparison](../../../../../../docs/testing/administrative-architecture/archi-5.12.0.json).

- Official Archi Linux archive SHA-256: `3a5b55cff413b973ea3d065d8b4a5e19d1c460e2aec47dda9c4976613012d387`
- Original XML SHA-256: `bb479bbec77b55f2afc70aa8639d479336b8ebeb69e17f6d02dbcb7f8b605851`
- Returned XML SHA-256: `642bdcbac1bfd1851660889160bc2bc6cb6344072c0f798da33daa69d5dbff5c`


## Current layer colours

On 6 December 2026 the same Archi 5.12.0 command-line XML exchange application
imported the updated `archimate-v4/model.archimate.xml` and wrote
`archi-5.12-layer-colours-returned.xml`. Archi validated its output. The return
review retained the three elements, two directed relationships and two views,
including the original names and layer colours. The test runs against both
independently captured pairs.

- Source XML SHA-256: `88025127fe0a7296ed5a548f8cd749d32dd8e27127ab74fd907a31a3ccd38a48`
- Returned XML SHA-256: `6cd648f8a8859470026759512a84c43149db88615452238fb81c76bed42e1fa5`
