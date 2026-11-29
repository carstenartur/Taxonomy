# Live decision preview while writing

## Intent and authorization

The user requests an optional mode that shows the decision tree while editing a requirement and refreshes immediately at spaces, Enter or a full stop. This is a concrete extension of the already authorized progressive catalogue preview. Implement the supplied behavior without another permission gate; ordinary UI choices below are implementation decisions.

## Approach

Reuse the existing scoped local preview and its all-depth catalogue/embedding/prepared-relationship retrieval. Add a discoverable checkbox beside the requirement input; its state mirrors whether the existing preview disclosure is open. Opening either control enables the same live preview, and closing either cancels it. Default remains off. No new backend, model runtime or frontend framework is needed.

Keeping only the existing 300 ms debounce would leave a completed word waiting. Invoking generative inference for each boundary would delay the draft and incur unnecessary work. The chosen implementation flushes the local preview at word/sentence boundaries and retains the existing debounce for ordinary edits.

## Interaction contract

- Checkbox `analysisPreviewLive`, accessible label and description directly after `businessText`. Both checkbox surface and existing preview honor current feature/role controls. No persistence of requirement text or a new automatic generative opt-in.
- On committed input, whitespace, Enter/line breaks, `.`, `!`, `?`, and corresponding sentence punctuation trigger the local refresh without the ordinary debounce. Paste can trigger immediately. Other edits, including deletion, retain the 300 ms fallback.
- A repeated trailing space with the same trimmed text flushes an existing pending timer, but cannot create another request for an already displayed or in-flight identical source/text.
- Collapse bursts to the newest request, with at most one preview start per 150 ms. Typical word boundaries outside that interval have no extra delay. Keep existing zero-retry API behavior and abort/generation guards.
- Do not submit intermediate IME composition input. Composition completion schedules the committed value. Keyboard, mobile input and paste use input events, not only key events.
- Keep the last valid tree visible while a nonempty edit refreshes the same account/project/model/root context. Mark it updating and invalidate old assessed labels and mutation/detail actions immediately. A response for superseded text cannot become the current preview.
- Clear retained display on empty input, project/workspace/model/root/account/permission changes, unavailable source, or preview closure. Never display another context's retained evidence as the new selection.
- Preserve tree-region scroll/focus during ordinary same-context updates where feasible; do not alter saved analysis evidence or unrelated main-tree state. Existing opt-in background refinement keeps its own 1.5-second scheduling and provider checks.

## Verification

Behavioral tests cover boundary flush with trimmed-equal trailing space, Enter/punctuation/paste, debounce after deletion, burst coalescing, duplicate suppression, IME, stale replies, explicit off/collapse, retained-view authority and source clearing. Native EN/DE browser cases exercise typing in the actual template, visible tree updates, caret/focus/scroll, responsive layout and zero generative calls. Use existing Maven/JUnit ownership and one scoped independent review.
