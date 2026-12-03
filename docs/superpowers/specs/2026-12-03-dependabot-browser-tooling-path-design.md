# Dependabot browser tooling path repair

## Intent and evidence

The hosted npm update for `/.github` resolves both dependency updates, then fails
at pull-request creation with HTTP 400: `invalid or unauthorized changes`.
[The repository job](https://github.com/carstenartur/Taxonomy/actions/runs/47030475483/job/143993800576)
and [the matching upstream support summary](https://github.com/dependabot/dependabot-core/issues/15721#issuecomment-7053601129)
support relocating npm manifests outside `.github`. The upstream explanation is
a reporter's account of GitHub Support, not a published validation specification.
Only a successful hosted update after the move will confirm that remedy here.

## Chosen approach

Move the browser tooling package and its unchanged lockfile to the repository
root. Update its npm aliases, Maven working directories, explicit dependency
paths, workflow lockfile inputs, and current usage documentation. Keep browser
scripts under `.github/scripts` and retain Maven ownership of verification.

The root manifest omits `type: module`: all scripts below `.github` already use
explicit `.mjs`/`.cjs` extensions, while unrelated `.js` files retain their
existing interpretation. Node resolves root dependencies from the scripts'
ancestor directory without a loader, symlink, or second package manifest.

## Alternatives considered

- A dedicated tooling subdirectory would require relocating the scripts or
  adding a module-resolution bridge. The root layout needs neither.
- Additional token permissions do not address the reported ecosystem/path
  validation. Retrying the identical failed update provides no new evidence.

## Constraints and verification

Keep dependency versions, lockfile contents, permissions, alerts, Maven test
selection, security gates, and successful cache contents unchanged. Do not alter
the separate live reference-QA environment or include unrelated dependency bumps.

Exercise the real Maven frontend execution against a root-manifest fixture and
the actual installer from both root and `.github` working directories. Existing
JavaScript/JUnit contracts must still pass. Inspect the complete PR and required
hosted checks before the already-authorized merge, then inspect the hosted npm
update result without claiming that local tests prove GitHub's server behavior.
