# Portfolio browser modules

The files in this directory are production browser modules for the graphical project portfolio. They are not a test runner and must not contain a parallel acceptance framework.

Portfolio domain, persistence, REST, Git and report contracts are verified by JUnit 5. Real-browser portfolio acceptance is implemented in `PortfolioUiAcceptanceIT` and executed by Maven Failsafe with the repository's Selenium/Testcontainers infrastructure.

Focused client regressions also belong to JUnit/Failsafe: `InventoryComparisonUiIT`, `PortfolioClientRoutingIT`, `PortfolioVersioningRecoveryIT`, `RequirementVersionReviewIT`, `PortfolioRequirementReviewIT` and `PortfolioMatrixReviewIT`. They render the actual Thymeleaf templates, load the production scripts, use the existing `BrowserSession`, and supply scoped HTTP responses for errors and delayed reads. They do not replace persistence, authorization or the full application workflow in `PortfolioUiAcceptanceIT`.

After a successful project selection, the job centre refreshes that project's queue. When several projects are visible, it also reads `GET /api/projects/analysis-jobs/recent` once per page visit. This returns the signed-in user's active jobs and 20 most recently finished jobs in the current repository, workspace and branch. Closing the page stops browser polling. The server continues accepted work, and returning to the portfolio reads its progress without resubmitting analysis or switching projects. Account-owned job details stay out of browser storage. The client verifies legacy ownerless routing hints with the server before displaying anything.

`PortfolioJobLifecycleTest` owns the focused polling and login recovery contracts in JUnit, using Maven's pinned Node runtime only as a VM driver for the packaged production scripts. Its test resource has no independent test runner or workflow selector. The real navigation and transport-abort regression remains in `PortfolioClientRoutingIT`.

The full workflow keeps the packaged application and Selenium containers as its default. The existing `-Ptest-local` profile runs the same test methods against a real, isolated Spring application and the local browser adapter. It also verifies the root and an actual `/taxonomy` servlet context sequentially. No separate portfolio runner or CI selection is introduced.

Portfolio-specific Node/Playwright workflow scripts are intentionally not permitted. `PortfolioTestArchitectureContractTest` enforces that boundary during the Maven build.
