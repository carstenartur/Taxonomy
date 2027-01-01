# TaxDSL in the browser

Experimental opt-in adapter. The Maven dependency goes from this module to
taxonomy-dsl. The regular server reactor and jgit-storage-hibernate do not
depend on the adapter. No DSL source rewriting, class replacement, or JGit
artifact is required for the parser, serializer or merger.

## Local verification

From the repository root with JDK 25, Node.js and the Maven wrapper:

```sh
./mvnw -f pom-teavm.xml -pl taxonomy-dsl-teavm -am \
  -Dtaxonomy.frontend.skip=true clean prepare-package
```

Append `-Ddsl.runtime=browser` with Playwright available to Node and a
Chromium installation. Set CHROME to use an existing executable. Maven runs
JUnit to create reference rows, TeaVM to compile the browser API, then Node
and optionally Chromium against the same rows. Keep tests enabled and run
from a full checkout with the application and portfolio test fixtures.
A local offline run also requires the Maven dependencies to be cached.

For a separate OPFS integration test, first build the feature/jgit-teavm
branch in jgit-storage-hibernate with its own local Maven command. Set
JGIT_TEAVM_TARGET to the absolute path of that checkout's jgit-teavm/target
when running the browser test. The browser loads the worker from these
existing outputs over a locally intercepted origin. Neither build invokes
the other. No production code uses the environment variable.

## Interface

Load target/js/taxdsl.js as a classic browser script or via CommonJS.
The functions accept strings:

- `parseDsl(text)` returns JSON with metadata, ordered blocks, header
  tokens, repeated properties and one-based source lines.
- `blockCount(text)` returns the number of top-level non-meta blocks.
- `canonicalize(text)` parses and serializes using the server classes.
- `mergeDsl(base, ours, theirs)` returns JSON with mergedText or a list of
  conflicts including the identity, property, reason and three values.

The parser is tolerant. Parsing does not establish validity. Canonicalization
can discard comments or incomplete syntax. Preserve the original editor buffer
and require validation before replacing user content. The projection is not a
general AST mutation API. Generated output is synchronous. Large documents
should be processed off the UI thread after profiling on target hardware.

The integration test writes a local base tag and divergent branches, reloads
the page, checks both a property conflict and independent changes, and writes
the result on the draft only. It simulates another editor locally. There is
no HTTP sync, authorization, server commit or two-parent Git merge in this test.
A real editor must retain its server base revision separately and publish only
after permission checks and a conditional head update. The local Git ID is
not the expected server head.
