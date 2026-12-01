# Current Portfolio Mapping Read Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Load current portfolio mappings without hydrating large analysis payloads.

**Architecture:** Add a scoped JPQL constructor projection. Switch the two read-only consumers to its scalar fields while preserving output, current-snapshot selection and ordering.

**Tech Stack:** Java 25, Maven wrapper 3.9.16, Spring Data JPA, Hibernate, HSQL, JUnit.

**Spec:** `docs/superpowers/specs/2026-12-01-current-portfolio-mapping-read-design.md`

## Global Constraints

- Use Java 25 and the repository Maven wrapper; disable build-result cache for native regression evidence.
- Preserve exact project and scope predicates and current snapshot pointer; no database migration.
- Preserve all existing API/DSL/report fields, decimal/zero scores, provenance and decisions.
- Preserve original recovered QA artifacts; new evidence identifies its own build and runtime.
- Existing authorization covers this repair and continuation. No release.

## Review Focus

- Historical snapshots must be excluded even when their mapping values differ.
- Foreign project and scope must return no rows.
- Numeric score, relevance and confidence fields must not be interchanged.
- Optional decision metadata must retain null and set values.
- Requirement-scoped portfolio/report views must not acquire another requirement's mappings.

## Task 1: Native regression and scalar read contract

**Files:**
- Create `taxonomy-portfolio/src/test/java/com/taxonomy/portfolio/service/PortfolioCurrentMappingReadTest.java`.
- Create `taxonomy-portfolio/src/main/java/com/taxonomy/portfolio/repository/CurrentPortfolioElementMappingRow.java`.
- Modify `RequirementElementMappingRepository.java`, `PortfolioGitService.java`, `PortfolioAggregationService.java` in their existing portfolio repository/service packages.
- Adapt `PortfolioReportReadingTest.java` and `taxonomy-build/src/test/java/com/taxonomy/portfolio/AnalysisArtifactTenantRepositoryBoundaryTest.java` to the scoped projection.

**Interfaces:**
- Consumes real `PortfolioSnapshotPayloadReadTest.Fixture` repositories and transaction boundaries.
- Produces `List<CurrentPortfolioElementMappingRow> findCurrentPortfolioMappingsForProject(Long projectId, String scopeKey)`.
- Record fields, in order: `String snapshotId`, `Long requirementId`, `String requirementKey`, `String nodeCode`, `String nodeTitle`, `String taxonomyRoot`, `double directScore`, `double relevance`, `double confidence`, `MappingOrigin mappingOrigin`, `ReviewStatus reviewStatus`, `ActionStatus actionStatus`, `String actionEvidence`, `String decisionBy`, `Instant decisionAt`, `String decisionComment`.

- [ ] Add two owner tests against unchanged production. Assert actual DSL/portfolio values, current snapshot provenance, no payload SELECTs and no snapshot/mapping entity loads after seed commit and statistics reset.
- [ ] Run `./mvnw -B -ntp -pl taxonomy-portfolio -am -Dtest=PortfolioCurrentMappingReadTest -Dsurefire.failIfNoSpecifiedTests=false -Dmaven.build.cache.enabled=false test`. Expected: two assertion failures caused by payload/entity loading, not compilation/setup errors.
- [ ] Add the record and scoped constructor query with existing predicates/order. Adapt the two read-only consumers and compatible test fixtures/guard.
- [ ] Add a native projection contract test covering current versus historical snapshot, foreign scope/project, ordering, distinct numeric values and decision metadata; use hand-derived expectations.
- [ ] Run the same focused Maven command. Expected: all new cases pass.
- [ ] Run the portfolio reactor tests and the tenant repository boundary test. Expected: zero failures; report any pre-existing/environment failure by name.
- [ ] Obtain a fresh whole-branch review; resolve material findings with targeted regression evidence.
- [ ] Commit, publish a narrowly scoped follow-up PR, pass the repository's hosted CI gates and integrate under the existing authorization.

## Task 2: Resume the authorized R10 workflows

**Interfaces:** Consume the exact repaired artifact/source/CI identity and recovered immutable S1/cold state. Produce a newly identified admitted runtime and original-clock continuation evidence.

- [ ] Reconstruct the separately versioned readback helper, with strict complete JSON comparison and preserved native bytes; label reconstructed files honestly.
- [ ] Update the admission metadata for the actual repaired build, without relabeling previous build evidence.
- [ ] Start the recovered cold database, verify initial state and measured lifecycle/project loading, save its native checkpoint/Base/State durably, then admit work.
- [ ] Complete refinement/adoption, new S2, views/exports, visual QA and held-out evaluation for each of the three reference cases. Record actual elapsed times and remaining limitations; partial S1 is not completed S2.

## Execution decision

Root owns production changes, native Maven/runtime operations and publication. A separate agent prepares only the native regression test, another reconstructs only the isolated readback helper; neither changes live state. These independent tasks reduce recovery time. No redundant user approval is requested for already authorized work.
