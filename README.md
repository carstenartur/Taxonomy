# Taxonomy Architecture Analyzer

[![CI/CD](https://github.com/carstenartur/Taxonomy/actions/workflows/ci-cd.yml/badge.svg?branch=main)](https://github.com/carstenartur/Taxonomy/actions/workflows/ci-cd.yml)
[![Coverage](https://img.shields.io/endpoint?url=https://carstenartur.github.io/Taxonomy/coverage/badge.json)](https://carstenartur.github.io/Taxonomy/coverage/)
[![Tests](https://img.shields.io/endpoint?url=https://carstenartur.github.io/Taxonomy/tests/badge.json)](https://carstenartur.github.io/Taxonomy/tests/surefire-report.html)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![SBOM](https://img.shields.io/badge/SBOM-CycloneDX-informational?logo=owasp&style=flat)](https://github.com/carstenartur/Taxonomy/dependency-graph/sbom)
[![DOI](https://zenodo.org/badge/1172765819.svg)](https://zenodo.org/badge/latestdoi/1172765819)
[![GitHub release](https://img.shields.io/github/v/release/carstenartur/Taxonomy?style=flat-square)](https://github.com/carstenartur/Taxonomy/releases/latest)

[Deutsche Übersicht](README.de.md) · [English user guide](docs/en/USER_GUIDE.md)

**Turn requirements and source documents into reviewable architecture proposals for planning and procurement, with AI assistance and human control.**

Taxonomy Architecture Analyzer uses hierarchical AI-assisted analysis to turn
requirements, regulations and source documents into reviewable architecture
proposals. It traverses the C3 catalogue, records scores and evidence, and
proposes elements and directed relations across architecture layers. Reviewers
can adopt a saved analysis into an editable working copy and maintain the
architecture with an auditable history and explicit Git checkpoints.

Taxonomy is intended for planning and procurement in federal, state and local
public administration and in larger enterprises worldwide. It helps make needs,
components, relationships and responsibilities explicit so that participants can
review a shared model and retain the reasons for changes.

This README describes the development version on `main` (currently `1.5.4-SNAPSHOT`). For a released installation,
use the [published assets](https://github.com/carstenartur/Taxonomy/releases/latest)
and the documentation for its tag.

## Explore an architecture example

| What would you like to see? | Where to start |
| --- | --- |
| Read a requirement alongside the result | In the [sealed-sample case](docs/testing/cross-sector-acceptance/source-process/README.md), the report identifies all three handoffs in the original text, including the alternative return to the supplier. The saved architecture contains zero C3 elements and zero verified relationships. |
| Inspect a model | [Flood information and subscriptions](#requirement-based-architecture-example) traces a published warning through subscriptions, delivery channels, routing and audit. The saved partial result contains 50 nodes and 36 directed relationships. |
| Try the workflow | [Working-time recording](docs/en/EXAMPLES.md#working-time-demo) starts from one sentence. Enter `produktdemo` in the analysis field to see how five decisions change the architecture with replayed model replies. |
| Compare administrative requirements | Inspect the Hannover and waiting-list controls, the four catalogue and fragment settings, and the editable download in the [acceptance report](docs/testing/administrative-architecture/README.md). |
| Follow an architecture delivery | [Training portal](docs/features/admbw-conformance-de.md#bildfolge-zum-ausbildungsportal) shows six screenshots from an open audit-access question to a C1–S1 delivery view. Its four elements are a selection from a 40-element checkpoint. |

[Fallbeispiele auf Deutsch](docs/de/EXAMPLES.md#architecture-case-studies) · [Case studies in English](docs/en/EXAMPLES.md#architecture-case-studies)

## Why use Taxonomy?

Taxonomy connects architecture prototyping with **requirement clarification**:
inspect a proposed architecture, work through evidence-linked decision questions,
review a separate wording proposal, and explicitly adopt a new requirement draft.
A separately requested analysis can then use that draft and its inherited decisions.
The original text and earlier analysis remain available; generated wording is not
silently treated as an approved requirement or an accepted architecture change.

The value is the connected workflow, not a claim that AI, Git, or diagrams are
exclusive to this product:

- **Clarify the need:** bottom-up formulations and cross-taxonomy review connect
  wording and decision questions to the selected architecture evidence.
- **Retain the reasons:** saved proposals and historical exports retain the source,
  snapshot and decisions used at that time instead of reinterpreting them against
  today's catalogue.
- **Control the work:** choose taxonomy roots and full or taxonomies-only analysis;
  distinguish completed, excluded and unresolved work, and reuse validated answers
  when resuming a compatible run.

Start with the browser workflows in the [English user guide](docs/en/USER_GUIDE.md)
or [German user guide](docs/de/USER_GUIDE.md). The [reformulation contract](docs/features/requirement-reformulation.md)
and [verification boundaries](docs/testing/requirement-reformulation.md) describe
what is implemented and what has not been established by live-model evaluation.

## Planning and procurement

Procurement brings together people who understand different parts of a need.
Taxonomy aims to make their assumptions, dependencies and open questions visible
before those details become difficult or expensive to change.

| Planning question | How the workbench helps |
|---|---|
| What do we need, and what remains unclear? | Retains requirements and source evidence, proposes clarification questions and keeps adopted wording as a separate version |
| Which parts must work together? | Makes proposed components and relationships inspectable in a shared architecture model |
| Which roles and responsibilities need agreement? | Places business roles, processes and recorded ownership alongside the affected elements for human review |
| Why was the plan changed? | Keeps reviewed proposals, decisions, model history and contextual exports available for later work |

The intended scope includes goods, services and organizational changes, such as
vehicle procurement, building operations or shared services. These are possible
application domains, not claims of completed field trials. The current analysis
uses the C3 catalogue and its capabilities, roles, processes, information,
applications and services; each new domain needs suitable concepts and reviewed
mappings. Existing IT-oriented examples demonstrate particular workflows rather
than defining the project's audience.

The expected benefits are less duplicated clarification, earlier discovery of
gaps, better coordination and more understandable decisions. Effects on costs,
processing time and public accountability still need evaluation in actual use.
External-system connections can add current-state data; development and initial
evaluation can also use entered requirements and public or authored examples.

See the concepts guide in [English](docs/en/CONCEPTS.md#planning-procurement-and-architecture)
or [German](docs/de/CONCEPTS.md#planung-beschaffung-und-architektur) for the
relationship between requirements, projects and enduring architecture models.

## What the application provides

| Capability | Description |
|---|---|
| Rapid architecture prototyping | Proposes C3 elements and directed relations where the analysis finds supporting evidence. Review the saved architecture together with open obligations and alternatives. A completed search can produce an empty model. |
| Working with a small language model | Follow a service continuity example from finding existing components and testing dependencies to reviewing a change on the target branch. [Step-by-step guide in German](docs/de/ARCHITEKTUR_IN_SCHRITTEN.md) |
| Catalogue relationship suggestions | The standard catalogue includes 535 directed hypotheses for the live preview without a model endpoint. Inspect the catalogue evidence, rationale and applicability condition before submitting a proposal for project review. [Shipped selection](docs/dev/PREPARED_CATALOGUE_RELATIONS.md#relationships-available-on-a-fresh-installation) |
| Reusable architecture fragments | The optional local preview matches twelve versioned C3 patterns. Jump to the exact role in the original text or download its editable ArchiMate reference view. Review the proposed catalogue elements against the project. The [test dossier](docs/testing/fragment-reuse/README.md) includes withdrawn steps, timing measurements and an Archi exchange check. |
| Hierarchical analysis trace | Preserves assessed roots, intermediate nodes, leaves, paths and rationales; unvisited or unselected nodes are not negative findings |
| Selectable analysis and recovery | Select roots and FULL/TAXONOMIES_ONLY mode; retain scope, completed work and validated answers during compatible continuation |
| Architecture workbench | Adopt a saved analysis into a working copy with its source provenance, or preview a new element, its directed relation and its requirement allocation together and save them in one Git checkpoint. [Change-set guide](docs/en/ARCHITECTURE_EDITOR.md#architecture-change-set) |
| Traceable source import | Extracts bounded candidates from PDF and DOCX sources and links accepted requirements to source versions and fragments |
| Administrative references | Select a bundled edition or import supported FIM Portal JSON into a writable private workspace. Inspect the source, identifier and version alongside preview, analysis and decision report. [Administrative sources](docs/en/VERWALTUNGSINTEGRATION.md) |
| Project coverage | The requirement–taxonomy and requirement–solution matrices also list requirements with no mapping. Open a requirement in context to inspect the evidence behind a recorded value or follow up a gap. [Portfolio guide](docs/en/PROJECT_REQUIREMENT_PORTFOLIO.md) |
| Requirement reuse review | Compare incoming text with existing requirements and, when no project is selected, with architecture elements and directed relations. Inspect the quoted evidence before choosing how to save the requirement. [Intake guide](docs/en/PROJECT_REQUIREMENT_PORTFOLIO.md#requirement-intake) |
| Requirement reformulation | Produces a saved wording proposal with traceable decision questions, explicit draft adoption and historical JSON/Markdown/HTML/DOCX exports; see the [workflow](docs/features/requirement-reformulation.md) and [verification boundaries](docs/testing/requirement-reformulation.md) |
| Versioned architecture DSL | Keeps explicit JGit checkpoints and a separate durable journal for editor operations, with branches, diffs, merges, reverts and selective transfer |
| Shared editing | Owners can share a working copy with authorized repository contributors. Participants work on the same revisions and can undo their own operations |
| Search and navigation | Full-text and optional local ONNX semantic search link result selection to Graph Explorer. Work areas share navigation and link to their in-app help |
| Architecture diagrams | Explore the model with reversible focus and export SVG, vector PDF or the experimental bounded Visio 2012 subset. Microsoft Visio desktop certification is pending. Decision trees support A0 and A1 browser printing and one sheet per subtaxonomy. See the [diagram and print guide](docs/en/USER_GUIDE.md#taxonomy-view-decision) and [Visio export details](docs/en/USER_GUIDE.md#experimental-visio-2012-vsdx-subset) |
| Decision reports | Produce Word, HTML and JSON decision reports and CSV/XLSX evidence tables. The version 7 source register records supported handoffs and conditions with positions in the original requirement. See the illustrated guide ([English](docs/en/USER_GUIDE.md#configurable-decision-report), [Deutsch](docs/de/USER_GUIDE.md#configurable-decision-report)) and [scope and format contracts](docs/testing/contextual-exports.md) |
| Reviewed tool exchange | Exchange selected content through ArchiMate or Sparx XMI. The optional Sparx plugin reads QEA snapshots and writes reviewed copies of a supplied empty template or previously imported project. Licensed EA/MDG acceptance remains outstanding for the [documented profile](docs/features/sparx-integration.md) |
| Inventory and variants | Compares saved analyses with scoped product and inventory evidence. Reviewers can compare existing project solutions and retain their selection reasons |
| ADMBw delivery preparation | Assesses selected C1–S1 and R7 rules for an exact Git checkpoint under FFFmLV 2.0. The JSON assessment includes modeling data, findings and outstanding reviews. Native EA/MDG acceptance has its own evidence requirements in the [delivery guide](docs/features/admbw-conformance-de.md) |
| Pluggable AI | Use a configured generative provider for relation assessment and reformulation. Local ONNX embeddings support search and scoring. Administrators can customise shared instructions in the [prompt editor](docs/en/AI_PROVIDERS.md#prompt-template-editor). |

## Typical workflow

```mermaid
flowchart LR
    A[Requirement or source document] --> B[Candidate extraction]
    B --> C[AI-assisted hierarchical analysis]
    C --> D[Architecture prototype]
    D --> E[Human architecture review and refinement]
    E --> F[Explicit versioned architecture change]
    F --> G[Diagram, report, or data export]
    D --> H[Separate wording proposal and decision questions]
    H --> I[Human answers, edits and adoption review]
    I --> J[Explicit adoption as a new requirement draft]
    J -->|separately request a new analysis| C
```

AI-generated scores, relations, and architecture prototypes are proposals, not authoritative decisions. Users remain responsible for reviewing rationales, source mappings, and model content before accepting them.

A reviewer chooses when to adopt a draft and when to run another analysis. To
judge the architecture, compare each required path with the saved elements,
directed relations and quoted evidence. In the [calibration case](docs/testing/cross-sector-acceptance/kalibrierung.md),
the job returned `SUCCESS` after all 96 search tasks. It produced zero elements
and zero relationships. Independent review confirmed one of six individual obligations. The
requirement explicitly left the transmission method open. The main and exception
paths still needed design work. The [job-centre case](docs/testing/cross-sector-acceptance/pruefprotokoll.md)
shows how to decide whether to retry or skip a provider call with uncertain outcome
after a memory pause.

## Requirement-based architecture example

The **Flood information and subscriptions** scenario starts with a public view of
published warnings and observations, area subscriptions, SMS/phone/email delivery,
account management and visible data freshness. Its explicitly added test assumption
requires durable delivery work, idempotent retries, protection and an audit trail.

The following focus view selects actual directed relationships from the
[captured architecture snapshot](taxonomy-tooling/src/test/resources/scenario-documents/complete-flood-v1/architecture.json.gz).
Functional labels are shortened for readability; catalogue IDs, relation types and
directions are retained. It is an editorial view of saved output, not a new analysis
or the complete graph.

```mermaid
flowchart TD
    UA_1580["Public flood-information view (UA-1580)"]
    IP_2130["Published warning information (IP-2130)"]
    BP_1535["Information dissemination (BP-1535)"]
    CO_1048["SMS access (CO-1048)"]
    CO_1066["Voice access (CO-1066)"]
    CR_1037["Email messaging (CR-1037)"]
    CR_1098["Delivery routing (CR-1098)"]
    CR_1097["Delivery queue (CR-1097)"]
    CR_1198["Delivery audit (CR-1198)"]
    UA_1580 -->|CONSUMES| IP_2130
    UA_1580 -->|SUPPORTS| BP_1535
    BP_1535 -->|CONSUMES| IP_2130
    CO_1048 -->|SUPPORTS| BP_1535
    CO_1066 -->|SUPPORTS| BP_1535
    CR_1037 -->|SUPPORTS| BP_1535
    BP_1535 -->|USES| CR_1098
    BP_1535 -->|USES| CR_1097
    BP_1535 -->|USES| CR_1198
```

The saved evidence separates the public-reading, subscriber-delivery and
reliable-delivery contributions of `BP-1535`. The application reads existing warning
information; the delivery process uses routing, queueing and audit services, while
the selected channels support delivery. Queue durability and idempotency are
explicit requirements in the evidence, not properties proved by the queue's name.

The captured result, dated **19 October 2026**, has **50 displayed nodes and 36
relationships** and remains **PARTIAL**. One unresolved question asks whether the
incoming F5 observation batch is already a Recognized Environmental Picture or its
product identity is unspecified. Optional choices and open dependencies remain
inspectable in the full evidence.

**Evidence boundary:** the application pipeline produced the saved snapshot using
authored model HTTP responses. These are not responses captured from a live model.
The [run receipt](taxonomy-tooling/src/test/resources/scenario-documents/complete-flood-v1/run.json.gz)
records the source revision and mock boundary. This example demonstrates retained
functional architecture and traceability, not a new CI pass, live-model quality or
an approved physical implementation.

Follow the worked example in [English](docs/en/EXAMPLES.md#1-requirement--architecture)
or [German](docs/de/EXAMPLES.md#1-anforderung--architektur). The
[scenario guide](docs/testing/scenario-acceptance.md) explains reproduction and
acceptance; the [independent reference](docs/qa/scenario-reference-review.md)
explains required functions, permitted additions and open decisions.

For a pilot at a public authority or company, the
[acceptance playbook (German)](docs/testing/reference-architecture-playbook.md#organisationsabnahme)
follows an organization's own requirement from entry through independent review
and opening the actual files in the recipient's tools. It includes public-sector
and commercial cases, an optional email route and the evidence needed for a
scoped pilot or a [production decision](docs/en/DEPLOYMENT_CHECKLIST.md#sign-off).

The [versioned architecture-quality corpus](docs/testing/architecture-quality-corpus.md)
adds independent cases for alternatives, incomplete and contradictory requirements,
updates to existing elements, and models that need no additions. It reports missing
obligations, unsupported additions and uncertainty separately.

<details>
<summary>Earlier hospital exporter fixture</summary>

### Architecture Impact Showcase

This deterministic hospital fixture supplies hand-authored scores and catalogue
seed relations to the architecture-view and Mermaid export pipeline. It makes no
LLM call and exercises the earlier score/propagation path. The current default
analysis builds its view from requirement-scoped relationship evidence instead.
The existing drift test continues to compare the block below with exporter output;
it does not measure model quality or the newer analysis path.

```mermaid
flowchart TD
    accDescr: Glossary: CP-1023 · Communication and Information System Capabilities · Catalogue description: The Communication and Information System (CIS) capabilities represent the ability to provide the systems, networks and protocols that enable secure, reliable, and efficient flow of information across all domains in support to forces, activities and missions. These capabilities encompass a wide range of functions, including voice, data, and video communications, intelligence sharing, command and control, and cybersecurity measures. They integrate hardware such as satellites, radio networks, and data centers with software applications and encryption techniques to ensure confidentiality, integrity, and availability of critical information.   Effective CIS are essential for maintaining situational awareness, coordinating operational efforts, and supporting decision-making in complex, dynamic, and often contested environments, ultimately enhancing combat effectiveness, interoperability, and mission success. | CO-1011 · Communications Access Services · Catalogue description: The Communications Access Services provide functions to manage end-to-end connectivity of communications or computing devices. The services can be interfaced directly to Transmission Services (e.g. in the case of personal communications systems) or to Transport Services, which in turn interact with Transmission Services for the actual physical transport. Because they are defined end-to-end, in a comms service map, the same Access Services block can be found at both ends of the link, and will often (but not necessarily) be implemented and managed by the same service provider.   Furthermore, these services correspond to customer-facing communications services and as such, they can also be referred to as Subscriber Services, or Customer-Edge (CE) Services. In most cases, they involve the direct connection of hosts or end-user devices that interface the service on a given layer of the communications stack. | CR-1047 · Infrastructure Services · Catalogue description: The Infrastructure Services provide functions to host infrastructure services in a distributed and/or federated environment in support of operations and exercises. They include computing, storage and high-level networking services that can be used as the basis for data centre or cloud computing implementations. The services are aligned with &quot;Infrastructure as a Service&quot; (IaaS) concepts that are used and promoted by industry today as part of their cloud computing developments. | UA-1574 · Unified Communication Applications · Catalogue description: The Unified Communication Applications enable users to integrate various forms of digital communication and messaging, the channels used and the information types supported, into a consolidated, coherent and interoperable application. This provides users with a single-point-of-entry and consistent interface to facilitate more efficient and effective communication, collaboration and management of communication services, functionality and messaging between users across a digital network. | BP-1490 · Health Services · Catalogue description: The processes for Health Services describe the activities to ensure that the organization has robust health policy and services in place to enable delivery of routine (non-operational) functions. | CO-1050 · Transit Services · Catalogue description: The Transit Services provide functions to connect IP based Transport Services together, Frame Transport Services together and TDM Transport Services together, either point to point, point to multipoint or multipoint to multipoint over metro and wide area networks. They involve the interaction of different transmission bearers of the same or different types at different nodes. These routing or switching nodes can be on the terrestrial communications segment, a terrestrial wireless segment or even the SATCOM space segment (e.g. carrier, frame or packet switching occurring on a regenerative transponder onboard the satellite payload).  Communications equipment deployed for these services (e.g. routers, switches, radio relays, SATCOM transponders, etc.) may operate at different points across the core of the network. The services support standalone routing or switching elements (i.e. without attached Communications Access Services) and only connect to Transmission Services (one or more services, when routing/switching across different bearers is involved), or connect with Communications Access Services to Packet-, Frame- and Circuit-based Transport Services. Nonetheless, these services are not concerned with emulated Communications Access Services or Packet-, Frame- and Circuit-based Transport Services, by virtue of the single-hop end-to-end nature of the tunnelling mechanisms supporting the virtualization of protocols over higher-layer protocols.  The services are closely associated with WAN routing/switching topologies (point-to-multipoint, mesh of point-to-point links or multipoint-to-multipoint). The topology is defined when the Transit Services are specified and will form part of the Service Level Specification (SLS).
    subgraph Capabilities["🔵 Capabilities"]
    %% glossary {"element":"CP-1023","term":{"nameEn":"Communication and Information System Capabilities","nameDe":"Fähigkeiten im Bereich der Kommunikations- und Informationssysteme","descriptionEn":"The Communication and Information System (CIS) capabilities represent the ability to provide the systems, networks and protocols that enable secure, reliable, and efficient flow of information across all domains in support to forces, activities and missions. These capabilities encompass a wide range of functions, including voice, data, and video communications, intelligence sharing, command and control, and cybersecurity measures. They integrate hardware such as satellites, radio networks, and data centers with software applications and encryption techniques to ensure confidentiality, integrity, and availability of critical information. \n\nEffective CIS are essential for maintaining situational awareness, coordinating operational efforts, and supporting decision-making in complex, dynamic, and often contested environments, ultimately enhancing combat effectiveness, interoperability, and mission success.","descriptionDe":"Die Fähigkeiten im Bereich der Kommunikations- und Informationssysteme (CIS) umfassen die Bereitstellung von Systemen, Netzen und Protokollen, die einen sicheren, zuverlässigen und effizienten Informationsfluss über alle Domänen hinweg für Kräfte, Tätigkeiten und Aufträge ermöglichen. Dazu zählen Sprach-, Daten- und Videokommunikation, der Austausch nachrichtendienstlicher Erkenntnisse, Führung und Steuerung sowie Cybersicherheitsmaßnahmen. Hardware wie Satelliten, Funknetze und Rechenzentren wird mit Softwareanwendungen und Verschlüsselungsverfahren verbunden, um die Vertraulichkeit, Integrität und Verfügbarkeit kritischer Informationen zu gewährleisten.\n\nLeistungsfähige Kommunikations- und Informationssysteme sind wesentlich, um in komplexen, dynamischen und häufig umkämpften Umgebungen ein aktuelles Lageverständnis zu erhalten, Einsatzmaßnahmen zu koordinieren und Entscheidungen zu unterstützen. Dadurch verbessern sie die Wirksamkeit im Einsatz und die Interoperabilität und tragen zur Auftragserfüllung bei."}}
    %% catalogue {"element":"CP-1023","origin":{"reference":"Bi-SC Capability Hierarchy"}}
        CP_1023(["Communication and Information System Ca…<br/>★ ⚠ 85%<br/>Ref. Bi-SC Capability Hierarchy"])
    end
    class Capabilities diagramLayer
    subgraph Business_Roles["🟢 Roles"]
        BR["Business Roles<br/>60.75%"]
    end
    class Business_Roles diagramLayer
    subgraph Business_Processes["🟢 Processes"]
    %% glossary {"element":"BP-1490","term":{"nameEn":"Health Services","nameDe":"Gesundheitsdienste","descriptionEn":"The processes for Health Services describe the activities to ensure that the organization has robust health policy and services in place to enable delivery of routine (non-operational) functions.","descriptionDe":"Die Prozesse für Gesundheitsdienste beschreiben die Aktivitäten, um sicherzustellen, dass die Organisation über eine robuste Gesundheitspolitik und Dienstleistungen verfügt, um die Bereitstellung von Routinefunktionen (nicht-operative) zu ermöglichen."}}
    %% catalogue {"element":"BP-1490","origin":{"source":"AJP-4.10, 2.3"}}
        BP_1490["Health Services<br/>58%<br/>Source: AJP-4.10, 2.3"]
    end
    class Business_Processes diagramLayer
    subgraph Core_Services["🟠 Core Services"]
    %% glossary {"element":"CR-1047","term":{"nameEn":"Infrastructure Services","nameDe":"Infrastrukturdienste","descriptionEn":"The Infrastructure Services provide functions to host infrastructure services in a distributed and/or federated environment in support of operations and exercises. They include computing, storage and high-level networking services that can be used as the basis for data centre or cloud computing implementations. The services are aligned with \"Infrastructure as a Service\" (IaaS) concepts that are used and promoted by industry today as part of their cloud computing developments.","descriptionDe":"Infrastrukturdienste stellen Betriebsumgebungen für Infrastruktur in verteilten oder föderierten Umgebungen zur Unterstützung von Einsätzen und Übungen bereit. Dazu gehören Rechenleistung, Speicher und übergeordnete Netzwerkdienste, auf denen Rechenzentrums- oder Cloud-Lösungen aufbauen können. Die Dienste folgen dem in der Industrie für Cloud-Computing eingesetzten Konzept „Infrastructure as a Service“ (IaaS)."}}
    %% catalogue {"element":"CR-1047","origin":{"reference":"AC/322-D(2009)0027"}}
        CR_1047(["Infrastructure Services<br/>★ 75%<br/>Ref. AC/322-D(2009)0027"])
    end
    class Core_Services diagramLayer
    subgraph COI_Services["🟠 COI Services"]
        CI["COI Services<br/>73.6%"]
    end
    class COI_Services diagramLayer
    subgraph User_Applications["🟣 Applications"]
    %% glossary {"element":"UA-1574","term":{"nameEn":"Unified Communication Applications","nameDe":"Anwendungen für einheitliche Kommunikationslösungen","descriptionEn":"The Unified Communication Applications enable users to integrate various forms of digital communication and messaging, the channels used and the information types supported, into a consolidated, coherent and interoperable application. This provides users with a single-point-of-entry and consistent interface to facilitate more efficient and effective communication, collaboration and management of communication services, functionality and messaging between users across a digital network.","descriptionDe":"Die Anwendungen für einheitliche Kommunikationslösungen ermöglichen es den Nutzern, verschiedene Formen der digitalen Kommunikation und Messaging, die verwendeten Kanäle und die unterstützten Informationstypen in eine konsolidierte, kohärente und interoperable Anwendung zu integrieren. Dadurch erhalten sie eine einheitliche Zugangsstelle und eine konsistente Schnittstelle, um eine effizientere und effektivere Kommunikation, Zusammenarbeit und Verwaltung von Kommunikationsdiensten, Funktionalität und Messaging zwischen Nutzern über ein digitales Netzwerk hinweg zu ermöglichen."}}
    %% catalogue {"element":"UA-1574","origin":{"reference":"2011"}}
        UA_1574["Unified Communication Applications<br/>62%<br/>Ref. 2011"]
    end
    class User_Applications diagramLayer
    subgraph Communications_Services["🔴 Communications"]
    %% glossary {"element":"CO-1011","term":{"nameEn":"Communications Access Services","nameDe":"Kommunikationszugangsdienste","descriptionEn":"The Communications Access Services provide functions to manage end-to-end connectivity of communications or computing devices. The services can be interfaced directly to Transmission Services (e.g. in the case of personal communications systems) or to Transport Services, which in turn interact with Transmission Services for the actual physical transport. Because they are defined end-to-end, in a comms service map, the same Access Services block can be found at both ends of the link, and will often (but not necessarily) be implemented and managed by the same service provider. \n\nFurthermore, these services correspond to customer-facing communications services and as such, they can also be referred to as Subscriber Services, or Customer-Edge (CE) Services. In most cases, they involve the direct connection of hosts or end-user devices that interface the service on a given layer of the communications stack.","descriptionDe":"Kommunikationszugangsdienste verwalten die durchgängige Verbindung von Kommunikations- oder Datenverarbeitungsgeräten. Ein Zugangsdienst kann unmittelbar an Übertragungsdienste angebunden sein, etwa bei persönlichen Kommunikationssystemen. Er kann auch an Transportdienste angebunden sein, die für die physische Übertragung ihrerseits Übertragungsdienste nutzen. Da Zugangsdienste durchgängig von Ende zu Ende definiert sind, erscheint derselbe Zugangsdienstbaustein in einer Übersicht der Kommunikationsdienste an beiden Enden der Verbindung. Häufig richtet derselbe Dienstanbieter beide Enden ein und verwaltet sie, wobei auch unterschiedliche Anbieter möglich sind.\n\nDiese Dienste richten sich an Kunden. Sie werden daher auch Teilnehmerdienste oder Customer-Edge-Dienste (CE) genannt. In den meisten Fällen verbinden sie direkt Hosts oder Endgeräte, die auf einer bestimmten Schicht des Kommunikationsstapels auf den Dienst zugreifen."}}
        CO_1011(["Communications Access Services<br/>★ ⚠ 80%"])
    %% glossary {"element":"CO-1050","term":{"nameEn":"Transit Services","nameDe":"Transitdienste","descriptionEn":"The Transit Services provide functions to connect IP based Transport Services together, Frame Transport Services together and TDM Transport Services together, either point to point, point to multipoint or multipoint to multipoint over metro and wide area networks. They involve the interaction of different transmission bearers of the same or different types at different nodes. These routing or switching nodes can be on the terrestrial communications segment, a terrestrial wireless segment or even the SATCOM space segment (e.g. carrier, frame or packet switching occurring on a regenerative transponder onboard the satellite payload).\n\nCommunications equipment deployed for these services (e.g. routers, switches, radio relays, SATCOM transponders, etc.) may operate at different points across the core of the network. The services support standalone routing or switching elements (i.e. without attached Communications Access Services) and only connect to Transmission Services (one or more services, when routing/switching across different bearers is involved), or connect with Communications Access Services to Packet-, Frame- and Circuit-based Transport Services. Nonetheless, these services are not concerned with emulated Communications Access Services or Packet-, Frame- and Circuit-based Transport Services, by virtue of the single-hop end-to-end nature of the tunnelling mechanisms supporting the virtualization of protocols over higher-layer protocols.\n\nThe services are closely associated with WAN routing/switching topologies (point-to-multipoint, mesh of point-to-point links or multipoint-to-multipoint). The topology is defined when the Transit Services are specified and will form part of the Service Level Specification (SLS).","descriptionDe":"Die Transitdienste bieten Funktionen, um IP-basierte Transportdienste miteinander zu verbinden, Frame Transport Services zusammen und TDM Transport Services zusammen, entweder Punkt zu Punkt, zeigen auf Multipoint oder Multipoint auf Multipoint über Metro- und Wide Area-Netzwerke. Sie beinhalten das Zusammenspiel verschiedener Übertragungsträger derselben oder unterschiedlicher Typen an verschiedenen Knoten. Diese Routing- oder Schaltknoten können sich auf dem terrestrischen Kommunikationssegment, einem terrestrischen Funksegment oder sogar dem Raumsegment SATCOM (z.B. Carrier, Frame oder Paketwechsel auf einem regenerativen Transponder an Bord der Satelliten-Payload) befinden.\n\nKommunikationsgeräte, die für diese Dienste eingesetzt werden (z. B. Router, Switches, Funkrelais, SATCOM-Transponder usw.), können an verschiedenen Stellen im Netzinneren betrieben werden. Die Dienste unterstützen eigenständige Routing- oder Schaltelemente (d. h. ohne angeschlossene Kommunikationszugangsdienste) und verbinden sich nur mit Übertragungsdiensten (eine oder mehrere Dienste, wenn Routing/Switching über verschiedene Träger erfolgt), oder verbinden sich mit Kommunikationszugangsdiensten zu Packet-, Frame- und Circuit-basierten Verkehrsdiensten. Dennoch sind diese Dienste nicht mit emulierten Kommunikationszugangsdiensten oder Packet-, Frame- und Circuit-basierten Transportdiensten aufgrund der Ein-Hop-End-zu-End-Mechanismen, die die Virtualisierung von Protokollen über übergeordnete Protokolle unterstützen, befasst.\n\nDie Dienste sind eng mit WAN-Routing/Schalten-Topologien verbunden (Point-to-Multipoint, Mesh von Punkt-zu-Punkt-Links oder Multipoint-to-Multipoint). Die Topologie wird definiert, wenn die Transit Services spezifiziert werden und Teil der Service Level Specification (SLS) sein wird."}}
        CO_1050["Transit Services<br/>55%"]
    end
    class Communications_Services diagramLayer
    CP_1023 -->|is realized by| CO_1011
    CP_1023 -->|is realized by| CR_1047
    CO_1011 -->|supports| CR_1047
    CR_1047 -->|fulfills| CP_1023
    CO_1011 -->|depends on| CR_1047
    CR_1047 -->|supports| UA_1574
    UA_1574 -->|uses| CR_1047
    UA_1574 -->|uses| CO_1011
    CR_1047 -->|supports| BP_1490
    UA_1574 -->|supports| BP_1490
    CO_1011 -->|supports| BP_1490
    CP_1023 -->|is realized by| CO_1050
    classDef cap fill:#DBEAFE,color:#172033,stroke:#64748B
    classDef proc fill:#DCFCE7,color:#172033,stroke:#64748B
    classDef role fill:#DCFCE7,color:#172033,stroke:#64748B
    classDef svc fill:#FEF3C7,color:#172033,stroke:#64748B
    classDef app fill:#F3E8FF,color:#172033,stroke:#64748B
    classDef info fill:#FFE4E6,color:#172033,stroke:#64748B
    classDef comm fill:#CFFAFE,color:#172033,stroke:#64748B
    classDef neutral fill:#F1F5F9,color:#172033,stroke:#64748B
    classDef diagramTitle fill:#FFFFFF,stroke:#64748B,color:#172033
    classDef diagramLayer fill:#F8FAFC,stroke:#94A3B8,color:#172033
    classDef hotspot stroke:#334155,stroke-width:3px
    class CP_1023 cap
    class CP_1023 hotspot
    class BR role
    class BP_1490 proc
    class CR_1047 svc
    class CI svc
    class UA_1574 app
    class CO_1011 comm
    class CO_1011 hotspot
    class CO_1050 comm
```

> **Legend:** ★ = direct match · ⚠ = impact hotspot (≥ 80%) · rounded nodes = anchors/hotspots · percentages = relevance score · arrow labels = relation type

</details>

## Quick start

### Requirements

- Java 25
- Docker for integration and browser verification profiles
- Git

Use the checked-in Maven Wrapper. A separately installed Maven version is neither required nor recommended.

```bash
git clone --filter=blob:none https://github.com/carstenartur/Taxonomy.git
cd Taxonomy
./mvnw -pl taxonomy-app -am package -DskipTests
java -Dloader.path=taxonomy-app/target/features -jar taxonomy-app/target/taxonomy-app-*.jar --taxonomy.plugins.directory=taxonomy-app/target/plugins
```

Open `http://localhost:8080`. Run these commands from the repository root; the
feature and plugin directories contain the artifacts staged by Maven.

The partial clone above downloads the current files and commit history, fetching
older file contents only when needed. For a one-off build of the current branch,
`git clone --depth=1 --single-branch https://github.com/carstenartur/Taxonomy.git`
also avoids downloading earlier commits. A shallow clone is not a complete
history for research or comparisons; see the [source and archive guidance](docs/research/reproducibility.md#3-build-from-source).

On a new local database, the application creates the `admin` account with a **random one-time bootstrap password** in a uniquely named owner-only temporary file. The startup log contains only the file path. Read the file once, sign in, and replace the password immediately; the application removes the file after the committed administrator password change. No reusable password is published in this repository.

To provide the initial password explicitly for local development:

```bash
export TAXONOMY_ADMIN_PASSWORD='use-a-unique-local-development-secret'
./mvnw -pl taxonomy-app -am package -DskipTests
java -Dloader.path=taxonomy-app/target/features -jar taxonomy-app/target/taxonomy-app-*.jar --taxonomy.plugins.directory=taxonomy-app/target/plugins
```

To browse without loading or downloading the embedding model:

```bash
export TAXONOMY_EMBEDDING_ENABLED=false
./mvnw -pl taxonomy-app -am package -DskipTests
java -Dloader.path=taxonomy-app/target/features -jar taxonomy-app/target/taxonomy-app-*.jar --taxonomy.plugins.directory=taxonomy-app/target/plugins
```

The local command starts plain HTTP on port 8080. Do not expose that port directly to the internet.

## Production deployment

The Docker Compose production example places Caddy in front of the application, enables automatic HTTPS, keeps application port 8080 inside the Docker network, and stores application state in named volumes.

```bash
cp .env.example .env
# Configure DOMAIN, TAXONOMY_ADMIN_PASSWORD, and optional provider settings.
docker compose -f docker-compose.prod.yml up -d --build
```

In local-user mode, production startup rejects missing, placeholder, or short administrator passwords. Keycloak mode has separate identity-provider configuration requirements. Review the complete deployment and security documentation before exposing an instance outside a trusted development machine.

The [Helm chart](deploy/helm/taxonomy/README.md) deploys the same application on
Kubernetes, including Rancher, with an existing database service. An external
Artemis broker can distribute analysis to separately configured workers. See the
[Artemis setup](docs/de/ARTEMIS_SETUP.md) for the broker and worker configuration.

Embedded HSQLDB is the default. Use PostgreSQL for a persistent external production
database. SQL Server and Oracle have documented compatibility profiles. Under
**Tools → Database setup**, administrators can test external connections and,
with explicit confirmation, prepare an application database or account on an
existing server. See [database setup and persistence](docs/en/DATABASE_SETUP.md).

Same-version native recovery procedures cover [file-backed HSQLDB](docs/testing/native-installation-recovery.md)
and [PostgreSQL 16](docs/testing/native-postgresql-recovery.md), with a separate
[Oracle Free rehearsal](docs/testing/native-oracle-recovery.md). For the scope
of portable exports and the steps to rehearse an installation restore, see the
[operations guide](docs/en/OPERATIONS_GUIDE.md#backup-and-recovery).

- [Deployment guide](docs/en/DEPLOYMENT_GUIDE.md)
- [Deployment checklist](docs/en/DEPLOYMENT_CHECKLIST.md)
- [Container image](docs/en/CONTAINER_IMAGE.md)
- [Security](docs/en/SECURITY.md)
- [Configuration reference](docs/en/CONFIGURATION_REFERENCE.md)

## Build and verification

From the checkout, use JDK 25 and the Maven Wrapper. The first run needs access
to the artifact repositories. For a developer workstation without Docker, Maven
runs the Spring/HSQLDB and Selenium tests and provisions Node, Chrome for Testing
and ChromeDriver. The host needs the browser's system libraries.

```bash
./mvnw verify -Ptest-local
```

Use `./mvnw verify` for the default build on a host with Docker. The browser
tests in that build use Selenium containers unless a local driver is configured.

Canonical Maven CI profile, including integration, browser, quality, coverage, and local ONNX suites:

```bash
./mvnw -B verify -Pci -DrunOnnxTests=true
```

Full reproduction of every required CI check with only Java and Maven installed
is not yet achieved. The remaining runtime and lifecycle gaps are documented in
[Maven Verification Authority](docs/dev/MAVEN_VERIFICATION.md#remaining-gaps-in-the-javamaven-only-provisioning-requirement).

Focused profiles include:

```bash
./mvnw test -Parchitecture-tests -Dsurefire.failIfNoSpecifiedTests=false
./mvnw verify -Pdocument-import-tests -Dsurefire.failIfNoSpecifiedTests=false
./mvnw verify -Parchimate-import-tests -Dsurefire.failIfNoSpecifiedTests=false
./mvnw verify -Pdatabase-postgres
./mvnw verify -Ponnx
./mvnw verify -Pui-tests
```

To reuse an installed Chrome and matching ChromeDriver with `test-local`, set
their paths explicitly:

```bash
CHROME_BIN=/absolute/path/chrome CHROMEDRIVER=/absolute/path/chromedriver ./mvnw verify -Ptest-local
```

See [Docker-free tests and GUI preview](docs/testing/docker-free-tests.md) for
focused runs, screenshots and the coverage retained in the existing CI profiles.

The JUnit-owned documentation screenshot suite runs with
`./mvnw -B verify -Pscreenshots`.

For a real model comparison, [start or select a vLLM endpoint](docs/dev/custom-llm.md#compare-two-requirements-against-a-live-vllm-server),
then run `./mvnw -B -pl taxonomy-app -am test -Pvllm-architecture`. The test
saves both requirements, the provider responses and the resulting architecture differences.
To check the deterministic browser scenarios and render their Word and Visio exports,
run `./mvnw -B -pl taxonomy-app -am verify -Ptest-local,scenario-acceptance`
with LibreOffice Writer, Draw and Poppler installed.

The whole-repository module-extraction gate is owned by `taxonomy-build`, which
is ordered after the application, aggregate coverage, and tooling modules. It
runs in ordinary full-reactor verification and in the root-level
`architecture-tests` profile. Focused selections that
end at `taxonomy-app`, including the Keycloak-only lane, do not run this
whole-reactor inventory; the full reactor remains its enforcement boundary.

The build generates:

- JUnit and Failsafe reports
- aggregate JaCoCo coverage
- browser and accessibility evidence
- CycloneDX SBOM files
- dependency-alignment and supply-chain policy reports

## Architecture

Taxonomy is a **modular monolith built as one executable Spring Boot application**.
The Maven reactor separates shared contracts, runtime features, the plugin
runtime, application composition and build verification.

### How the application fits together

This is **Taxonomy's own application architecture**, not an architecture model
produced by the workbench. Arrows describe logical collaboration, not a complete
Maven dependency graph. The diagram shows the default local execution mode.
The same application image also supports optional Artemis-based analysis with
separate coordinator and worker processes; Maven modules are not separate services.

```mermaid
flowchart TB
    Browser["Browser / REST client"] --> App["Application composition<br/>HTTP, security, scope resolution"]
    App --> Portfolio["Portfolio and analysis<br/>Requirements, jobs, review snapshots"]
    Portfolio --> Knowledge["Knowledge<br/>Catalogue, relations, search"]
    Portfolio --> Architecture["Architecture: derivation and report models"]
    Portfolio --> Reporting["Reporting: rendering and previews"]
    App --> Workspace["Workspace and editor<br/>Semantic journal, explicit Git checkpoints"]
    App --> Interop["Interoperability<br/>Reviewed external exchanges"]
    Interop --> Workspace
    Reporting --> Templates["Templates: validation and materialization"]
    Portfolio -.->|optional provider calls| AI["External LLM provider"]
```

The [architecture guide](docs/en/ARCHITECTURE.md) ([Deutsch](docs/de/ARCHITECTURE.md))
separates feature-module dependencies, the requirement workflow, and persistence
responsibilities. It distinguishes immutable analysis snapshots, editable workspace
revisions, the durable semantic journal, and explicit Git checkpoints.

For distributed execution, see [analysis execution](docs/en/ARCHITECTURE.md#analysis-execution-and-deployment)
and the [Artemis operator guide](docs/en/OPERATIONS_GUIDE.md#external-artemis-analysis-operations).
The database retains durable operation state; the external broker delivers tasks
to workers, which can be assigned selected taxonomy roots. This does not make
every web session or background job safe for multiple web replicas.

The [plugin guide](docs/dev/07-extension-points.md) describes built-in and external
capabilities, the shared catalog and startup versus dynamic lifecycle rules.

### Module inventory

| Module | Responsibility |
|---|---|
| `taxonomy-domain` | Framework-free shared architecture and analysis types |
| `taxonomy-dsl` | Framework-free DSL syntax, parsing, mapping, semantic diff, and model processing |
| `taxonomy-sparx-mapping` | JDK-only canonical Sparx types shared by XMI export and the optional QEA plugin |
| `taxonomy-export` | Framework-free export contracts, codecs, and neutral rendering |
| `taxonomy-extension-api` | Framework-free extension interfaces and metadata |
| `taxonomy-extension-runtime` | Atomic plugin catalog, artifact validation and private classloader |
| `taxonomy-mermaid-plugin` | Independently built external Mermaid adapter |
| `taxonomy-reporting-api` | Framework-free complete snapshot-bound report models |
| `taxonomy-templates-api` | Framework-free generic template management and contribution ports |
| `taxonomy-workspace` | Repository/workspace identity, versioning, editor operation journal, undo/redo, Git checkpoints, and JGit storage |
| `taxonomy-knowledge` | Catalogue and seeds, relations and hypotheses, search, indexes, and local embeddings |
| `taxonomy-templates` | Versioned document templates, OOXML validation, materialization, WebDAV, and template administration |
| `taxonomy-interop` | External-tool connectors, reviewed exchange, identity mappings, and synchronization checkpoints |
| `taxonomy-architecture` | Architecture derivation, scoring, gaps, patterns, recommendations, diagrams, and reports |
| `taxonomy-reporting` | Report renderers, layouts, template contributions, preview and health |
| `taxonomy-analysis` | Requirement/LLM analysis, provider gateways, prompts and policies, parsing, and analysis sessions |
| `taxonomy-portfolio` | Projects, versioned requirements, analysis jobs/results, reviews, recovery, and workbench snapshots |
| `taxonomy-app` | The only executable application: Spring wiring, cross-context HTTP/UI composition, security/observability, deployment configuration, and database migrations |
| `taxonomy-tooling` | Build and release tooling; not a runtime feature library |
| `taxonomy-coverage` | Reactor-wide coverage aggregation |
| `taxonomy-build` | Authoritative quality gates, whole-reactor checks, and browser verification |

Feature libraries do not depend back on `taxonomy-app`; the runtime module dependency
graph is acyclic. The supporting preferences and provenance contexts deliberately remain
in the application for now. This split does not introduce microservices or claim that every
internal package cycle has been removed.

Owned unit tests move with each feature library. Cross-context application, database,
security, and recovery tests remain with the application. Maven/architecture checks enforce
module ownership and dependency direction; packaging checks verify the feature libraries,
unique runtime classes/resources, and application-owned migrations in the executable JAR.

See the [module boundaries](docs/en/MODULE_BOUNDARIES.md)
([Deutsch](docs/de/MODULE_BOUNDARIES.md)) and the
[#628 completion scope](docs/dev/MODULE_EXTRACTION_COMPLETION.md) for the detailed ownership
and verification contracts.

Important implementation choices:

- Java 25 and Spring Boot
- Hibernate ORM and Hibernate Search
- Lucene full-text and vector indexes
- JGit-backed architecture history
- database-backed logical Git repositories through `jgit-storage-hibernate`
- DJL and ONNX Runtime for optional local embeddings
- Thymeleaf-based web UI
- Testcontainers for reproducible external-system integration tests
- Playwright for cross-browser and accessibility verification

See [Architecture](docs/en/ARCHITECTURE.md) for component boundaries and [Repository topology](docs/en/REPOSITORY_TOPOLOGY.md) for workspace and shared-repository behavior.

## Architecture history and collaboration

Accepted semantic editor operations are durable revisions with their own audit
and undo/redo history. A Git commit is an explicit, stable checkpoint. An
immutable analysis snapshot is a separate result that can be reviewed, exported
or adopted into the working copy.

Architecture content is stored as a purpose-built textual DSL rather than as opaque serialized UI state. This enables:

- human-readable review
- semantic and textual comparison
- named variants
- shared and personal workspaces
- merge and conflict detection
- revert and restoration
- selective transfer of individual changes
- traceability from source material to accepted architecture content

External canonical repositories can be integrated through JGit transport. Synchronization uses commit ancestry and three-way merge semantics; rejected pushes and merge conflicts are reported instead of being presented as success.

See the [architecture editor guide](docs/en/ARCHITECTURE_EDITOR.md),
[Git integration](docs/en/GIT_INTEGRATION.md) and
[workspace and versioning guide](docs/en/WORKSPACE_VERSIONING.md).

## Document import and provenance

PDF and DOCX processing is bounded by upload size, PDF page count, expanded archive size, extracted text length, and candidate count. ZIP-bomb checks are performed before Apache POI expands DOCX content.

Document registration and candidate confirmation are transactional. A failed operation does not leave a partially created provenance graph, and repeating the same candidate confirmation is idempotent.

## AI and local operation

For the actual grouping criteria, score calculations, limitations and rationale for each of the eight sub-taxonomies, see [Grouping and scoring](docs/en/TAXONOMY_SCORING.md) ([Deutsch](docs/de/TAXONOMY_SCORING.md)). It separates implemented arithmetic, remaining navigation/provenance restrictions, and relevance from necessity.

Generative analysis can use a configured hosted provider or a self-hosted model
server through `CUSTOM_OPENAI`. The model server is a separate service; Taxonomy
does not bundle a generative LLM in its application image. Provider configuration
is optional for catalogue browsing, DSL editing, version navigation, deterministic
validation, and many search and export functions.

A smaller generative model can support development of workflows, review controls,
persistence, exports and failure handling even when its architecture proposals
need substantial correction. Choose a development model that supports the
required response contract and representative input sizes. Evaluate architectural
completeness and usefulness separately, including comparisons with more capable
models when available. Neither a high-end GPU nor a particular provider is a
general prerequisite for contributing to these application features.

For self-hosted generative analysis, start a compatible model server and configure
`LLM_PROVIDER=CUSTOM_OPENAI`, `CUSTOM_LLM_URL` and `CUSTOM_LLM_MODEL`.
For a custom OpenAI-compatible server, the status display shows the result of a
connection probe. See the [AI status indicator](docs/en/AI_PROVIDERS.md#ai-status-indicator).
See [AI providers and development evaluation](docs/en/AI_PROVIDERS.md#development-and-result-quality)
([Deutsch](docs/de/AI_PROVIDERS.md#entwicklung-und-ergebnisqualität)) and the
[custom model-server guide](docs/dev/custom-llm.md) for the protocol, context
limits, network configuration and authentication.

Local ONNX embeddings are a separate capability for similarity scoring and
semantic search. They do not generate relation assessments or requirement wording.
To use local embedding-based scoring on its own:

```bash
export LLM_PROVIDER=LOCAL_ONNX
export TAXONOMY_EMBEDDING_ENABLED=true
export TAXONOMY_EMBEDDING_MODEL_PROFILE=MULTILINGUAL_MINILM_L12
export TAXONOMY_EMBEDDING_MODEL_DIR=/absolute/path/to/multilingual-minilm
export TAXONOMY_EMBEDDING_ALLOW_DOWNLOAD=false
```

The default local model supports German and English retrieval. Provision its
pinned files with `.github/scripts/download-embedding-model.sh`; inference can
then run offline. Existing BGE installations must explicitly select
`TAXONOMY_EMBEDDING_MODEL_PROFILE=BGE_SMALL_EN`. See
[model provisioning and migration](docs/testing/multilingual-model-provisioning.md).

When using a generative LLM together with local semantic search, keep its
`LLM_PROVIDER` selection and enable the embedding settings separately. Functional
tests with prepared responses establish software behavior; they do not establish
live-model quality. See the [evaluation plan](docs/research/evaluation.md).

For deployment provenance and model-policy details, see:

- [AI transparency](docs/en/AI_TRANSPARENCY.md)
- [Digital sovereignty](docs/en/DIGITAL_SOVEREIGNTY.md)
- [Data protection](docs/en/DATA_PROTECTION.md)

## Security model

The application supports local form login and a Keycloak/OIDC profile.
Authorization uses independent roles for readers (`READER`), analysts (`USER`),
architects (`ARCHITECT`) and administrators (`ADMIN`). Bearer API calls require
the operation's OAuth scopes alongside applicable roles and resource permissions.
Swagger presents these requirements from the same policy used by the server.
See [REST access and roles](docs/en/SECURITY.md#roles-and-permissions).

Production deployments should:

- use HTTPS through a trusted reverse proxy;
- use a unique administrator credential or Keycloak;
- keep secrets in deployment secret storage rather than source files;
- disable public Swagger access unless explicitly required;
- restrict database, index, backup, and Git-storage access;
- monitor authentication, authorization, and audit events;
- review generated SBOM and vulnerability-assessment evidence.

Report security issues according to [SECURITY.md](SECURITY.md).

## Accessibility

The UI is tested across roles, browsers, viewport sizes, zoom levels, forced-colour mode, text spacing, dialogs, and representative loading, empty, offline, error, and conflict states.

See [Accessibility](docs/en/ACCESSIBILITY.md) for the evidence matrix, manual checks, and known limitations.

## Documentation

| Document | Purpose |
|---|---|
| [User guide](docs/en/USER_GUIDE.md) / [Deutsch](docs/de/USER_GUIDE.md) | Main workflows and UI concepts |
| [Feature matrix](docs/en/FEATURE_MATRIX.md) / [Deutsch](docs/de/FEATURE_MATRIX.md) | Implemented capabilities, verification evidence and export limits |
| [Project and requirement portfolio](docs/en/PROJECT_REQUIREMENT_PORTFOLIO.md) / [Deutsch](docs/de/PROJECT_REQUIREMENT_PORTFOLIO.md) | Versioned requirements, saved analyses and architecture realization reviews |
| [Architecture editor](docs/en/ARCHITECTURE_EDITOR.md) / [Deutsch](docs/de/ARCHITECTURE_EDITOR.md) | Snapshot adoption, shared working copies and Git checkpoints |
| [Concepts and planning scope](docs/en/CONCEPTS.md) / [Deutsch](docs/de/CONCEPTS.md) | Requirements, responsibilities, projects and architecture models |
| [AI providers](docs/en/AI_PROVIDERS.md) / [Deutsch](docs/de/AI_PROVIDERS.md) | Hosted/self-hosted generative models, embeddings and development versus result quality |
| [API reference](docs/en/API_REFERENCE.md) | REST endpoints and integration details |
| [Architecture](docs/en/ARCHITECTURE.md) | Components, boundaries, and runtime design |
| [Configuration reference](docs/en/CONFIGURATION_REFERENCE.md) | Environment variables and profiles |
| [Customer styles](docs/en/CUSTOM_STYLES.md) | Interface theming and supported diagram and report export colors |
| [Database setup](docs/en/DATABASE_SETUP.md) | Supported database configurations |
| [Operations](docs/en/OPERATIONS_GUIDE.md) | Monitoring, persistent installations and recovery |
| [Artemis Kubernetes setup (Deutsch)](docs/de/ARTEMIS_SETUP.md) | Persistent broker, TLS/Secrets, one coordinator and one worker, installation and verification |
| [Repository topology](docs/en/REPOSITORY_TOPOLOGY.md) | Shared repository and workspace routing |
| [Git integration](docs/en/GIT_INTEGRATION.md) | Versioning and external repository behavior |
| [Sparx EA exchange](docs/features/sparx-integration.md) / [Deutsch](docs/features/sparx-integration-de.md) | Reviewed XMI and optional native QEA workflows, mapping and compatibility limits |
| [ADMBw delivery preparation (Deutsch)](docs/features/admbw-conformance-de.md) | Checkpoint assessment for C1–S1 and R7 and the evidence needed for delivery |
| [Illustrated ADMBw walkthrough (Deutsch)](docs/de/ARCHITECTURE_EDITOR.md#architecture-delivery-guide) | From a saved requirement and the Architecture Lens to a reviewed delivery checkpoint |
| [Inventory comparison](docs/features/inventory-comparison.md) | Scoped product and inventory evidence, variants and review decisions |
| [Security](docs/en/SECURITY.md) | Authentication, authorization, and deployment controls |
| [AI transparency](docs/en/AI_TRANSPARENCY.md) | AI usage, limitations, and operator responsibilities |
| [Accessibility](docs/en/ACCESSIBILITY.md) | Accessibility scope and verification |

German documentation is available under [`docs/de`](docs/de/).

## Related projects and references

These open-source projects provide modeling references, exchange tooling and
storage infrastructure relevant to Taxonomy:

| Project | Relevance to Taxonomy |
|---|---|
| [EAM-Toolfamilie](https://github.com/Mitchel85/EAM-Toolfamilie) | Architecture creation and analysis tools. Their QEA analysis and public ADMBw model/profile examples serve as references for Taxonomy's Sparx and ADMBw work. |
| [AAroN](https://github.com/schmitze87/AAroN) | Source of selected QEA implicit-reference mappings adapted, with attribution, in Taxonomy's optional Sparx plugin. |
| [Archi](https://github.com/archimatetool/archi) | Open-source ArchiMate modeler used in Taxonomy's documented ArchiMate exchange verification. |
| [coArchi](https://github.com/archimatetool/archi-modelrepository-plugin) | Reference for collaborative model versioning and review; Taxonomy retains its existing canonical Git model, semantic merge and editor renderer. |
| [jgit-storage-hibernate](https://github.com/carstenartur/jgit-storage-hibernate) | Runtime library providing database-backed Git repositories for Taxonomy's architecture and preference history. |

See the [Sparx plugin's provenance notes](plugins/taxonomy-sparx-plugin/THIRD-PARTY.md),
[ADMBw delivery guide](docs/features/admbw-conformance-de.md),
[ArchiMate exchange scope](docs/features/standards-interoperability.md) and
[Git storage integration](docs/en/JGIT_STORAGE_HIBERNATE.md) for details.

The adopted lessons are recorded in [ADR 0017](docs/adr/0017-evidence-model-contracts.md):
one shared relation metamodel, [explicit evidence-based obligations](docs/architecture/obligation-profiles.md),
[queries bound to a selected model revision](docs/architecture/graph-query-evidence.md),
stable semantic identities and graphical reconciliation, and
[operation-specific QEA exchange evidence](docs/features/qea-exchange-operation-evidence.md).
The same selected revision binds live pattern detection and recommendations.
[Pinned product artifacts](docs/dev/MAVEN_VERIFICATION.md#pinned-product-artifacts)
support verified cache and local inputs for reproducible exchange checks.

## Project status

The project is under active development. The [source release notes](release_notes.md)
record changes and their acceptance boundaries. Evaluate compatibility, recovery
and migration using the documentation for the exact version deployed.

Assignable implementation work and reproducible defects are tracked in
[GitHub Issues](https://github.com/carstenartur/Taxonomy/issues). Missing external
input, deployment evidence and human or licensed-product acceptance are tracked
in the [external-input TODO](docs/internal/TODO-EXTERNAL-INPUT.md), with the
required input and a condition for returning concrete code work to an issue.

## Contributing

Contributions should keep the Maven Wrapper as the reproducible entry point and include tests at the lowest appropriate layer. Changes to security, repository routing, persistence, synchronization, import, or export behavior require integration coverage for failure and recovery paths.

Before opening a pull request:

```bash
./mvnw verify
```

## Citation

Citation metadata is provided in [CITATION.cff](CITATION.cff). Archived releases can be cited through the DOI badge above.

## License

Taxonomy Architecture Analyzer is licensed under the [MIT License](LICENSE). Third-party catalogues, models, imported documents, and external services may have their own terms; operators are responsible for verifying that their intended use is permitted.

### Comparing service variants across organisations

Call `CapabilityMigration.compare(current, target)` in taxonomy-architecture.
[This example](taxonomy-architecture/src/test/java/com/taxonomy/architecture/service/CapabilityMigrationTest.java)
consolidates two inboxes behind a shared login. Each assignment names the
consuming organisation, capability, service, accountable provider, Deutschland-Architektur
reference and required target services. The order includes unchanged prerequisites.
Check findings before retiring any assignment. Parallel services may reflect valid
mandates. Reference IDs are supplied by the caller and checked for presence only.
The comparison leaves workspaces unchanged.

Open the capability comparison in the architecture workbench. Replace the
illustrative current and target arrays with your own JSON. The stateless POST
to /api/architecture/capability-comparison accepts up to 500 assignments in
total and 100 prerequisites per assignment. Invalid dependencies reject the
comparison. Reports are transient and do not change the loaded snapshot.
