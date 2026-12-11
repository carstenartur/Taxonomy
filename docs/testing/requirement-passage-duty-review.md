# Reviewing duty candidates after a requirement edit

In a requirement’s version comparison, select a source version and optionally a source snapshot. Compare it to the selected target version, then choose **Review target-version duties locally**. The comparison itself makes no inference calls. The local review orders changed passages first and displays the two nearest duty categories using English and German examples. A changed approval condition can affect an unchanged obligation elsewhere. Related passage numbers point to up to three changed passages for the reviewer to inspect.

Projects with a pinned model and catalogue can run the local passage review with an explicitly unassigned architecture brief. Assigning a brief creates a new cache scope.

Only an independently computed local interpretation can be reused. Its entire model input is the exact text of one passage. Reuse requires a unique unchanged occurrence, the same actor, portfolio scope, project, requirement, admitted model and catalogue, and the same loaded embedding identity. The in-process cache holds at most 256 entries and restarts cold. Opening the review for the first time evaluates all target passages. Ambiguous and edited occurrences are evaluated again. The review covers up to 64 passages, 24,000 UTF-16 code units per version and 1,024 units per target passage. Larger inputs and missing model capability offer the complete target analysis.

For a source snapshot, every previous duty is linked to its original passage and recorded witnesses. The review includes explicit actor, object and condition references and catalogue conditions where attributable. Any source edit requires a fresh whole-target decision on every old duty. The **Analyze the complete target version** action starts the ordinary architecture analysis for that version. Passage categories and nearest changed passages are review suggestions. They confer no coverage, proof, or architecture acceptance.

## Source selections and functional paths in a complete analysis

On a fresh full analysis, scoring offers numbered sentences and token boundaries for sources up to 4,096 UTF-16 units and 320 tokens. The responder can select a duty occurrence and its actor, object and condition in that sentence. A duty quote may be a sentence label such as `S2` or an atomic, contiguous token range such as `[8,13]`, written as a JSON string. The application resolves the selection against the exact admitted source. A range must stay within one offered sentence, and its actor, object and condition selections must stay within that duty quote. The provider receives an identifier derived specifically for source selections. The archive uses its existing SHA-256 of the original text. A missing field can be left open. Multi-sentence duties and longer inputs use the existing verbatim form. The saved duty includes the original wording and, for selections, its source fingerprint and offsets. Older saved analyses remain readable. An unfinished analysis admitted under a different scoring fingerprint requires a fresh full analysis under the current scoring policy.

Output language applies to generated explanations. The source-bound fields `duty.quote`, `duty.actor`, `duty.object` and `duty.condition` keep the original wording or an offered selection even when the explanation uses another language. The `requirement-node-assessment-v10` policy and v10 root/child completion schemas capture this contract. Choosing a source range avoids asking the model to reproduce the same duty wording for every catalogue node; it does not establish that the node is relevant.

An invalid passage or duty response gets at most one corrective completion through the same provider gateway, input budget, output-token limit and transport quota controls. Cancellation, elapsed runtime or memory pressure prevents another request. The correction uses the original complete question, with the previous response and its validation diagnostic marked as data; response-partition instructions are excluded. The correction must pass the complete evidence and scoring contract. Already validated claims must retain their source quotes and typed meaning, each rejected claim must remain represented, and a required duty cannot silently disappear from a supported claim. An unsupported duty can instead leave an explicit unresolved or non-applicable assessment. A second invalid reply leaves the assessment unscored and available for review; missing evidence never becomes a zero score. Bounded diagnostics retain the corrected reply first and the earlier invalid reply after it. Each physical completion receives its own provider quota reservation and transport journal/usage entry, although both belong to one logical assessment attempt.

The focused regressions reproduce the previously fatal `Duty fields must identify the original requirement` response using a translated actor that does not occur in the German source. They check a valid correction, exhausted correction, unchanged structured-output limits, cancellation before retry, exact atomic source offsets, and preservation of negation and source characters. Run them with:

```sh
./mvnw -pl taxonomy-analysis -am \
  -Dtest=LlmServiceBranchCoverageTest,RequirementAssessmentParserTest,RequirementDutyPromptTest,LlmTransportMeterTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

The default relation search can pursue a missing connection from the result side within the existing call and work limits. The proposal must carry the source-bound goal, actor, object and compatible state. The planner submits the proposed connection to ordinary navigation and verification. The stored flow distinguishes checked conditional steps, exact connections between two adjacent steps, and a complete path. A set of partial steps can be inspected even when the final path is open. A scoped report uses only witnesses available in its selected catalogue scope.

## Repeat the native model check

Provision the repository’s pinned multilingual MiniLM model using `.github/scripts/download-embedding-model.sh` and point `TAXONOMY_DUTY_REFERENCE_MODEL_DIR` to its directory. Run the following Maven checks from the repository root using the normal Maven environment.

```sh
./mvnw -pl taxonomy-app -am \
  -Dtest=PortfolioPassageDutyReviewTest,PortfolioVersionComparisonServiceTest,PortfolioFormActionsTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

In the native HTTP fixture the initial requirement has two passages. After adding a prerequisite for release, the loaded model evaluated one new passage and reused two prior interpretations. It ranked the new approval requirement as a constraint. Both historical duties required whole-source reassessment. The top-ranked categories for the two original passages were less informative, which is why the UI shows two suggested readings and the exact original text. Deterministic tests additionally cover repetitions, direct source-dependency edits, current access and model changes, and cold versus incremental equivalence.
