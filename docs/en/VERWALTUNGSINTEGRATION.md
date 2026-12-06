# Public administration sources

Taxonomy can use administrative reference data alongside a requirement. A source match records which external entry may be relevant. The architecture still needs evidence for the proposed C3 elements and relationships.

## FIM Service Catalog Import

1. Open **Administrative sources** in the analysis view. The initial selection is **Off**. Select the bundled edition to browse by administrative level, scheme and kind. The collection includes municipal, state, federal and European examples.
2. To use your own FIM edition, select a writable private workspace and branch. An architect with import permission can upload FIM Portal JSON for a service description, process or reusable field. The importer accepts an individual object or an `items` page. It stores the submitted bytes’ SHA-256 and returns an immutable revision.
3. Select the edition for preview or analysis. Inspect the external identifier, version, responsibilities and source link alongside any matches. Subsequent imports update the collection in that workspace. Earlier revisions remain available.
4. In a project, open the saved analysis and export its decision report. HTML and Word include the administrative sources section. JSON, CSV and XLSX retain the selected edition and its matches, including a selection with zero matches. Importing a file alone creates neither a requirement nor an analysis job.

The import accepts up to 2 MiB per file, 200 records per page and 1,000 distinct records per workspace. It matches locally against a selected edition. For the supported FIM representations, permission scopes, REST routes and sample files, see [Administrative sources](../features/ADMINISTRATIVE_SOURCES.md).

## Administrative Regulation Parser

For a regulation or specification in PDF or DOCX, open **Document Import**. The rule-based parser offers candidate passages for review. Optional generative extraction and mapping use the configured model provider. A project import lets reviewers retain accepted requirements with their document version and source fragments. [Document import and provenance](DOCUMENT_IMPORT.md) · [Project workflow](PROJECT_REQUIREMENT_PORTFOLIO.md#portfolio-import)

## 115 Knowledge Base Connection

A connector that queries or synchronizes the 115 knowledge base is a proposed integration. The current full-text, semantic and hybrid searches operate on their configured indexes.

## XÖV Schema Mapping

Automatic mapping of XÖV message schemas to architecture elements is a proposed integration. The supported FIM JSON import deals with administrative reference metadata. [Framework import profiles](FRAMEWORK_IMPORT.md)
