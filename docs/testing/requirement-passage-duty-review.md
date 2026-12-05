# Reviewing duty candidates after a requirement edit

In a requirement’s version comparison, select a source version and optionally a source snapshot. Compare it to the selected target version, then choose **Review target-version duties locally**. The comparison itself makes no inference calls. The local review orders changed passages first and displays the two nearest duty categories using English and German examples. A changed approval condition can affect an unchanged obligation elsewhere. Related passage numbers point to up to three changed passages for the reviewer to inspect.

Projects with a pinned model and catalogue can run the local passage review with an explicitly unassigned architecture brief. Assigning a brief creates a new cache scope.

Only an independently computed local interpretation can be reused. Its entire model input is the exact text of one passage. Reuse requires a unique unchanged occurrence, the same actor, portfolio scope, project, requirement, admitted model and catalogue, and the same loaded embedding identity. The in-process cache holds at most 256 entries and restarts cold. Opening the review for the first time evaluates all target passages. Ambiguous and edited occurrences are evaluated again. The review covers up to 64 passages, 24,000 UTF-16 code units per version and 1,024 units per target passage. Larger inputs and missing model capability offer the complete target analysis.

For a source snapshot, every previous duty is linked to its original passage and recorded witnesses. The review includes explicit actor, object and condition references and catalogue conditions where attributable. Any source edit requires a fresh whole-target decision on every old duty. The **Analyze the complete target version** action starts the ordinary architecture analysis for that version. Passage categories and nearest changed passages are review suggestions. They confer no coverage, proof, or architecture acceptance.

## Repeat the native model check

Provision the repository’s pinned multilingual MiniLM model using `.github/scripts/download-embedding-model.sh` and point `TAXONOMY_DUTY_REFERENCE_MODEL_DIR` to its directory. Run the following Maven checks from the repository root using the normal Maven environment.

```sh
./mvnw -pl taxonomy-app -am \
  -Dtest=PortfolioPassageDutyReviewTest,PortfolioVersionComparisonServiceTest,PortfolioFormActionsTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

In the native HTTP fixture the initial requirement has two passages. After adding a prerequisite for release, the loaded model evaluated one new passage and reused two prior interpretations. It ranked the new approval requirement as a constraint. Both historical duties required whole-source reassessment. The top-ranked categories for the two original passages were less informative, which is why the UI shows two suggested readings and the exact original text. Deterministic tests additionally cover repetitions, direct source-dependency edits, current access and model changes, and cold versus incremental equivalence.
