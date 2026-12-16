# Reuse a complete architecture building block

**Reusable architecture building blocks** in the [architecture editor](ARCHITECTURE_EDITOR.md)
lets an architect prepare an explicitly selected graph as one frozen version.
Select its elements, directed relationships and interface elements. Every selected
relationship must have both endpoints in the graph. An interface is an element
that the consumer must bind to an existing element in the target architecture.

## Prepare and publish

Enter a block identity, version label, title and description. Select each graph
member and interface explicitly, then review and accept the definition in the
source workspace. Create a checkpoint and publish it through the existing
repository workflow. A definition saved only in a private workspace is not
available in the central catalogue.

The definition retains its frozen graph. Later edits to the source do not
automatically update it. A changed definition uses a new version label.

## Install and update

In the consumer workspace, select a readable source repository, branch and
published block version. The returned source commit and content digest pin the
selection. Name a new instance and bind every interface. Types must match; a
catalogue interface must also retain its catalogue identity. Review the semantic
changes and accept them as one undoable editor operation. New relationships
remain proposals and must satisfy the destination's active architecture profile.

To update, select the existing instance and another exact published source.
Instance member IDs remain stable. Local edits to affected elements or selected
relationships cause explicit conflicts, including existing relationships reused
through external interfaces. Dependencies outside the block can prevent removal
of obsolete members. Resolve those design decisions and preview again; the
operation does not silently overwrite them. Existing rejected relationships
cannot become proposals through reuse.

An interface binding records its required element type and any catalogue identity
declared by the source. If either constraint later becomes incompatible with the
target element, a required installation remains an outstanding review obligation;
updates and retries of the same source pin are blocked. Local title and description
changes remain valid.

Instances from earlier intermediate versions without recorded interface contracts
remain readable. Those with interfaces do not satisfy REQUIRE and cannot be
updated automatically. They need a reviewed replacement; this version does not
automatically migrate them or infer their original contracts from mutable target
elements.

## Organization rules

Rules identify a source repository and block family. The nearest rule on the
selected organization's ancestor chain wins; siblings do not apply.

| Rule | Effect |
|---|---|
| **PREFER** | Ranks the publication before ordinary catalogue offers; adoption remains explicit. |
| **REQUIRE** | Ranks and labels the publication. A missing instance, changed installed member baseline or incompatible interface binding remains an outstanding review obligation. |
| **EXCLUDE** | Prevents adoption and updates. Existing instances remain visible as policy conflicts until the architecture is explicitly resolved. |
| **Remove direct rule** | Restores the nearest inherited rule, if present. |

To remove a direct rule, select its owning target organization, choose **Remove
direct rule** and select the saved rule by its organization, source repository
and block identity. Preview and accept the removal. This remains available if
the source repository is no longer readable. Inherited ancestor rules do not
appear in this removal selection.

Historical versions retain their recorded pins, rules and obligations. Reuse
provides a graph and its provenance; it does not prove that the target project's
requirement is satisfied or grant human approval.

## Review and approve a document

In the analysis form, enable **Check reusable C3 architecture fragments** and
select user applications (UA) and core services (CR) in the standard catalogue.
Try the following requirement.

> A decision is required. The reviewer must review the application and the director must then approve it.

The preview proposes two steps. The reviewer reviews the application. The
director receives the reviewed application for approval. Check both actors,
the document and the sequence against the original sentence. Replace “then”
with “conditionally”. The template should no longer propose the handoff.

The same template covers evaluation reports in procurement and recovery plans
when returning to normal operations. Include information products (IP) and
business processes (BP) for these cases. The corresponding C3 fragment must
match completely and the document role must be in scope. Strict ADMBw mode
suppresses these suggestions.

The [workflow mappings](../../taxonomy-analysis/src/main/resources/catalogue/fragments/workflows-v1.json)
define the eligible roles, actors and document names. The
[action citation rules](../../taxonomy-knowledge/src/main/resources/catalogue/fragments/action-citations-v1.json)
refine the evidence for roles already recognized. The preview leaves stored
relationships unchanged and grants no business approval.

[Deutsche Anleitung](../de/ARCHITECTURE_BUILDING_BLOCKS.md)
