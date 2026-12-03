# Dependabot browser tooling path implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** Restore hosted npm updates while keeping Maven-owned browser verification reproducible.

**Architecture:** Put the existing browser npm package at the repository root. Keep scripts in place and use normal Node ancestor resolution. Derive installer paths from its own location.

**Tech Stack:** Maven 3.9.16, Java 25, pinned Node 24, npm, Bash, GitHub Actions and Dependabot.

**Spec:** `docs/superpowers/specs/2026-12-03-dependabot-browser-tooling-path-design.md`

## Global Constraints

- Preserve all dependency versions and exact lockfile bytes.
- Preserve permissions, security/coverage gates, Maven test selection, and existing caches.
- Work only in the isolated repair checkout; leave live reference QA untouched.
- Use the existing authorization for push, PR, review, and merge.

## Review Focus

- Script dependency resolution from `.github/scripts` must find root `node_modules`.
- Both installer working directories must use the same pinned binary and cache.
- Packaging with skipped tests must not require npm inputs.
- Auxiliary Maven profiles and npm aliases must retain their original verification scope.
- Workflow path filters and cache hashes must follow the relocated lockfile.

### Task 1: Relocate and verify the browser npm package

**Files:** root and `.github` npm manifests; root, build and UI POMs; installer and its two fixture suites; existing manifest-reading contracts; workflow lockfile inputs; the axe browser consumer; current usage docs and `.gitignore`.

**Interfaces:** Existing Maven profiles, npm script names, installer options, package versions, and source-bound evidence remain the public contracts.

- [ ] Update the Maven fixture to consume the production working directory and provide root npm inputs; observe the normal lifecycle fail before implementation.
- [ ] Exercise the copied real installer in a repository-shaped fixture from root and `.github`; observe the `.github` case fail before implementation.
- [ ] Move manifests, update consumers, and make installer paths independent of the caller's directory.
- [ ] Run focused Maven lifecycle and JavaScript contracts, then the tooling suite. Expected: no failures or skips in the selected suites; exact lockfile bytes retained.
- [ ] Review the whole diff independently and resolve substantive findings.
- [ ] Push one focused PR, honor required gates, merge after successful review, and inspect the actual hosted npm update outcome.

Existing validation commands are chosen from the current POMs, not duplicated in workflows. No new broad manual CI run is part of this plan.
