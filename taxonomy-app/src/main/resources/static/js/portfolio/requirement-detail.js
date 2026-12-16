(function () {
    'use strict';

    const basePath = window.TaxonomyI18n?.getBasePath?.() || '';
    const applicationUrl = window.TaxonomyI18n?.resolveUrl || (path => path);
    const pathname = window.location.pathname;
    if (basePath && !pathname.startsWith(basePath + '/')) return;
    const match = pathname.slice(basePath.length).match(/^\/projects\/(\d+)\/requirements\/(\d+)$/);
    if (!match) return;
    const projectId = Number(match[1]);
    const requirementId = Number(match[2]);
    const locale = (new URLSearchParams(window.location.search).get('lang')
        || document.documentElement.lang || 'en').toLowerCase().startsWith('de') ? 'de' : 'en';
    const evidence = window.TaxonomySavedEvidencePerspectives;
    const route = {projectId, requirementId};
    const state = {
        project: null,
        requirement: null,
        versions: [],
        snapshots: [],
        selectedVersion: null,
        selectedSnapshot: null,
        snapshotDetail: null,
        snapshotContext: null,
        portfolio: null,
        account: null,
        copilotBusy: false,
        busy: 0,
        readGeneration: 0,
        snapshotGeneration: 0,
        comparisonGeneration: 0,
        loadingSnapshot: false,
        perspective: 'overview',
        affectedElement: '',
        readError: null,
        versionFormDirty: false
    };

    const text = {
        en: {
            loading: 'Loading…', matrices: 'Matrices',
            obligationAssessment: 'Obligation assessment', profile: 'Obligation profile',
            canonicalMembers: 'Elements in the selected model', meanRelevance: 'Mean relevance',
            noJudgments: 'No obligations were evaluated; this is not a completeness claim.',
            SATISFIED: 'Satisfied', VIOLATED: 'Violated', INCONCLUSIVE: 'Inconclusive',
            observedRequired: 'Observed / required', evidenceScope: 'Recorded evidence scope',
            detail: 'Requirement detail',
            newVersion: 'New version', open: 'Open decisions', textSource: 'Text & source',
            versions: 'Versions', analyses: 'Analyses', architecture: 'Taxonomy & architecture',
            decisions: 'Decisions', solutions: 'Solutions & products', currentText: 'Current requirement text',
            source: 'Original source fragment', noSource: 'No source fragment is recorded.',
            noVersions: 'No versions are available.', noSnapshots: 'No analysis snapshots are available.',
            chooseSnapshot: 'Choose an analysis snapshot.', snapshotUnavailable: 'This snapshot is unavailable for the selected requirement.',
            noMappings: 'No taxonomy mappings are available.', noRelations: 'No relation mappings are available.',
            noSolutions: 'No solution is currently linked to this requirement.',
            versionCreated: 'A new immutable version was created.', analysisQueued: 'Analysis was queued.',
            stale: 'The current requirement version has not been analysed.',
            unreviewed: 'Taxonomy mappings still require human review.',
            noConfirmedSolution: 'No confirmed solution covers this requirement.',
            sourceMissing: 'The current version has no source provenance.',
            allClear: 'No open decisions were derived from the current data.',
            taskCurrentVersion: 'Current version', taskRequirement: 'Requirement',
            taskUnverifiedAnalysis: 'No analysis could be verified for this version.',
            taskCurrentAnalysisPartial: 'The analysis for this version is incomplete. Review the retained result and remaining work.',
            taskCurrentAnalysisFailed: 'The analysis for this version failed. Review the saved status before deciding on another run.',
            taskCurrentAnalysisCancelled: 'The analysis for this version was cancelled. Review the retained result before deciding on another run.',
            taskUnverifiedAnalysisStatus: 'The result status of the analysis for this version could not be verified.',
            taskCurrentAnalysisNotDisplayed: 'The analysis for the current version is not displayed. Review it separately from the selected snapshot.',
            taskViewCurrentAnalysis: 'View analysis for current version', taskViewAnalyses: 'View saved analyses',
            taskRequirementOwner: 'Requirement owner', taskUnassigned: 'Unassigned',
            taskViewVersion: 'View current version', taskViewSource: 'View text and source',
            taskViewSolutions: 'View solutions', taskViewDecisions: 'View mapping decisions',
            taskNoArchitecture: 'This snapshot contains no architecture elements.',
            taskViewSnapshot: 'View saved snapshot', taskViewQuestions: 'Find saved analysis questions',
            provider: 'Provider', model: 'Model', created: 'Created', duration: 'Duration',
            baseline: 'Baseline', score: 'Score', relevance: 'Relevance', confidence: 'Confidence',
            origin: 'Origin', review: 'Review', action: 'Action', evidence: 'Evidence',
            node: 'Taxonomy node', relation: 'Relation', changeReason: 'Change reason',
            author: 'Author', page: 'Page', section: 'Section', sourceArtifact: 'Source artifact',
            snapshot: 'Snapshot', productCandidates: 'Product candidates', coverage: 'Coverage',
            decisionReport: 'Decision rationale report', reportDocx: 'Word (.docx)',
            reportHtml: 'HTML', reportJson: 'JSON',
            impactEvidence: 'Impact analysis evidence', impactVersion: 'Analysed requirement',
            impactCommit: 'Analysed Git checkpoint', impactRevision: 'Analysed model revision',
            impactSourceUnavailable: 'The original model reference was not recorded.',
            selected: 'Selected', retry: 'Retry failed analysis', comparePrevious: 'Compare with previous version',
            added: 'Added', removed: 'Removed', unchanged: 'Unchanged', permission: 'Your role cannot change this requirement.',
            failed: 'The operation failed.', resultOverview: 'Copilot result overview',
            mappedElements: 'Mapped elements', mappedRelations: 'Mapped relationships',
            openGaps: 'Open gaps', patternCoverage: 'Pattern coverage',
            compatibilityChecks: 'Open compatibility checks', meanRetainedRelevance: 'Mean retained relevance',
            assessmentMatches: 'Assessment matches', notEvaluated: 'Not evaluated for this result',
            recommendationConfidence: 'Recommendation confidence', confirmedElements: 'Confirmed elements',
            gapAnalysis: 'Gap analysis', anchorsEvaluated: 'Anchors evaluated',
            missingRelations: 'Missing relationships', coverageGaps: 'Coverage gaps',
            incompletePatterns: 'Incomplete patterns', highestPriority: 'Highest-priority findings',
            patternDetection: 'Detected patterns', matchedPatterns: 'Matched patterns',
            recommendation: 'Recommendation', proposedElements: 'Proposed elements',
            suggestedRelations: 'Suggested relationships', reasoning: 'Reasoning',
            technicalData: 'Technical snapshot data', clarifyAnalysis: 'Answer analysis questions…',
            clarifyArchitecture: 'Answer architecture questions…',
            modelEvidence: 'Model and catalogue used for analysis', projectCatalogue: 'Catalogue assigned to the project',
            executedCatalogue: 'Catalogue used for analysis', definitionVersion: 'Catalogue definition version',
            modelRevision: 'Architecture model revision', briefVersion: 'Architecture brief version',
            profileVersions: 'Profile references', requestedScope: 'Requested analysis scope', executedScope: 'Executed analysis scope',
            allRoots: 'All catalogue roots', fullMode: 'Taxonomies and relations', taxonomiesOnly: 'Taxonomies only',
            technicalDataHint: 'Condensed provider-neutral diagnostics. Use the JSON report for the complete payload.',
            openWorkbench: 'Inspect saved architecture', direct: 'Direct',
            sourceNode: 'Source node', expectedRelation: 'Expected relationship',
            targetArea: 'Target area', descriptionLabel: 'Description',
            nodeCode: 'Node code', nodeTitle: 'Title', taxonomyRoot: 'Taxonomy root', coverageScore: 'Coverage score',
            gapDescription: 'Gap description', patternDescription: 'Pattern description',
            missingElement: 'Missing element',
            executionStatus: 'Analysis run',
            emptyArchitectureReviewed: 'Review complete. No architecture was substantiated within the reviewed catalogue scope. Check the original duties against the available catalogue components and document missing roles, information objects or handoffs before starting a new analysis.',
            emptyArchitectureUnresolved: 'This snapshot contains no substantiated architecture elements. Check the recorded analysis scope, outstanding questions and review progress.',
            emptyArchitecture: 'This snapshot contains no architecture elements. To obtain a diagram, run the selected requirement version again with the architecture view enabled.',
            openSnapshotQuestions: 'This snapshot contains open domain questions. Review the answers before handing over the architecture.',
            relationSearch: 'Relationship search', relationBudgetTotal: 'Total budget',
            relationBudgetNew: 'New evaluations in this execution', relationBudgetInitial: 'Initial budget',
            relationTasks: 'search tasks complete', relationUnresolved: 'unresolved', relationPending: 'pending',
            relationPartial: 'Further search work or domain questions remain open. Saved answers are retained. Budget consumption does not measure completed work.',
            relationTimeLimit: 'Time limit reached. This analysis run has ended. The saved partial result is retained; review the remaining search work.',
            analysisTimeLimit: 'Time limit reached. This analysis run has ended. The saved partial result is retained; review the remaining assessments.',
            relationExhausted: 'Search tasks were processed under the configured search policy. This is not a completeness proof; all relationships remain proposals.',
            broadComparison: 'This large changed block is shown as a complete replacement. Every line is retained for review.',
            savedEvidence: 'Saved architecture evidence', overview: 'Overview',
            openAssessments: 'Which assessments are open?', conditionalRelations: 'Which relationships have conditions?',
            snapshotChanges: 'What changed?', unknownReview: 'Review status unknown',
            noneOpenReview: 'No saved mappings are marked as proposed or unreviewed.',
            noConditionReport: 'Relationship search evidence was not recorded. Conditions are unknown.',
            noRecordedCondition: 'No relationship in this report has a recorded condition.',
            unknownConditions: 'Relationships with no recorded condition',
            unknownReportStatus: 'The completeness of this relationship search is unknown.',
            contributionCondition: 'Contribution condition', evaluationCondition: 'Evaluation condition',
            preparedCondition: 'Catalogue condition', requirementQuote: 'Requirement quote',
            contributionQuote: 'Contribution quote', evaluationQuote: 'Evaluation quote',
            catalogueSource: 'Saved catalogue hypothesis', catalogueRevision: 'Catalogue revision',
            preparationId: 'Preparation', applicability: 'Applicability', unknown: 'Unknown',
            modelFingerprint: 'Model fingerprint', policyFingerprint: 'Policy fingerprint',
            alternativeGroup: 'Alternative group', necessity: 'Necessity', reportOutcome: 'Evaluation outcome',
            chooseBaseline: 'Choose an earlier snapshot', compareSnapshots: 'Compare snapshots',
            noBaseline: 'No earlier snapshot is available in this requirement, workspace and branch.',
            comparisonUnavailable: 'This comparison is unavailable.',
            comparisonIncomplete: 'At least one snapshot may contain incomplete evidence. The comparison shows recorded differences.',
            savedEvidenceIncomplete: 'The snapshot may contain incomplete evidence.',
            addedElements: 'Elements added', removedElements: 'Elements removed',
            addedRelations: 'Directed relationships added', removedRelations: 'Directed relationships removed',
            scoreChanges: 'Assessment changes', effectiveScore: 'Effective score', rawScore: 'Raw score',
            scoreKind: 'Score kind', parentScore: 'Parent and score',
            basisChanges: 'Changes to the analysis basis', taxonomyBasis: 'Taxonomy', promptBasis: 'Prompts',
            changed: 'Changed', noArchitectureChanges: 'No recorded element, relationship or assessment changes.',
            affectedRequirements: 'Find affected requirements', affectedElement: 'Saved element',
            chooseAffected: 'Choose an element',
            chooseAffectedElement: 'Choose a saved element to look up affected requirements.',
            affectedSourceUnavailable: 'The exact saved repository, workspace, branch or Git checkpoint is unavailable.'
        },
        de: {
            loading: 'Wird geladen…', matrices: 'Matrizen',
            obligationAssessment: 'Pflichtenbewertung', profile: 'Pflichtenprofil',
            canonicalMembers: 'Elemente im gewählten Modell', meanRelevance: 'Mittlere Relevanz',
            noJudgments: 'Keine Pflichten wurden bewertet; dies ist keine Vollständigkeitsbehauptung.',
            SATISFIED: 'Erfüllt', VIOLATED: 'Verletzt', INCONCLUSIVE: 'Ungeklärt',
            observedRequired: 'Beobachtet / erforderlich', evidenceScope: 'Gespeicherter Evidenzbereich',
            detail: 'Anforderungsdetails',
            newVersion: 'Neue Version', open: 'Offene Entscheidungen', textSource: 'Text & Quelle',
            versions: 'Versionen', analyses: 'Analysen', architecture: 'Taxonomie & Architektur',
            decisions: 'Entscheidungen', solutions: 'Lösungen & Produkte', currentText: 'Aktueller Anforderungstext',
            source: 'Ursprüngliches Quellfragment', noSource: 'Es ist kein Quellfragment hinterlegt.',
            noVersions: 'Es sind keine Versionen verfügbar.', noSnapshots: 'Es sind keine Analyse-Snapshots verfügbar.',
            chooseSnapshot: 'Einen Analyse-Snapshot auswählen.', snapshotUnavailable: 'Dieser Snapshot ist für die ausgewählte Anforderung nicht verfügbar.',
            noMappings: 'Es sind keine Taxonomiezuordnungen verfügbar.', noRelations: 'Es sind keine Beziehungszuordnungen verfügbar.',
            noSolutions: 'Dieser Anforderung ist derzeit keine Lösung zugeordnet.',
            versionCreated: 'Eine neue unveränderliche Version wurde angelegt.', analysisQueued: 'Die Analyse wurde eingereiht.',
            stale: 'Die aktuelle Anforderungsversion wurde noch nicht analysiert.',
            unreviewed: 'Taxonomiezuordnungen benötigen noch eine menschliche Prüfung.',
            noConfirmedSolution: 'Keine bestätigte Lösung deckt diese Anforderung ab.',
            sourceMissing: 'Für die aktuelle Version fehlt die Quellenprovenienz.',
            allClear: 'Aus den aktuellen Daten wurden keine offenen Entscheidungen abgeleitet.',
            taskCurrentVersion: 'Aktuelle Version', taskRequirement: 'Anforderung',
            taskUnverifiedAnalysis: 'Für diese Version konnte keine Analyse verifiziert werden.',
            taskCurrentAnalysisPartial: 'Die Analyse dieser Version ist unvollständig. Prüfen Sie den erhaltenen Teilstand und die offene Arbeit.',
            taskCurrentAnalysisFailed: 'Die Analyse dieser Version ist fehlgeschlagen. Prüfen Sie den gespeicherten Status, bevor Sie über einen weiteren Lauf entscheiden.',
            taskCurrentAnalysisCancelled: 'Die Analyse dieser Version wurde abgebrochen. Prüfen Sie den erhaltenen Stand, bevor Sie über einen weiteren Lauf entscheiden.',
            taskUnverifiedAnalysisStatus: 'Der Ergebnisstatus der Analyse dieser Version konnte nicht verifiziert werden.',
            taskCurrentAnalysisNotDisplayed: 'Die Analyse der aktuellen Version wird nicht angezeigt. Prüfen Sie sie getrennt vom ausgewählten Snapshot.',
            taskViewCurrentAnalysis: 'Analyse der aktuellen Version ansehen', taskViewAnalyses: 'Gespeicherte Analysen ansehen',
            taskRequirementOwner: 'Anforderungsverantwortung', taskUnassigned: 'Nicht zugewiesen',
            taskViewVersion: 'Aktuelle Version ansehen', taskViewSource: 'Text und Quelle ansehen',
            taskViewSolutions: 'Lösungen ansehen', taskViewDecisions: 'Zuordnungsentscheidungen ansehen',
            taskNoArchitecture: 'Dieser Snapshot enthält keine Architekturelemente.',
            taskViewSnapshot: 'Gespeicherten Snapshot ansehen', taskViewQuestions: 'Gespeicherte Analysefragen finden',
            provider: 'Provider', model: 'Modell', created: 'Erstellt', duration: 'Laufzeit',
            baseline: 'Baseline', score: 'Score', relevance: 'Relevanz', confidence: 'Konfidenz',
            origin: 'Herkunft', review: 'Prüfung', action: 'Maßnahme', evidence: 'Evidenz',
            node: 'Taxonomieknoten', relation: 'Beziehung', changeReason: 'Änderungsgrund',
            author: 'Autor', page: 'Seite', section: 'Abschnitt', sourceArtifact: 'Quellartefakt',
            snapshot: 'Snapshot', productCandidates: 'Produktkandidaten', coverage: 'Abdeckung',
            decisionReport: 'Hierarchischer Entscheidungsbericht', reportDocx: 'Word (.docx)',
            reportHtml: 'HTML', reportJson: 'JSON',
            impactEvidence: 'Belege zur Auswirkungsanalyse', impactVersion: 'Analysierte Anforderung',
            impactCommit: 'Analysierter Git-Stand', impactRevision: 'Analysierte Modellrevision',
            impactSourceUnavailable: 'Der ursprüngliche Modellstand wurde nicht aufgezeichnet.',
            selected: 'Ausgewählt', retry: 'Fehlgeschlagene Analyse wiederholen', comparePrevious: 'Mit vorheriger Version vergleichen',
            added: 'Hinzugefügt', removed: 'Entfernt', unchanged: 'Unverändert', permission: 'Ihre Rolle darf diese Anforderung nicht ändern.',
            failed: 'Die Operation ist fehlgeschlagen.', resultOverview: 'Copilot-Ergebnisübersicht',
            mappedElements: 'Zugeordnete Elemente', mappedRelations: 'Zugeordnete Beziehungen',
            openGaps: 'Offene Lücken', patternCoverage: 'Musterabdeckung',
            compatibilityChecks: 'Offene Kompatibilitätsprüfungen', meanRetainedRelevance: 'Mittlere gespeicherte Relevanz',
            assessmentMatches: 'Bewertungstreffer', notEvaluated: 'Für dieses Ergebnis nicht bewertet',
            recommendationConfidence: 'Konfidenz der Empfehlung', confirmedElements: 'Bestätigte Elemente',
            gapAnalysis: 'Lückenanalyse', anchorsEvaluated: 'Bewertete Anker',
            missingRelations: 'Fehlende Beziehungen', coverageGaps: 'Abdeckungslücken',
            incompletePatterns: 'Unvollständige Muster', highestPriority: 'Wichtigste Befunde',
            patternDetection: 'Erkannte Muster', matchedPatterns: 'Erfüllte Muster',
            recommendation: 'Empfehlung', proposedElements: 'Vorgeschlagene Elemente',
            suggestedRelations: 'Vorgeschlagene Beziehungen', reasoning: 'Begründung',
            technicalData: 'Technische Snapshot-Daten', clarifyAnalysis: 'Analysefragen beantworten…',
            clarifyArchitecture: 'Architekturfragen beantworten…',
            modelEvidence: 'Modell und Katalog der Analyse', projectCatalogue: 'Katalogzuordnung im Projekt',
            executedCatalogue: 'Ausgeführte Kataloggeneration', definitionVersion: 'Version der Katalogdefinition',
            modelRevision: 'Revision des Architekturmodells', briefVersion: 'Version des Architekturauftrags',
            profileVersions: 'Profilreferenzen', requestedScope: 'Beauftragter Analyseumfang', executedScope: 'Ausgeführter Analyseumfang',
            allRoots: 'Alle Katalogwurzeln', fullMode: 'Taxonomien und Beziehungen', taxonomiesOnly: 'Nur Taxonomien',
            technicalDataHint: 'Verdichtete anbieterneutrale Diagnosedaten. Der JSON-Bericht enthält die vollständigen Nutzdaten.',
            openWorkbench: 'Gespeicherte Architektur untersuchen', direct: 'Direkt',
            sourceNode: 'Quellknoten', expectedRelation: 'Erwartete Beziehung',
            targetArea: 'Zielbereich', descriptionLabel: 'Beschreibung',
            nodeCode: 'Knotencode', nodeTitle: 'Titel', taxonomyRoot: 'Taxonomiewurzel', coverageScore: 'Abdeckungswert',
            gapDescription: 'Lückenbeschreibung', patternDescription: 'Musterbeschreibung',
            missingElement: 'Fehlendes Element',
            executionStatus: 'Analyseausführung',
            emptyArchitectureReviewed: 'Prüfung abgeschlossen. Für den geprüften Katalogumfang ist keine Architektur belegt. Gleichen Sie die Quellpflichten mit den verfügbaren Katalogelementen ab und halten Sie fehlende Rollen, Informationsobjekte oder Übergaben vor einer neuen Analyse fest.',
            emptyArchitectureUnresolved: 'Dieser Stand enthält keine belegten Architekturelemente. Prüfen Sie den gespeicherten Analyseumfang, offene Fragen und den Prüffortschritt.',
            emptyArchitecture: 'Dieser Snapshot enthält keine Architekturelemente. Für ein Diagramm die gewählte Anforderungsversion erneut mit aktivierter Architekturansicht analysieren.',
            openSnapshotQuestions: 'Dieser Snapshot enthält offene Fachfragen. Vor der Übergabe der Architektur die Antworten fachlich prüfen.',
            relationSearch: 'Relationssuche', relationBudgetTotal: 'Gesamtbudget',
            relationBudgetNew: 'Neue Prüfungen dieses Durchlaufs', relationBudgetInitial: 'Startbudget',
            relationTasks: 'Suchaufträge abgeschlossen', relationUnresolved: 'ungeklärt', relationPending: 'ausstehend',
            relationPartial: 'Weitere Sucharbeit oder fachliche Fragen sind offen. Gespeicherte Antworten bleiben erhalten. Der Budgetverbrauch misst nicht die erledigte Arbeit.',
            relationTimeLimit: 'Zeitgrenze erreicht. Dieser Analyselauf ist beendet. Der gespeicherte Teilstand bleibt erhalten; prüfen Sie die noch offene Sucharbeit.',
            analysisTimeLimit: 'Zeitgrenze erreicht. Dieser Analyselauf ist beendet. Der gespeicherte Teilstand bleibt erhalten; prüfen Sie die noch ausstehenden Bewertungen.',
            relationExhausted: 'Die Suchaufträge wurden nach der eingestellten Suchstrategie bearbeitet. Das ist kein Vollständigkeitsnachweis; alle Beziehungen bleiben Vorschläge.',
            broadComparison: 'Dieser große Änderungsblock wird vollständig als Ersetzung angezeigt. Alle Zeilen bleiben für die Prüfung erhalten.',
            savedEvidence: 'Gespeicherte Architekturevidenz', overview: 'Übersicht',
            openAssessments: 'Welche Bewertungen sind offen?', conditionalRelations: 'Welche Beziehungen haben Bedingungen?',
            snapshotChanges: 'Was hat sich geändert?', unknownReview: 'Prüfstatus unbekannt',
            noneOpenReview: 'Keine gespeicherte Zuordnung ist als vorgeschlagen oder ungeprüft gekennzeichnet.',
            noConditionReport: 'Zur Beziehungssuche wurde keine Evidenz gespeichert. Die Bedingungen sind unbekannt.',
            noRecordedCondition: 'Für keine Beziehung in diesem Bericht wurde eine Bedingung gespeichert.',
            unknownConditions: 'Beziehungen ohne gespeicherte Bedingung',
            unknownReportStatus: 'Die Vollständigkeit dieser Beziehungssuche ist unbekannt.',
            contributionCondition: 'Bedingung des Beitrags', evaluationCondition: 'Bedingung der Bewertung',
            preparedCondition: 'Katalogbedingung', requirementQuote: 'Anforderungszitat',
            contributionQuote: 'Beitragszitat', evaluationQuote: 'Bewertungszitat',
            catalogueSource: 'Gespeicherte Kataloghypothese', catalogueRevision: 'Katalogrevision',
            preparationId: 'Vorbereitung', applicability: 'Anwendbarkeit', unknown: 'Unbekannt',
            modelFingerprint: 'Modellfingerabdruck', policyFingerprint: 'Richtlinienfingerabdruck',
            alternativeGroup: 'Alternativgruppe', necessity: 'Notwendigkeit', reportOutcome: 'Bewertungsergebnis',
            chooseBaseline: 'Früheren Snapshot auswählen', compareSnapshots: 'Snapshots vergleichen',
            noBaseline: 'Für dieselbe Anforderung, denselben Arbeitsbereich und denselben Branch ist kein früherer Snapshot verfügbar.',
            comparisonUnavailable: 'Dieser Vergleich ist nicht verfügbar.',
            comparisonIncomplete: 'Mindestens ein Snapshot kann unvollständige Evidenz enthalten. Der Vergleich zeigt die gespeicherten Unterschiede.',
            savedEvidenceIncomplete: 'Der Snapshot kann unvollständige Evidenz enthalten.',
            addedElements: 'Hinzugefügte Elemente', removedElements: 'Entfernte Elemente',
            addedRelations: 'Hinzugefügte gerichtete Beziehungen', removedRelations: 'Entfernte gerichtete Beziehungen',
            scoreChanges: 'Bewertungsänderungen', effectiveScore: 'Effektiver Score', rawScore: 'Rohscore',
            scoreKind: 'Scoretyp', parentScore: 'Übergeordnetes Element und Score',
            basisChanges: 'Änderungen der Analysegrundlage', taxonomyBasis: 'Taxonomie', promptBasis: 'Prompts',
            changed: 'Geändert', noArchitectureChanges: 'Keine gespeicherten Änderungen an Elementen, Beziehungen oder Bewertungen.',
            affectedRequirements: 'Betroffene Anforderungen finden', affectedElement: 'Gespeichertes Element',
            chooseAffected: 'Ein Element auswählen',
            chooseAffectedElement: 'Ein gespeichertes Element auswählen, um betroffene Anforderungen zu suchen.',
            affectedSourceUnavailable: 'Das genaue Repository, der Arbeitsbereich, der Branch oder der Git-Stand des Snapshots ist nicht verfügbar.'
        }
    };

    let pageActive = true, eventsWired = false, suspendedSelection;
    let readinessContext, readiness = newReadiness();

    function newReadiness() {
        let resolve, reject;
        const promise = new Promise((accept, fail) => { resolve = accept; reject = fail; });
        // The primary page can fail before any optional add-on requests readiness.
        promise.catch(() => {});
        return {promise, resolve, reject};
    }

    function currentScope() {
        const scope = window.TaxonomyArchitectureWorkflow?.getScope?.() || {};
        return JSON.stringify([scope.repositoryId, scope.workspaceId, scope.workspaceScopeKey, scope.branch]);
    }

    window.addEventListener?.('pagehide', event => {
        pageActive = false;
        readiness.reject(superseded());
        state.readGeneration++;
        state.snapshotGeneration++;
        state.comparisonGeneration++;
        if (!event.persisted) return;
        suspendedSelection ??= {summary: state.selectedSnapshot, element: state.affectedElement, scope: currentScope()};
        state.snapshotContext = null;
        state.loadingSnapshot = false;
        state.snapshots = [];
        renderSnapshots();
        if (state.requirement) renderTasks();
    });
    window.addEventListener?.('pageshow', event => {
        if (!event.persisted || pageActive) return;
        pageActive = true;
        readiness = newReadiness();
        initialize(suspendedSelection);
    });
    document.addEventListener('DOMContentLoaded', () => initialize());
    // Read-only adoption refresh must not reset the separate new-version form.
    // The parsed route is shared so page add-ons never re-implement route parsing.
    window.TaxonomyRequirementDetail = {
        route: Object.freeze({projectId: projectId, requirementId: requirementId}),
        whenReady: () => readiness.promise.then(route => {
            if (!pageActive || window.location.pathname !== pathname || !readinessContext?.()) throw superseded();
            return route;
        }),
        architectureQuestionsFor: (id, version) => {
            const selected = state.snapshotDetail?.summary;
            if (!state.account?.architectureMutationAllowed || state.loadingSnapshot || !state.snapshotContext?.()
                    || selected?.id !== id || selected.requirementVersionId !== version) return null;
            return window.TaxonomyRequirementEvidence.hasArchitectureQuestions(state.snapshotDetail.analysis);
        },
        refreshAfterAdoption: () => loadAll(true),
        setCopilotBusy: busy => {
            state.copilotBusy = Boolean(busy);
            const action = document.getElementById('reanalyzeRequirement');
            if (action) {
                action.disabled = state.copilotBusy;
                action.title = state.copilotBusy ? (locale === 'de'
                    ? 'Die Copilot-Vollanalyse läuft. Warten Sie auf das Ergebnis oder brechen Sie den Vorgang ab.'
                    : 'Copilot full analysis is running. Wait for the result or cancel the operation.') : '';
            }
        }
    };

    function t(key) { return (text[locale] && text[locale][key]) || text.en[key] || key; }

    async function initialize(resume) {
        const ready = readiness;
        const current = () => pageActive && ready === readiness && window.location.pathname === pathname
            && (!resume || resume.scope === currentScope());
        try {
            await window.TaxonomyI18n.ready();
            await window.TaxonomyArchitectureLifecycle?.ready?.();
            if (!current()) throw superseded();
            window.TaxonomyAppChrome?.updateContext({project: {id: projectId}});
            if (!eventsWired) {
                translateSurface();
                wireEvents();
                window.TaxonomyCandidateEvidence?.wireReviewOptions?.();
                eventsWired = true;
            }
            await loadAll(Boolean(resume), {preserveVersionSelection: Boolean(resume)});
            if (!current()) throw superseded();
            if (state.readError) throw state.readError;
            const parameters = new URLSearchParams(window.location.search);
            const requestedSnapshot = parameters.get('snapshot');
            if (resume?.summary) {
                const authorized = evidence.authorizedSnapshot(state.snapshots, requestedSnapshot, route);
                if (!evidence.sameSnapshot(authorized, resume.summary)) throw new Error(t('snapshotUnavailable'));
                await selectSnapshot(authorized.id, resume.element);
                if (!state.snapshotContext?.()) throw superseded();
            } else if (requestedSnapshot) {
                const returnedToEvidence = window.location.hash === '#savedEvidenceQuestions';
                await selectSnapshot(requestedSnapshot, returnedToEvidence ? parameters.get('element') : null);
                activateDetailTab(returnedToEvidence ? 'architecture-tab' : 'analyses-tab');
                if (returnedToEvidence && state.snapshotDetail) document.getElementById('affectedElement')?.focus();
            } else if (state.snapshots.length) {
                await selectSnapshot(state.snapshots[0].id);
            }
            if (state.readError) throw state.readError;
            if (!current()) throw superseded();
            readinessContext = window.TaxonomyApiClient.captureContext();
            ready.resolve(window.TaxonomyRequirementDetail.route);
        } catch (error) {
            ready.reject(error);
            if (current() && !state.readError && error.code !== 'ABORTED') showError(error);
        } finally {
            if (current()) suspendedSelection = null;
        }
    }

    function superseded() {
        return Object.assign(new Error('Requirement detail context was superseded'), {code: 'ABORTED'});
    }

    function translateSurface() {
        document.documentElement.lang = locale;
        document.title = t('detail') + ' — Taxonomy';
        document.querySelector('.skip-link').textContent = locale === 'de'
            ? 'Zu den Anforderungsdetails springen' : 'Skip to requirement detail';
        document.getElementById('matrixLink').textContent = t('matrices');
        document.getElementById('newVersionButton').textContent = t('newVersion');
        document.getElementById('tasksHeading').textContent = t('open');
        setTabText('text-tab', t('textSource'));
        setTabText('versions-tab', t('versions'));
        setTabText('analyses-tab', t('analyses'));
        setTabText('architecture-tab', t('architecture'));
        setTabText('decisions-tab', t('decisions'));
        setTabText('solutions-tab', t('solutions'));
        document.querySelector('#textPane h2').textContent = t('currentText');
        document.querySelectorAll('#textPane h2')[1].textContent = t('source');
    }

    function setTabText(id, value) { document.getElementById(id).textContent = value; }


    function activateDetailTab(tabId) {
        const trigger = document.getElementById(tabId);
        if (!trigger) return;
        if (window.bootstrap && window.bootstrap.Tab) {
            window.bootstrap.Tab.getOrCreateInstance(trigger).show();
        } else {
            trigger.click();
        }
    }

    function revealDetailTab(tabs, tab) {
        if (tab?.getAttribute?.('role') !== 'tab' || tab.getAttribute('aria-selected') !== 'true'
                || tab.closest('[role="tablist"]') !== tabs || tabs.scrollWidth <= tabs.clientWidth) return;

        // Bootstrap activates keyboard tabs without scrolling focus. Move only this tab strip.
        const strip = tabs.getBoundingClientRect();
        const selected = tab.getBoundingClientRect();
        const style = window.getComputedStyle(tabs);
        const viewportLeft = strip.left + tabs.clientLeft;
        const viewportRight = Math.min(strip.right, viewportLeft + tabs.clientWidth);
        const left = selected.left - viewportLeft - (parseFloat(style.paddingLeft) || 0);
        const right = selected.right - viewportRight + (parseFloat(style.paddingRight) || 0);
        const offset = left < 0 ? Math.floor(left) : Math.max(0, Math.ceil(right));
        if (offset) tabs.scrollBy({left: offset, behavior: 'instant'});
    }

    function wireEvents() {
        const detailTabs = document.getElementById('detailTabs');
        detailTabs.addEventListener('shown.bs.tab', event => revealDetailTab(detailTabs, event.target));
        document.getElementById('jumpToRequirementText').addEventListener('click', () => {
            document.getElementById('text-tab').click();
            document.getElementById('textPane').focus({preventScroll: true});
        });
        document.getElementById('newVersionForm').addEventListener('submit', createVersion);
        document.getElementById('newVersionForm').addEventListener('input', () => { state.versionFormDirty = true; });
        document.getElementById('newVersionModal').addEventListener('show.bs.modal', () => {
            clearNewVersionError();
            window.TaxonomyRequirementIntake.attach(document.getElementById('newVersionForm'), {
                textElement:document.getElementById('versionText'),projectId:projectId,versionTarget:state.versionDraftBase
            });
        });
        document.getElementById('reanalyzeRequirement').addEventListener('click', analyzeRequirement);
        document.getElementById('versionList').addEventListener('click', event => {
            const button = event.target.closest('[data-version-id]');
            if (button) selectVersion(Number(button.dataset.versionId));
        });
        document.getElementById('snapshotList').addEventListener('click', event => {
            const button = event.target.closest('[data-snapshot-id]');
            if (button && pageActive && !suspendedSelection) selectSnapshot(button.dataset.snapshotId);
        });
        document.getElementById('taskList').addEventListener('click', navigateToTask);
        const questions = document.getElementById('savedEvidenceQuestions');
        ['taxonomy:entity-context-changed', 'taxonomy:repository-context-changed',
            'taxonomy:architecture-source-changed', 'taxonomy-api-auth-failure'].forEach(event => {
            document.addEventListener(event, revokeStaleSnapshotContext);
        });
        questions.addEventListener('click', event => {
            const button = event.target.closest('[data-evidence-perspective]');
            if (button) showSavedPerspective(button.dataset.evidencePerspective);
            if (event.target.closest('#affectedRequirements') && !state.snapshotContext?.()) {
                event.preventDefault();
                revokeStaleSnapshotContext();
            }
        });
        questions.addEventListener('change', event => {
            if (event.target.id === 'affectedElement') {
                state.affectedElement = event.target.value;
                updateAffectedRequirements();
            } else if (event.target.id === 'snapshotBaseline') {
                state.comparisonGeneration++;
                document.getElementById('snapshotComparisonResult').textContent = '';
                document.getElementById('compareSnapshots').disabled = !event.target.value;
            }
        });
        questions.addEventListener('submit', event => {
            if (event.target.id !== 'snapshotComparison') return;
            event.preventDefault();
            compareSavedSnapshots();
        });
        document.getElementById('snapshotDetail').addEventListener('click', event => {
            const button = event.target.closest('[data-decision-report-format]');
            if (button) downloadDecisionReport(button.dataset.decisionReportFormat);
            const version = event.target.closest('[data-snapshot-version]');
            if (version) {
                selectVersion(Number(version.dataset.snapshotVersion));
                activateDetailTab('versions-tab');
                document.getElementById('versions-tab').focus();
            }
        });
    }

    async function loadAll(preserveVersionForm = false, {preserveVersionSelection = false} = {}) {
        const generation = ++state.readGeneration;
        state.readError = null;
        setBusy(true);
        try {
            const [project, requirement, versions, snapshots, portfolio, account] = await Promise.all([
                api().getProject(projectId),
                api().getRequirement(projectId, requirementId),
                api().listRequirementVersions(projectId, requirementId),
                api().listRequirementSnapshots(projectId, requirementId),
                api().getProjectPortfolio(projectId),
                api().getAccount()
            ]);
            if (generation !== state.readGeneration) return;
            if (project?.id !== projectId || requirement?.id !== requirementId) throw new Error(t('failed'));
            Object.assign(state, { project, requirement, versions, snapshots, portfolio, account });
            const retainedVersion = preserveVersionSelection
                && versions.find(version => version.id === state.selectedVersion?.id);
            state.selectedVersion = retainedVersion || requirement.currentVersion || versions[0] || null;
            // Check after the read: the user may have opened or edited the form
            // while the background request was in flight. Avoid even resetting
            // the value of an active textarea, which would also move its caret.
            const keepDraft = preserveVersionForm || state.versionFormDirty
                || document.getElementById('newVersionModal').classList.contains('show');
            renderAll(keepDraft);
        } catch (error) {
            if (generation === state.readGeneration) {
                state.readError = error;
                if (error.code !== 'ABORTED') showError(error);
            }
        } finally {
            setBusy(false);
        }
    }

    function renderAll(preserveVersionForm) {
        const requirement = state.requirement;
        window.TaxonomyAppChrome?.updateContext({project:{id:state.project.id,key:state.project.projectKey,title:state.project.title},
            requirement:{id:requirement.id,key:requirement.requirementKey,title:requirement.title,
                version:requirement.currentVersion?.versionNumber,versionId:requirement.currentVersionId || requirement.currentVersion?.id}});
        document.getElementById('matrixLink').href = applicationUrl(`/projects/${projectId}/matrices?lang=${locale}`);
        document.getElementById('requirementKey').textContent = requirement.requirementKey;
        document.getElementById('requirementStatus').textContent = humanize(requirement.status);
        document.getElementById('requirementReview').textContent = humanize(requirement.reviewStatus);
        window.TaxonomyAppChrome?.setStatus('requirementStatus',requirement.status);
        window.TaxonomyAppChrome?.setStatus('requirementReview',requirement.reviewStatus);
        document.getElementById('requirementKey').className = 'taxonomy-entity-key';
        document.getElementById('requirementHeading').textContent = requirement.title;
        document.getElementById('requirementMeta').textContent = [
            state.project.projectKey + ' — ' + state.project.title,
            humanize(requirement.requirementType),
            humanize(requirement.criticality),
            requirement.ownerUsername || '—'
        ].join(' · ');
        renderCurrentText(preserveVersionForm);
        renderVersions();
        renderSnapshots();
        renderDecisions();
        renderTasks();
        renderSolutions();
        applyCapabilities();
    }

    function renderCurrentText(preserveVersionForm) {
        const version = state.requirement.currentVersion;
        document.getElementById('currentText').textContent = version ? version.text : '—';
        const source = version && version.source;
        // An early-opened form retains its text, but still needs the first
        // authoritative version as its base. Later refreshes retain that base.
        if (!preserveVersionForm || !state.versionDraftBase) captureVersionDraftBase(version);
        if (!preserveVersionForm) {
            document.getElementById('versionText').value = version ? version.text : '';
            document.getElementById('sourceSection').value = source?.sectionReference || '';
            document.getElementById('sourcePage').value = source?.pageNumber || '';
            document.getElementById('sourceOriginal').value = source?.originalText || '';
        }
        const metadata = document.getElementById('sourceMetadata');
        metadata.textContent = '';
        if (!source) {
            document.getElementById('sourceText').textContent = t('noSource');
            return;
        }
        addDefinition(metadata, t('sourceArtifact'), source.sourceArtifactId || '—');
        addDefinition(metadata, t('section'), source.sectionReference || '—');
        addDefinition(metadata, t('page'), source.pageNumber || '—');
        document.getElementById('sourceText').textContent = source.originalText || t('noSource');
    }

    function renderVersions() {
        const list = document.getElementById('versionList');
        list.textContent = '';
        if (!state.versions.length) {
            updateVersionSelection();
            return renderEmpty(list, t('noVersions'));
        }
        state.versions.forEach(version => {
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'list-group-item list-group-item-action';
            button.dataset.versionId = version.id;
            button.innerHTML = `<div class="d-flex justify-content-between gap-2"><strong>v${version.versionNumber}</strong>`
                + `<span class="small">${escapeHtml(formatDate(version.createdAt))}</span></div>`
                + `<div class="small version-change-reason text-body-secondary">${escapeHtml(version.changeReason || '—')}</div>`;
            list.appendChild(button);
        });
        updateVersionSelection();
        renderVersionDetail(state.selectedVersion);
    }

    function selectVersion(id) {
        state.selectedVersion = state.versions.find(version => version.id === id) || null;
        updateVersionSelection();
        renderVersionDetail(state.selectedVersion);
    }

    function updateVersionSelection() {
        const version = state.selectedVersion;
        const action = document.getElementById('reanalyzeRequirement');
        const number = version?.versionNumber ?? '—';
        const label = locale === 'de' ? 'Version ' + number + ' analysieren' : 'Analyze version ' + number;
        action.textContent = label;
        action.setAttribute('aria-label', label);
        const hint = document.getElementById('analysisVersionHint');
        if (hint) {
            const current = state.requirement?.currentVersion;
            const historical = version && current && version.id !== current.id;
            const snapshotVersion = state.portfolio?.selectedSnapshotVersionIds?.[requirementId];
            const previousAnalysis = !historical && current && snapshotVersion != null && snapshotVersion !== current.id;
            hint.hidden = !historical && !previousAnalysis;
            if (historical) {
                hint.textContent = locale === 'de'
                    ? 'Ausgewählt ist eine frühere Version. Der aktuelle Anforderungstext ist Version ' + current.versionNumber + '.'
                    : 'An earlier version is selected. The current requirement text is version ' + current.versionNumber + '.';
            } else if (previousAnalysis) {
                hint.textContent = locale === 'de'
                    ? 'Der ausgewählte Snapshot gehört zu einer früheren Textversion. Für Version ' + number + ' ist eine neue Analyse erforderlich.'
                    : 'The selected snapshot belongs to an earlier text version. Version ' + number + ' needs a new analysis.';
            } else {
                hint.textContent = '';
            }
            if (!hint.hidden) action.setAttribute('aria-describedby', hint.id);
            else action.removeAttribute('aria-describedby');
        }
        document.getElementById('versionList').querySelectorAll('[data-version-id]').forEach(button => {
            const selected = Boolean(state.selectedVersion
                && String(state.selectedVersion.id) === String(button.dataset.versionId));
            button.classList.toggle('active', selected);
            if (selected) button.setAttribute('aria-current', 'true');
            else button.removeAttribute('aria-current');
            button.querySelector('.version-change-reason')?.classList.toggle('text-body-secondary', !selected);
        });
    }

    function renderVersionDetail(version) {
        const target = document.getElementById('versionDetail');
        if (!version) return renderEmpty(target, t('noVersions'));
        const index = state.versions.findIndex(candidate => candidate.id === version.id);
        const previous = index >= 0 ? state.versions[index + 1] : null;
        target.innerHTML = `<div class="d-flex justify-content-between gap-2"><h2 class="h5">v${version.versionNumber}</h2>`
            + `<code>${escapeHtml(String(version.contentHash || '').slice(0, 16))}</code></div>`
            + `<dl class="portfolio-card-meta"><dt>${escapeHtml(t('author'))}</dt><dd>${escapeHtml(version.createdBy || '—')}</dd>`
            + `<dt>${escapeHtml(t('created'))}</dt><dd>${escapeHtml(formatDate(version.createdAt))}</dd>`
            + `<dt>${escapeHtml(t('changeReason'))}</dt><dd>${escapeHtml(version.changeReason || '—')}</dd></dl>`
            + `<pre class="border rounded p-3 bg-body-tertiary text-wrap mt-3">${escapeHtml(version.text)}</pre>`
            + (previous ? `<details class="mt-3"><summary>${escapeHtml(t('comparePrevious'))}</summary>`
                + `<div class="mt-2">${renderTextDiff(previous.text, version.text)}</div></details>` : '');
        if (state.versions.length && window.TaxonomyVersionComparison) {
            const panel = document.createElement('section');
            target.appendChild(panel);
            window.TaxonomyVersionComparison.mount(panel, {
                projectId, requirementId, targetVersion: version, previous, versions: state.versions,
                snapshots: state.snapshots, locale, api: api(), escape: escapeHtml,
                options: () => ({...window.TaxonomyCandidateEvidence.reviewOptions(),
                    analysisLanguage: window.TaxonomyContentLanguage?.analysis() ?? null}),
                captureContext: () => window.TaxonomyApiClient.captureContext(),
                analyze: () => analyzeRequirement(true),
                selected: async snapshot => {
                    await loadAll(true, {preserveVersionSelection:true});
                    await selectSnapshot(snapshot);
                }
            });
        }
    }

    function renderTextDiff(older, newer) {
        const oldLines = String(older || '').split(/\r?\n/);
        const newLines = String(newer || '').split(/\r?\n/);
        const rows = [];
        const append = (line, kind) => {
            const css = kind === 'removed' ? 'text-danger-emphasis'
                : kind === 'added' ? 'text-success-emphasis' : 'text-body-secondary';
            const marker = kind === 'removed' ? '− ' : kind === 'added' ? '+ ' : '  ';
            rows.push(`<div class="${css}">${marker}${escapeHtml(line)}</div>`);
        };

        // Trim identical context before aligning the changed block. Preserve each
        // occurrence: repeated steps and blank lines can change a requirement.
        let prefix = 0;
        while (prefix < oldLines.length && prefix < newLines.length && oldLines[prefix] === newLines[prefix]) prefix++;
        let oldEnd = oldLines.length;
        let newEnd = newLines.length;
        while (oldEnd > prefix && newEnd > prefix && oldLines[oldEnd - 1] === newLines[newEnd - 1]) {
            oldEnd--;
            newEnd--;
        }
        for (let i = 0; i < prefix; i++) append(oldLines[i], 'unchanged');

        const oldCount = oldEnd - prefix;
        const newCount = newEnd - prefix;
        const columns = newCount + 1;
        // At most one million alignment cells (4 MB). Larger changes use an
        // explicit full replacement, keeping output complete and work linear.
        const precise = oldCount > 0 && newCount > 0 && (oldCount + 1) * columns <= 1000000;
        if (precise) {
            const lengths = new Uint32Array((oldCount + 1) * columns);
            for (let i = oldCount - 1; i >= 0; i--) {
                for (let j = newCount - 1; j >= 0; j--) {
                    const index = i * columns + j;
                    lengths[index] = oldLines[prefix + i] === newLines[prefix + j]
                        ? lengths[index + columns + 1] + 1
                        : Math.max(lengths[index + columns], lengths[index + 1]);
                }
            }
            let i = 0;
            let j = 0;
            while (i < oldCount || j < newCount) {
                if (i < oldCount && j < newCount && oldLines[prefix + i] === newLines[prefix + j]) {
                    append(oldLines[prefix + i++], 'unchanged');
                    j++;
                } else if (i < oldCount && (j === newCount
                        || lengths[(i + 1) * columns + j] >= lengths[i * columns + j + 1])) {
                    append(oldLines[prefix + i++], 'removed');
                } else {
                    append(newLines[prefix + j++], 'added');
                }
            }
        } else {
            for (let i = prefix; i < oldEnd; i++) append(oldLines[i], 'removed');
            for (let j = prefix; j < newEnd; j++) append(newLines[j], 'added');
        }
        for (let i = oldEnd; i < oldLines.length; i++) append(oldLines[i], 'unchanged');
        const note = !precise && oldCount > 0 && newCount > 0
            ? `<p class="small text-body-secondary">${escapeHtml(t('broadComparison'))}</p>` : '';
        return note + `<div class="portfolio-requirement-text font-monospace small">${rows.join('')}</div>`;
    }

    function renderSnapshots() {
        const list = document.getElementById('snapshotList');
        const authorized = evidence.authorizedSnapshot(state.snapshots, state.selectedSnapshot?.id, route);
        if (!evidence.sameSnapshot(authorized, state.selectedSnapshot)) {
            const hadDetail = Boolean(state.snapshotDetail);
            state.snapshotDetail = state.selectedSnapshot = state.snapshotContext = null;
            if (hadDetail) window.TaxonomyAppChrome?.updateContext({source: null});
            state.affectedElement = '';
            updateWorkbenchLink(null);
            renderEmpty(document.getElementById('snapshotDetail'), t(state.snapshots.length ? 'chooseSnapshot' : 'noSnapshots'));
        }
        renderArchitecture();
        // Check focus at replacement time. A delayed read may finish after the user moves away.
        const focused = document.activeElement;
        const focusedId = list.contains(focused) ? focused.dataset.snapshotId : null;
        list.textContent = '';
        if (!state.snapshots.length) {
            renderEmpty(list, t('noSnapshots'));
            return;
        }
        let replacement;
        state.snapshots.forEach(snapshot => {
            const selected = Boolean(state.selectedSnapshot
                && String(state.selectedSnapshot.id) === String(snapshot.id));
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'list-group-item list-group-item-action'
                + (selected ? ' active' : '');
            button.dataset.snapshotId = snapshot.id;
            if (selected) button.setAttribute('aria-current', 'true');
            button.innerHTML = `<div class="d-flex justify-content-between gap-2"><strong>v${snapshot.requirementVersionNumber}</strong>`
                + `<span class="badge ${statusClass(snapshot.status)}">${escapeHtml(humanize(snapshot.status))}</span></div>`
                + `<div class="small${selected ? '' : ' text-body-secondary'}">${escapeHtml(formatDate(snapshot.createdAt))}</div>`;
            list.appendChild(button);
            if (button.dataset.snapshotId === focusedId) replacement = button;
        });
        replacement?.focus({preventScroll: true});
    }

    async function selectSnapshot(id, restoredElement = null) {
        const generation = ++state.snapshotGeneration;
        const read = state.readGeneration;
        const context = window.TaxonomyApiClient.captureContext();
        const authorized = evidence.authorizedSnapshot(state.snapshots, id, route);
        const isCurrent = () => pageActive && window.location.pathname === pathname && context()
            && generation === state.snapshotGeneration && read === state.readGeneration;
        state.loadingSnapshot = true;
        renderSavedQuestions();
        setBusy(true);
        try {
            if (!authorized) throw new Error(t('snapshotUnavailable'));
            if (!isCurrent()) return;
            const detail = await api().getSnapshot(projectId, id);
            if (!isCurrent()) return;
            if (!evidence.sameSnapshot(authorized, detail?.summary)) throw new Error(t('failed'));
            if (state.selectedSnapshot?.id !== id || restoredElement) {
                state.affectedElement = savedElements(detail).includes(restoredElement) ? restoredElement : '';
            }
            state.loadingSnapshot = false;
            state.selectedSnapshot = detail.summary;
            state.snapshotDetail = detail;
            const url = new URL(window.location.href);
            url.searchParams.set('snapshot', id);
            if (!state.affectedElement) url.searchParams.delete('element');
            url.searchParams.set('lang', locale);
            history.replaceState(null, '', window.TaxonomyArchitectureWorkflow?.scopeUrl?.(url.href) || url);
            // Only our own admitted snapshot switch may renew the add-ons' context.
            const previouslyReady = readinessContext?.();
            renderSnapshotDetail();
            if (previouslyReady && state.snapshotContext?.()) readinessContext = state.snapshotContext;
            renderSnapshots();
            renderDecisions();
            renderTasks();
        } catch (error) {
            if (isCurrent()) {
                state.readError = error;
                if (error.code !== 'ABORTED') showError(error);
            }
        } finally {
            if (generation === state.snapshotGeneration && pageActive && state.loadingSnapshot) {
                state.loadingSnapshot = false;
                renderSavedQuestions();
            }
            setBusy(false);
        }
    }

    function renderSnapshotDetail() {
        const target = document.getElementById('snapshotDetail');
        const detail = state.snapshotDetail;
        if (!detail) return renderEmpty(target, t('noSnapshots'));
        const summary = detail.summary;
        // Publishing the newly admitted snapshot changes the context this page captures.
        state.snapshotContext = null;
        window.TaxonomyAppChrome?.updateContext({source:{projectId:summary.projectId,projectKey:state.project.projectKey,
            requirementId:summary.requirementId,requirementKey:summary.requirementKey || (String(summary.requirementId) === String(state.requirement.id) ? state.requirement.requirementKey : null),snapshotId:summary.id,
            requirementVersionId:summary.requirementVersionId,requirementVersion:summary.requirementVersionNumber,
            repositoryId:window.TaxonomyArchitectureWorkflow?.getScope()?.repositoryId,
            workspaceId:summary.workspaceId ?? '',workspaceScopeKey:summary.workspaceId || '__shared__',branch:summary.branchName}});
        state.snapshotContext = window.TaxonomyApiClient.captureContext();
        updateWorkbenchLink(detail);
        target.classList.add('portfolio-snapshot-detail');
        target.innerHTML = `<div class="d-flex flex-wrap justify-content-between gap-2 align-items-start">`
            + `<h2 class="h4 mb-1">${escapeHtml(t('snapshot'))} v${summary.requirementVersionNumber}</h2>`
            + `<span>${escapeHtml(t('executionStatus'))} <span class="badge ${statusClass(summary.status)}">${escapeHtml(humanize(summary.status))}</span></span></div>`
            + `<dl class="portfolio-card-meta portfolio-snapshot-meta mt-3"><dt>${escapeHtml(t('provider'))}</dt><dd>${escapeHtml(summary.provider || '—')}</dd>`
            + `<dt>${escapeHtml(t('model'))}</dt><dd>${escapeHtml(summary.modelName || '—')}</dd>`
            + `<dt>${escapeHtml(t('created'))}</dt><dd>${escapeHtml(formatDate(summary.createdAt))}</dd>`
            + `<dt>${escapeHtml(t('duration'))}</dt><dd>${escapeHtml(formatDuration(summary.durationMs))}</dd>`
            + `<dt>${escapeHtml(t('baseline'))}</dt><dd><code>${escapeHtml(String(summary.taxonomyFingerprint || '').slice(0, 16))}</code> / <code>${escapeHtml(String(summary.promptFingerprint || '').slice(0, 16))}</code></dd></dl>`
            + renderClarificationAction(detail)
            + renderDecisionReportActions(summary)
            + renderAnalysisSummary(detail);
        if (window.TaxonomyInventoryComparison) {
            const inventory = document.createElement('div');
            inventory.id = 'inventoryComparison';
            target.append(inventory);
            window.TaxonomyInventoryComparison.mount(inventory, {projectId, snapshot: detail,
                solutions: state.portfolio?.solutions || []});
        }
    }

    function snapshotHasQuestions(detail) {
        const source = state.versions.find(version => String(version.id) === String(detail.summary?.requirementVersionId));
        return source?.decisionSectionPresent
            || window.TaxonomyRequirementEvidence?.hasAuthorQuestions(detail.analysis) === true;
    }

    function snapshotHasArchitectureQuestions(detail) {
        return window.TaxonomyRequirementEvidence?.hasArchitectureQuestions?.(detail.analysis) === true;
    }

    function renderClarificationAction(detail) {
        if (!state.account?.architectureMutationAllowed) return '';
        const source = ' data-clarify-snapshot="' + escapeHtml(String(detail.summary.id))
            + '" data-source-version="' + escapeHtml(String(detail.summary.requirementVersionId)) + '"';
        const author = snapshotHasQuestions(detail)
            ? '<button id="snapshotClarification" type="button" class="btn btn-primary"' + source
                + '>' + escapeHtml(t('clarifyAnalysis')) + '</button>' : '';
        const architecture = snapshotHasArchitectureQuestions(detail)
            ? '<button id="snapshotArchitectureClarification" type="button" class="btn btn-outline-primary"'
                + source + ' data-architecture-review="true">' + escapeHtml(t('clarifyArchitecture')) + '</button>' : '';
        return author || architecture ? '<div class="d-flex flex-wrap gap-2">' + author + architecture + '</div>' : '';
    }

    function renderDecisionReportActions(summary) {
        if (!summary || !summary.id) return '';
        return `<div class="d-flex flex-wrap align-items-center gap-2 mt-3 p-3 border rounded bg-body-tertiary">`
            + `<strong class="me-2">${escapeHtml(t('decisionReport'))}</strong>`
            + `<button type="button" class="btn btn-sm btn-outline-primary" data-decision-report-format="docx">${escapeHtml(t('decisionReport'))} …</button>`
            + `</div>`;
    }

    async function downloadDecisionReport(format) {
        const snapshot = state.selectedSnapshot;
        if (!snapshot || !snapshot.id || !format) return;
        window.TaxonomyDecisionExport.openSaved({projectId, snapshotId: snapshot.id, language: locale,
            format, api: api()});
    }

    function renderImpactEvidence(detail) {
        const summary = detail.summary;
        const version = state.versions.find(item => item.id === summary.requirementVersionId);
        const binding = detail.analysis?.modelBinding;
        const workflow = window.TaxonomyArchitectureWorkflow;
        const semantic = binding?.modelSource === 'WORKSPACE_REVISION';
        // A working revision may have a Git parent that does not contain its bytes.
        const published = evidence.hasPublishedCheckpoint(binding);
        const checkpoint = published ? workflow?.checkpointUrl?.(binding) : null;
        const modelLink = checkpoint || (semantic ? workflow?.modelRevisionUrl?.(binding) : null);
        const modelLabel = checkpoint ? t('impactCommit') + ' ' + binding.commit.slice(0, 12)
            : t('impactRevision') + ' ' + binding?.semanticRevision;
        return '<section id="snapshotImpactEvidence" class="mt-3" aria-labelledby="snapshotImpactEvidenceHeading">'
            + '<h4 id="snapshotImpactEvidenceHeading" class="h6">' + escapeHtml(t('impactEvidence')) + '</h4>'
            + '<div class="d-flex flex-wrap gap-2 align-items-center">'
            + (version ? '<button type="button" class="btn btn-sm btn-outline-secondary" data-snapshot-version="'
                + escapeHtml(version.id) + '">' + escapeHtml(t('impactVersion') + ' v' + version.versionNumber) + '</button>' : '')
            + (modelLink ? '<a class="btn btn-sm btn-outline-secondary snapshot-impact-model" target="_blank" rel="noopener" href="'
                + escapeHtml(modelLink) + '">' + escapeHtml(modelLabel) + '</a>'
                : '<span class="small text-body-secondary">' + escapeHtml(t('impactSourceUnavailable')) + '</span>')
            + '</div></section>';
    }

    function renderModelEvidence(analysis) {
        const model = analysis.modelBinding;
        if (!model) return '';
        const scope = selected => selected ? [t(selected.mode === 'TAXONOMIES_ONLY' ? 'taxonomiesOnly' : 'fullMode'),
            asArray(selected.taxonomyRoots).join(', ') || t('allRoots')].join(' · ') : null;
        const refs = asArray(model.references).map(ref =>
            [ref.id, ref.sourceId, ref.sourceVersionId, ref.sourceFragmentId, ref.values?.edition, ref.values?.section]
                .filter(Boolean).join(' / '));
        const rows = [
            [t('modelRevision'), [model.branch, model.commit, model.semanticRevision, model.modelSha256]
                .filter(value => value != null).join(' · ')],
            [t('projectCatalogue'), model.catalogueRevision], [t('executedCatalogue'), model.executionCatalogueRevision],
            [t('definitionVersion'), model.catalogueDefinitionVersion], [t('briefVersion'), model.briefVersion],
            [t('profileVersions'), refs.join('; ')], [t('requestedScope'), scope(model.scope)],
            [t('executedScope'), scope(analysis.analysisScope)]
        ];
        return `<details class="portfolio-technical-data mt-3"><summary>${escapeHtml(t('modelEvidence'))}</summary>`
            + `<dl class="portfolio-card-meta">${rows.map(([label, value]) =>
                `<dt>${escapeHtml(label)}</dt><dd class="text-break">${escapeHtml(value || '—')}</dd>`).join('')}</dl></details>`;
    }

    function emptyArchitectureNotice(detail) {
        const key = evidence.emptyArchitectureMessage(detail);
        return key ? `<p class="alert alert-info" data-empty-architecture>${escapeHtml(t(key))}</p>` : '';
    }

    function renderAnalysisSummary(detail) {
        const analysis = detail.analysis || {};
        const copilot = analysis.copilot;
        const retained = Boolean(copilot);
        const candidates = window.TaxonomyCandidateEvidence?.render(analysis, locale, escapeHtml) || '';
        const skipped = Boolean(candidates) || (retained && copilot.schemaVersion !== 2) || copilot?.state === 'SKIPPED_PARTIAL' || copilot?.state === 'SKIPPED_SCOPE';
        const warnings = asArray(analysis.warnings).concat(asArray(copilot?.notes));
        const gap = retained ? copilot.gaps || {} : detail.gapAnalysis || {};
        const patterns = retained ? copilot.patterns || {} : detail.patternDetection || {};
        const recommendation = retained ? copilot.recommendation || {} : detail.recommendation || {};
        const mappings = asArray(detail.elementMappings);
        const relations = asArray(detail.relationMappings);
        const judgments = asArray(gap.judgments);
        const matched = asArray(patterns.matchedPatterns);
        // A recorded zero is an evaluated result even when no chain fully matched.
        // Coverage is already in percent units; missing evidence is not zero.
        const patternCoverage = !skipped && Number.isFinite(patterns.patternCoverage)
            && patterns.patternCoverage >= 0 && patterns.patternCoverage <= 100
            ? Math.round(patterns.patternCoverage * 10) / 10 : null;
        const matches = asArray(recommendation.matchedElements);
        const accepted = asArray(recommendation.acceptedElements);
        const proposed = asArray(recommendation.proposedElements);
        const suggested = asArray(recommendation.suggestedRelations);
        const reasoning = asArray(recommendation.reasoning);
        const violated = judgments.filter(item => item.status === 'VIOLATED').length;
        const inconclusive = judgments.filter(item => item.status === 'INCONCLUSIVE').length;
        const relevance = recommendation.meanRelevance == null ? null : Math.round(recommendation.meanRelevance * 10) / 10;

        const workbench = architectureWorkbenchUrl(detail);
        const overview = candidates + `<section id="snapshotResultOverview" class="portfolio-result-overview mt-3" aria-labelledby="snapshotResultTitle">`
            + `<div class="d-flex flex-wrap justify-content-between gap-2 align-items-center mb-2">`
            + `<h3 id="snapshotResultTitle" class="h5 mb-0">${escapeHtml(t('resultOverview'))}</h3>`
            + (workbench ? `<a class="btn btn-sm btn-outline-success" href="${escapeHtml(workbench)}">${escapeHtml(t('openWorkbench'))}</a>` : '') + '</div>'
            + (workbench ? '' : emptyArchitectureNotice(detail))
            + (snapshotHasQuestions(detail) || snapshotHasArchitectureQuestions(detail)
                ? `<p id="snapshotOpenQuestions" class="alert alert-warning">${escapeHtml(t('openSnapshotQuestions'))}</p>` : '')
            + `<div class="portfolio-result-kpis">`
            + resultMetric(t('mappedElements'), mappings.length,
                mappings.filter(item => item.selectedForImpact).length + ' ' + t('direct'), 'primary')
            + resultMetric(t('mappedRelations'), relations.length, '', 'info')
            + resultMetric(t('obligationAssessment'), skipped || !judgments.length ? '—' : violated,
                skipped || !judgments.length ? t('notEvaluated') : inconclusive + ' ' + t('INCONCLUSIVE'),
                violated ? 'warning' : 'secondary')
            + resultMetric(t('patternCoverage'), patternCoverage === null ? '—' : patternCoverage + '%',
                patternCoverage === null ? t('notEvaluated') : matched.length + ' ' + t('matchedPatterns'), 'secondary')
            + resultMetric(t('meanRelevance'), skipped || relevance === null ? '—' : relevance + '%',
                skipped || relevance === null ? t('notEvaluated') : suggested.length + ' ' + t('suggestedRelations'), 'secondary')
            + resultMetric(t('assessmentMatches'), skipped ? '—' : matches.length,
                skipped ? t('notEvaluated') : accepted.length + ' ' + t('canonicalMembers'), 'secondary')
            + `</div>` + renderImpactEvidence(detail) + `</section>`;

        const warningHtml = warnings.length
            ? `<div class="alert alert-warning mt-3"><ul class="mb-0">${warnings.map(warning => `<li>${window.TaxonomyCandidateEvidence?.warningHtml?.(warning, locale, escapeHtml) ?? escapeHtml(warning)}</li>`).join('')}</ul></div>`
            : '';
        const technical = {
            summary: detail.summary || {},
            analysis: {
                status: analysis.status,
                provider: analysis.provider,
                warnings: warnings,
                discrepancies: asArray(analysis.discrepancies),
                productCoverageGaps: asArray(analysis.productCoverageGaps),
                provisionalRelations: asArray(analysis.provisionalRelations),
                copilot: copilot || null,
                architectureView: compactArchitectureView(analysis.architectureView)
            },
            gapAnalysis: gap,
            patternDetection: patterns,
            recommendation: recommendation
        };
        const technicalHtml = `<details id="technicalSnapshotData" class="portfolio-technical-data mt-3">`
            + `<summary><span>${escapeHtml(t('technicalData'))}</span><small>${escapeHtml(t('technicalDataHint'))}</small></summary>`
            + `<pre>${escapeHtml(JSON.stringify(technical, null, 2))}</pre></details>`;

        const relationReport = Object.prototype.hasOwnProperty.call(analysis, 'relationSearchReport')
            ? analysis.relationSearchReport : analysis.architectureView?.relationSearchReport;
        const earlyTimeLimit = detail.summary?.status === 'PARTIAL'
            && isTimeLimitStop(detail.summary?.errorMessage) && !isTimeLimitStop(relationReport?.stopReason)
            ? `<p id="snapshotAnalysisTimeLimit" class="alert alert-warning mt-3">${escapeHtml(t('analysisTimeLimit'))}</p>` : '';
        return earlyTimeLimit + (window.TaxonomyRequirementEvidence?.html(analysis, {locale, surface:'portfolio'}) || '') + overview
            + renderModelEvidence(analysis) + renderRelationSearchSummary(relationReport) + warningHtml
            + (skipped ? '' : `<div class="portfolio-result-grid mt-3">`
                + renderGapResult(gap, judgments)
                + renderPatternResult(patterns, matched, retained, patternCoverage)
                + renderRecommendationResult(recommendation, matches, accepted, proposed, suggested, reasoning)
                + `</div>`) + technicalHtml;
    }

    function isTimeLimitStop(reason) {
        return typeof reason === 'string' && /^TIME_LIMIT(?=$|[:\s])/.test(reason.trim());
    }

    function renderRelationSearchSummary(report) {
        const b = report?.budget;
        const hasBudget = b && [b.callsPerSlice, b.maxTotalCalls, b.newCalls, b.spentCalls]
            .every(value => Number.isSafeInteger(value) && value >= 0);
        const timeLimited = isTimeLimitStop(report?.stopReason);
        if (!hasBudget && !timeLimited) return '';
        const p = report.progress;
        const hasProgress = p && [p.completedSearches, p.totalSearches, p.unresolvedSearches, p.pendingSearches]
            .every(value => Number.isSafeInteger(value) && value >= 0);
        return `<section id="snapshotRelationSearch" class="border rounded p-3 mt-3" aria-labelledby="snapshotRelationSearchTitle">`
            + `<h3 id="snapshotRelationSearchTitle" class="h6">${escapeHtml(t('relationSearch'))}</h3>`
            + (timeLimited ? `<p class="alert alert-warning py-2 mb-2">${escapeHtml(t('relationTimeLimit'))}</p>` : '')
            + (hasBudget ? `<p class="small mb-2">${escapeHtml(t('relationBudgetTotal'))}: ${b.spentCalls} / ${b.maxTotalCalls}`
                + ` · ${escapeHtml(t('relationBudgetNew'))}: ${b.newCalls}`
                + ` · ${escapeHtml(t('relationBudgetInitial'))}: ${b.callsPerSlice}</p>` : '')
            + (hasProgress ? `<p class="fw-bold mb-2">${p.completedSearches}${locale === 'de' ? ' von ' : ' of '}${p.totalSearches} ${escapeHtml(t('relationTasks'))}`
                + ` · ${p.unresolvedSearches} ${escapeHtml(t('relationUnresolved'))} · ${p.pendingSearches} ${escapeHtml(t('relationPending'))}</p>` : '')
            + `<p class="small mb-0">${escapeHtml(t(report.searchExhausted ? 'relationExhausted' : 'relationPartial'))}</p></section>`;
    }

    function resultMetric(label, value, detail, variant) {
        return `<article class="portfolio-result-kpi border-${escapeHtml(variant || 'secondary')}">`
            + `<div class="portfolio-result-kpi-value">${escapeHtml(String(value))}</div>`
            + `<div class="portfolio-result-kpi-label">${escapeHtml(label)}</div>`
            + (detail ? `<div class="portfolio-result-kpi-detail">${escapeHtml(detail)}</div>` : '')
            + `</article>`;
    }

    function renderGapResult(gap, judgments) {
        const counts = ['SATISFIED', 'VIOLATED', 'INCONCLUSIVE'].map(status =>
            `<span class="badge ${status === 'VIOLATED' ? 'text-bg-warning' : 'text-bg-secondary'}">${judgments.filter(item => item.status === status).length} ${escapeHtml(t(status))}</span>`).join(' ');
        const scope = [gap.repositoryId, gap.workspaceScopeKey || gap.workspaceId, gap.branch, gap.commitId,
            gap.evidenceAuthority, gap.evidenceCompleteness].filter(value => value != null && value !== '').join(' · ');
        const findings = judgments.length ? `<ol class="portfolio-finding-list">${judgments.map(item =>
            `<li><strong>${escapeHtml(item.ruleId || '—')}</strong> · ${escapeHtml(t(item.status))}`
            + ` · ${escapeHtml(item.severity || '—')}<div><code>${escapeHtml(item.sourceNodeCode || '—')}</code> `
            + `${escapeHtml(item.relationType || '—')} → ${escapeHtml(asArray(item.targetRoots).join(', '))}</div>`
            + `<div>${escapeHtml(t('observedRequired'))}: ${escapeHtml(String(item.observedCount ?? '—'))} / `
            + `${escapeHtml(String(item.minCount ?? '—'))}–${escapeHtml(String(item.maxCount ?? '∞'))}</div>`
            + `<small>${escapeHtml(item.description || '')}</small></li>`).join('')}</ol>`
            : `<p class="text-body-secondary">${escapeHtml(t('noJudgments'))}</p>`;
        return `<section id="gapResultSection" class="portfolio-result-panel" aria-labelledby="gapResultTitle">`
            + `<div class="portfolio-result-panel-header"><h3 id="gapResultTitle" class="h6 mb-0">${escapeHtml(t('obligationAssessment'))}</h3>`
            + `<div class="d-flex flex-wrap gap-1">${counts}</div></div>`
            + `<p class="small mt-3">${escapeHtml(t('profile'))}: ${escapeHtml(gap.profileId || '—')}@${escapeHtml(gap.profileVersion || '—')}</p>`
            + `<p class="small text-break">${escapeHtml(t('evidenceScope'))}: ${escapeHtml(scope || t('notEvaluated'))}</p>`
            + findings + asArray(gap.notes).map(note => `<p class="small">${escapeHtml(note)}</p>`).join('') + `</section>`;
    }

    function renderPatternResult(patterns, matched, retained, patternCoverage) {
        const displayed = retained ? matched.concat(asArray(patterns.incompletePatterns)) : matched;
        const cards = displayed.length ? displayed.map(pattern => {
            const completeness = percentage(pattern.completeness);
            const expected = asArray(pattern.expectedSteps);
            const present = new Set(asArray(pattern.presentSteps));
            const steps = retained
                ? asArray(pattern.presentSteps).map(step => ({ step, present: true }))
                    .concat(asArray(pattern.missingSteps).map(step => ({ step, present: false })))
                : expected.map(step => ({ step, present: present.has(step) }));
            return `<article class="portfolio-pattern-card"><div class="d-flex justify-content-between gap-2 align-items-center">`
                + `<strong>${escapeHtml(pattern.patternName || t('patternDetection'))}</strong>`
                + `<span class="badge ${completeness >= 100 ? 'text-bg-success' : 'text-bg-warning'}">${completeness}%</span></div>`
                + `<div class="progress mt-2" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${completeness}">`
                + `<div class="progress-bar" style="width:${completeness}%"></div></div>`
                + `<ul class="portfolio-step-list">${steps.map(item => `<li class="${item.present ? 'is-present' : 'is-missing'}">`
                    + `<span aria-hidden="true">${item.present ? '✓' : '○'}</span>${escapeHtml(item.step)}</li>`).join('')}</ul></article>`;
        }).join('') : `<p class="text-body-secondary mb-0">—</p>`;
        return `<section id="patternResultSection" class="portfolio-result-panel" aria-labelledby="patternResultTitle">`
            + `<div class="portfolio-result-panel-header"><h3 id="patternResultTitle" class="h6 mb-0">${escapeHtml(t('patternDetection'))}</h3>`
            + `<span class="badge text-bg-secondary text-wrap">${escapeHtml(t('patternCoverage'))}: ${patternCoverage === null ? escapeHtml(t('notEvaluated')) : patternCoverage + '%'}</span></div>`
            + `<div class="vstack gap-2 mt-3">${cards}</div></section>`;
    }

    function renderRecommendationResult(recommendation, matches, accepted, proposed, suggested, reasoning) {
        const reasoningHtml = reasoning.length
            ? `<ul class="portfolio-reasoning-list">${reasoning.map(item => `<li>${escapeHtml(item)}</li>`).join('')}</ul>`
            : `<p class="text-body-secondary mb-0">—</p>`;
        const relationDetails = suggested.length
            ? `<details class="portfolio-finding-details"><summary>${escapeHtml(t('suggestedRelations'))} <span class="badge text-bg-secondary">${suggested.length}</span></summary>`
                + `<div class="portfolio-result-table portfolio-result-table-sm"><table class="table table-sm align-middle mb-0">`
                + `<caption class="visually-hidden">${escapeHtml(t('suggestedRelations'))}</caption><thead><tr>`
                + `<th scope="col">${escapeHtml(t('relation'))}</th><th scope="col">${escapeHtml(t('reasoning'))}</th></tr></thead><tbody>`
                + suggested.map(item => `<tr><td><code>${escapeHtml(item.sourceCode || '—')}</code> → <code>${escapeHtml(item.targetCode || '—')}</code>`
                    + `<div class="small fw-semibold">${escapeHtml(humanize(item.relationType || 'RELATED_TO'))}</div></td>`
                    + `<td>${escapeHtml(item.reasoning || '—')}</td></tr>`).join('')
                + `</tbody></table></div></details>`
            : '';
        return `<section id="recommendationResultSection" class="portfolio-result-panel portfolio-result-panel-wide" aria-labelledby="recommendationResultTitle">`
            + `<div class="portfolio-result-panel-header"><h3 id="recommendationResultTitle" class="h6 mb-0">${escapeHtml(t('recommendation'))}</h3>`
            + `<span class="badge text-bg-secondary">${escapeHtml(t('meanRelevance'))}: ${recommendation.meanRelevance == null ? escapeHtml(t('notEvaluated')) : Math.round(recommendation.meanRelevance * 10) / 10 + '%'}</span></div>`
            + `<div class="d-flex flex-wrap gap-2 mt-3">`
            + `<span class="badge text-bg-secondary">${matches.length} ${escapeHtml(t('assessmentMatches'))}</span><span class="badge text-bg-secondary">${accepted.length} ${escapeHtml(t('canonicalMembers'))}</span>`
            + `<span class="badge text-bg-warning">${proposed.length} ${escapeHtml(t('proposedElements'))}</span>`
            + `<span class="badge text-bg-info">${suggested.length} ${escapeHtml(t('suggestedRelations'))}</span></div>`
            + renderElementEvidence(t('assessmentMatches'), matches)
            + renderElementEvidence(t('canonicalMembers'), accepted)
            + renderElementEvidence(t('proposedElements'), proposed)
            + `<h4 class="small fw-semibold mt-3">${escapeHtml(t('reasoning'))}</h4>${reasoningHtml}${relationDetails}</section>`;
    }

    function renderElementEvidence(label, elements) {
        if (!elements.length) return `<h4 class="small fw-semibold mt-3">${escapeHtml(label)}</h4>`
            + `<p class="text-body-secondary">—</p>`;
        return renderFindingDetails(label, elements, ['nodeCode', 'title', 'taxonomyRoot', 'reasoning']);
    }

    function renderFindingDetails(label, items, fields) {
        if (!items.length) return '';
        const headers = fields.map(field =>
            `<th scope="col">${escapeHtml(findingColumnLabel(field))}</th>`).join('');
        return `<details class="portfolio-finding-details"><summary>${escapeHtml(label)} <span class="badge text-bg-secondary">${items.length}</span></summary>`
            + `<div class="portfolio-result-table portfolio-result-table-sm"><table class="table table-sm align-middle mb-0">`
            + `<caption class="visually-hidden">${escapeHtml(label)}</caption>`
            + `<thead><tr>${headers}</tr></thead><tbody>`
            + items.map(item => `<tr>${fields.map(field => `<td>${escapeHtml(formatFindingValue(field, item[field]))}</td>`).join('')}</tr>`).join('')
            + `</tbody></table></div></details>`;
    }

    function findingColumnLabel(field) {
        const labels = {
            sourceNodeCode: t('sourceNode'),
            expectedRelationType: t('expectedRelation'),
            expectedTargetRoot: t('targetArea'),
            description: t('descriptionLabel'),
            nodeCode: t('nodeCode'),
            title: t('nodeTitle'),
            taxonomyRoot: t('taxonomyRoot'),
            reasoning: t('reasoning'),
            coverageScore: t('coverageScore'),
            gapDescription: t('gapDescription'),
            patternDescription: t('patternDescription'),
            missingElement: t('missingElement')
        };
        return labels[field] || humanize(field);
    }

    function formatFindingValue(field, value) {
        if (value === null || value === undefined || value === '') return '—';
        if (field.toLowerCase().includes('score')) return percentage(value) + '%';
        return String(value);
    }

    function compactArchitectureView(view) {
        if (!view) return null;
        return {
            viewTitle: view.viewTitle,
            viewDescription: view.viewDescription,
            totalAnchors: view.totalAnchors,
            totalElements: view.totalElements,
            totalRelationships: view.totalRelationships,
            maxHopDistance: view.maxHopDistance,
            activeRules: view.activeRules,
            notes: view.notes
        };
    }

    function asArray(value) { return Array.isArray(value) ? value : []; }

    function safeNumber(value, fallback) {
        const parsed = Number(value);
        return Number.isFinite(parsed) ? parsed : (fallback ?? 0);
    }

    function percentage(value) {
        const parsed = safeNumber(value, 0);
        const normalized = Math.abs(parsed) <= 1 && parsed !== 0 ? parsed * 100 : parsed;
        return Math.max(0, Math.min(100, Math.round(normalized)));
    }

    function formatDuration(value) {
        const milliseconds = safeNumber(value, 0);
        if (milliseconds < 1000) return Math.round(milliseconds) + ' ms';
        if (milliseconds < 60000) return (milliseconds / 1000).toFixed(1) + ' s';
        return (milliseconds / 60000).toFixed(1) + ' min';
    }

    function updateWorkbenchLink(detail) {
        const link = document.getElementById('architectureWorkbenchLink');
        const url = architectureWorkbenchUrl(detail);
        link.hidden = !url;
        if (url) link.href = url;
        else link.removeAttribute('href');
    }

    function hasPersistedArchitecture(detail) {
        return Boolean(detail?.analysis?.functionalDesign) || asArray(detail?.analysis?.architectureView?.includedElements).some(element => element?.nodeCode?.trim());
    }

    function architectureWorkbenchUrl(detail) {
        const snapshotId = detail?.summary?.id;
        if (!snapshotId || !hasPersistedArchitecture(detail)) return null;
        if (window.TaxonomyArchitectureWorkflow) {
            return window.TaxonomyArchitectureWorkflow.workbenchUrl(projectId, String(snapshotId));
        }
        const url = new URL(applicationUrl('/architecture/workbench'), window.location.origin);
        url.searchParams.set('projectId', String(projectId));
        url.searchParams.set('snapshotId', String(snapshotId));
        url.searchParams.set('lang', locale);
        return url.pathname + url.search;
    }

    function renderArchitecture() {
        const detail = state.snapshotDetail;
        const summary = document.getElementById('architectureSummary');
        if (!detail || !state.snapshotContext?.()) {
            summary.hidden = false;
            for (const id of ['mappingTable', 'relationTable']) {
                const table = document.getElementById(id);
                table.hidden = true;
                table.textContent = '';
            }
            renderEmpty(summary, t(state.snapshots.length ? 'chooseSnapshot' : 'noSnapshots'));
            renderSavedQuestions();
            return;
        }
        const mappings = asArray(detail.elementMappings);
        const relations = asArray(detail.relationMappings);
        summary.innerHTML = emptyArchitectureNotice(detail) + `<div class="row row-cols-2 row-cols-md-4 g-2">`
            + metric(t('node'), mappings.length) + metric(t('relation'), relations.length)
            + metric(t('review'), mappings.filter(m => m.reviewStatus === 'CONFIRMED').length)
            + metric(t('open'), mappings.filter(m => m.reviewStatus === 'PROPOSED').length) + '</div>';
        renderMappings(mappings);
        renderRelations(relations);
        renderSavedQuestions();
    }

    const perspectives = {overview: 'overview', open: 'openAssessments', conditional: 'conditionalRelations', changes: 'snapshotChanges'};

    function snapshotLabel(snapshot) {
        return `v${snapshot.requirementVersionNumber} · ${formatDate(snapshot.createdAt)}`;
    }

    function savedElements(detail) {
        return [...new Set(asArray(detail.elementMappings).concat(asArray(detail.analysis?.architectureView?.includedElements))
            .map(element => element?.nodeCode).filter(code => typeof code === 'string' && code.trim()))];
    }

    function revokeStaleSnapshotContext() {
        if (!state.snapshotContext || state.snapshotContext()) return;
        state.snapshotContext = null;
        state.snapshotGeneration++;
        state.comparisonGeneration++;
        state.loadingSnapshot = false;
        state.affectedElement = '';
        updateWorkbenchLink(null);
        renderArchitecture();
        renderTasks();
    }

    function renderSavedQuestions() {
        const target = document.getElementById('savedEvidenceQuestions');
        const detail = state.snapshotDetail;
        target.hidden = !detail || !state.snapshotContext?.() || state.loadingSnapshot;
        target.querySelector('#affectedRequirements')?.removeAttribute('href');
        target.textContent = '';
        if (target.hidden) return;
        const buttons = Object.entries(perspectives).map(([key, label]) =>
            `<button type="button" class="btn btn-sm btn-outline-primary" data-evidence-perspective="${key}">`
            + `${escapeHtml(t(label))}</button>`).join('');
        const elements = savedElements(detail);
        target.innerHTML = `<h2 id="savedEvidenceHeading" class="h5">${escapeHtml(t('savedEvidence'))}</h2>`
            + `<p class="small text-body-secondary mb-2">${escapeHtml(snapshotLabel(detail.summary))}</p>`
            + `<div class="d-flex flex-wrap gap-2" role="group" aria-labelledby="savedEvidenceHeading">${buttons}</div>`
            + '<div id="savedEvidenceResult" class="mt-3"></div>'
            + '<div class="d-flex flex-wrap align-items-end gap-2 border-top pt-3">'
            + `<div><label for="affectedElement" class="form-label small mb-1">${escapeHtml(t('affectedElement'))}</label>`
            + `<select id="affectedElement" class="form-select form-select-sm" aria-describedby="affectedEvidenceHint"${elements.length ? '' : ' disabled'}>`
            + `<option value="">${escapeHtml(t('chooseAffected'))}</option>`
            + elements.map(code => `<option value="${escapeHtml(code)}">${escapeHtml(code)}</option>`).join('')
            + `</select></div><a id="affectedRequirements" class="btn btn-sm btn-outline-secondary" hidden>${escapeHtml(t('affectedRequirements'))}</a></div>`
            + '<p id="affectedEvidenceHint" class="small text-body-secondary mb-0 mt-2" aria-live="polite"></p>';
        document.getElementById('affectedElement').value = elements.includes(state.affectedElement) ? state.affectedElement : '';
        showSavedPerspective(state.perspective);
        updateAffectedRequirements();
    }

    function showSavedPerspective(perspective) {
        if (!Object.hasOwn(perspectives, perspective) || !state.snapshotContext?.() || state.loadingSnapshot) return;
        state.perspective = perspective;
        state.comparisonGeneration++;
        const questions = document.getElementById('savedEvidenceQuestions');
        questions.querySelectorAll('[data-evidence-perspective]').forEach(button => {
            const active = button.dataset.evidencePerspective === perspective;
            button.setAttribute('aria-pressed', String(active));
            button.classList.toggle('active', active);
        });
        ['architectureSummary', 'mappingTable', 'relationTable'].forEach(id => {
            document.getElementById(id).hidden = perspective !== 'overview';
        });
        const target = document.getElementById('savedEvidenceResult');
        target.hidden = perspective === 'overview';
        const detail = state.snapshotDetail;
        if (perspective === 'open') target.innerHTML = renderOpenAssessments(detail);
        else if (perspective === 'conditional') target.innerHTML = renderConditionalRelations(detail);
        else if (perspective === 'changes') target.innerHTML = renderComparisonForm(detail.summary);
        else target.textContent = '';
    }

    function updateAffectedRequirements() {
        const link = document.getElementById('affectedRequirements');
        const hint = document.getElementById('affectedEvidenceHint');
        const detail = state.snapshotDetail;
        const elements = savedElements(detail);
        const url = state.snapshotContext?.() && evidence.affectedRequirementsUrl({
            selected: detail.summary, binding: detail.analysis?.modelBinding, elements, code: state.affectedElement,
            appRoot: applicationUrl('/'), returnUrl: window.location.href,
            workbenchUrl: window.TaxonomyArchitectureWorkflow?.workbenchUrl(projectId, detail.summary.id)
        });
        link.hidden = !url;
        if (url) link.href = url;
        else link.removeAttribute('href');
        hint.textContent = url ? '' : t(state.affectedElement ? 'affectedSourceUnavailable'
            : elements.length ? 'chooseAffectedElement' : 'noMappings');
        hint.hidden = !!url;
    }

    function renderOpenAssessments(detail) {
        const {openElements, openRelations, unknownElements, unknownRelations} = evidence.reviewEvidence(detail);
        const renderElement = item => `<code>${escapeHtml(item.nodeCode)}</code> ${escapeHtml(item.nodeTitle || '')}`;
        const renderRelation = item => directedRelation(item.sourceCode, item.targetCode, item.relationType);
        const list = (elements, relations, recorded) => `<ul class="mb-2">`
            + elements.map(item => `<li>${renderElement(item)}${recorded ? ` · ${escapeHtml(humanize(item.reviewStatus))}` : ''}</li>`).join('')
            + relations.map(item => `<li>${renderRelation(item)}${recorded ? ` · ${escapeHtml(humanize(item.reviewStatus))}` : ''}</li>`).join('')
            + '</ul>';
        return (detail.summary.status !== 'SUCCESS' ? questionNote('savedEvidenceIncomplete') : '')
            + (openElements.length || openRelations.length ? list(openElements, openRelations, true) : questionNote('noneOpenReview'))
            + (unknownElements.length || unknownRelations.length
                ? `<h3 class="h6">${escapeHtml(t('unknownReview'))}</h3>${list(unknownElements, unknownRelations, false)}` : '');
    }

    function renderConditionalRelations(detail) {
        const {report, partial, known, unknown} = evidence.conditionalEvidence(detail);
        const status = report ? (partial ? 'relationPartial' : report.searchExhausted === true ? 'relationExhausted' : 'unknownReportStatus')
            : 'noConditionReport';
        let html = questionNote(status);
        if (!report) return html + (partial ? questionNote('savedEvidenceIncomplete') : '');
        const notes = [report.stopReason, ...asArray(report.warnings)].filter(note => typeof note === 'string' && note.trim());
        if (notes.length) html += `<ul class="small">${notes.map(note => `<li>${literalEvidence(note)}</li>`).join('')}</ul>`;
        const rows = values => `<ul class="list-unstyled">${values.map(renderConditionalRow).join('')}</ul>`;
        return html + (known.length ? rows(known)
            : questionNote(Array.isArray(report.result?.edges) ? 'noRecordedCondition' : 'noConditionReport'))
            + (unknown.length ? `<details class="mb-2"><summary>${escapeHtml(t('unknownConditions'))} (${unknown.length})</summary>`
                + rows(unknown) + '</details>' : '');
    }

    function renderConditionalRow({edge, sourceCode, targetCode, contributionCondition, evaluationCondition, prepared}) {
        const contribution = edge.contribution, evaluation = edge.evidence;
        return `<li class="border-bottom py-2"><strong>${directedRelation(sourceCode, targetCode, edge.type)}</strong>`
            + '<dl class="portfolio-card-meta small mt-2 mb-1">'
            + evidenceField('contributionCondition', contributionCondition) + evidenceField('evaluationCondition', evaluationCondition)
            + evidenceField('contributionQuote', contribution?.quote) + evidenceField('evaluationQuote', evaluation?.quote)
            + evidenceField('necessity', evaluation?.necessity) + evidenceField('alternativeGroup', evaluation?.alternativeGroup)
            + evidenceField('reportOutcome', evaluation?.outcome) + '</dl>'
            + prepared.map(renderPreparedRelation).join('') + '</li>';
    }

    function renderPreparedRelation(prepared) {
        const hypothesis = prepared?.hypothesis;
        if (!hypothesis) return '';
        const content = window.TaxonomyContentLanguage?.preparedText?.(hypothesis) || hypothesis;
        const conditions = asArray(content.conditions).map((condition, index) => {
            const assessment = asArray(prepared.applicability).find(value => value?.conditionIndex === index);
            return evidenceField('preparedCondition', condition)
                + evidenceField('applicability', assessment?.disposition || t('unknown'))
                + evidenceField('requirementQuote', assessment?.requirementQuote);
        }).join('');
        const citations = asArray(hypothesis.evidence).filter(item => item?.quote).map(item =>
            `<li><code>${escapeHtml(item.code || '')}</code> ${escapeHtml(item.field || '')} <q>${literalEvidence(item.quote)}</q></li>`).join('');
        return '<div class="border rounded p-2 mt-2 small"><dl class="portfolio-card-meta mb-1">'
            + evidenceField('catalogueSource', hypothesis.id) + evidenceField('catalogueRevision', hypothesis.catalogueRevision)
            + evidenceField('preparationId', hypothesis.preparationId) + evidenceField('modelFingerprint', hypothesis.modelFingerprint)
            + evidenceField('policyFingerprint', hypothesis.policyFingerprint)
            + evidenceField('reasoning', content.rationale) + conditions + '</dl>'
            + (citations ? `<ul class="mb-0">${citations}</ul>` : '')
            + (window.TaxonomyCataloguePublications?.list(hypothesis)?.outerHTML || '') + '</div>';
    }

    function directedRelation(source, target, type) {
        return `<code>${escapeHtml(source || t('unknown'))}</code> → <code>${escapeHtml(target || t('unknown'))}</code>`
            + ` · ${escapeHtml(type || t('unknown'))}`;
    }

    function questionNote(key) {
        return `<p class="small text-body-secondary mb-2">${escapeHtml(t(key))}</p>`;
    }

    function literalEvidence(value) {
        return `<span class="portfolio-evidence">${escapeHtml(value)}</span>`;
    }

    function evidenceField(label, value) {
        return typeof value === 'string' && value.trim()
            ? `<dt>${escapeHtml(t(label))}</dt><dd>${literalEvidence(value)}</dd>` : '';
    }

    function renderComparisonForm(selected) {
        const baselines = evidence.baselines(state.snapshots, selected, route);
        if (!baselines.length) return questionNote('noBaseline');
        return '<form id="snapshotComparison" class="d-flex flex-wrap gap-2 align-items-end mb-3">'
            + `<div><label for="snapshotBaseline" class="form-label small mb-1">${escapeHtml(t('baseline'))}</label>`
            + '<select id="snapshotBaseline" class="form-select form-select-sm" required>'
            + `<option value="">${escapeHtml(t('chooseBaseline'))}</option>`
            + baselines.map(item => `<option value="${escapeHtml(item.id)}">${escapeHtml(snapshotLabel(item))}`
                + ` · ${escapeHtml(humanize(item.status))} · ${escapeHtml(item.id.slice(0, 8))}</option>`).join('')
            + `</select></div><button type="submit" id="compareSnapshots" class="btn btn-sm btn-primary" disabled>${escapeHtml(t('compareSnapshots'))}</button></form>`
            + '<div id="snapshotComparisonResult" aria-live="polite"></div>';
    }

    async function compareSavedSnapshots() {
        const target = document.getElementById('snapshotComparisonResult');
        const baseline = document.getElementById('snapshotBaseline');
        const button = document.getElementById('compareSnapshots');
        const baselineId = baseline.value;
        const detail = state.snapshotDetail;
        const context = window.TaxonomyApiClient.captureContext();
        const snapshot = state.snapshotGeneration, read = state.readGeneration;
        const comparison = ++state.comparisonGeneration;
        const isCurrent = () => pageActive && window.location.pathname === pathname && context() && state.snapshotContext?.()
            && target.isConnected && !state.loadingSnapshot && state.snapshotDetail === detail && state.perspective === 'changes'
            && snapshot === state.snapshotGeneration && read === state.readGeneration
            && comparison === state.comparisonGeneration && baseline.value === baselineId;
        if (!detail || !isCurrent()) {
            target.textContent = t('comparisonUnavailable');
            return;
        }
        button.disabled = true;
        target.textContent = t('loading');
        try {
            const result = await evidence.compare({snapshots: state.snapshots, selected: detail.summary,
                projectId, requirementId, baselineId, isCurrent,
                request: (project, requirement, newer, older) => api().compareRequirementAnalyses(project, requirement, newer, older)});
            if (!isCurrent()) return;
            target.innerHTML = result ? renderSnapshotComparison(result, detail) : questionNote('comparisonUnavailable');
        } catch (error) {
            if (isCurrent()) target.textContent = error.code === 'ABORTED' ? t('comparisonUnavailable') : error.message || t('failed');
        } finally {
            if (target.isConnected && comparison === state.comparisonGeneration) {
                button.disabled = !baseline.value;
                if (!isCurrent()) target.textContent = '';
            }
        }
    }

    function renderSnapshotComparison({baseline, diff}, detail) {
        const selected = detail.summary;
        const partial = baseline.status !== 'SUCCESS' || selected.status !== 'SUCCESS' || evidence.conditionalEvidence(detail).partial;
        const changes = [
            ['addedElements', diff.addedElements, code => `<code>${escapeHtml(code)}</code>`],
            ['removedElements', diff.removedElements, code => `<code>${escapeHtml(code)}</code>`],
            ['addedRelations', diff.addedRelations, comparisonRelation],
            ['removedRelations', diff.removedRelations, comparisonRelation]
        ];
        const rows = changes.map(([label, values, format]) => asArray(values).length
            ? `<h3 class="h6">${escapeHtml(t(label))} (${values.length})</h3><ul>`
                + values.map(value => `<li>${format(value)}</li>`).join('') + '</ul>' : '').join('');
        const scores = renderScoreChanges(diff.scoreChanges);
        const basis = [
            ['taxonomyBasis', baseline.taxonomyFingerprint, selected.taxonomyFingerprint, diff.taxonomyFingerprintChanged],
            ['promptBasis', baseline.promptFingerprint, selected.promptFingerprint, diff.promptFingerprintChanged],
            ['provider', baseline.provider, selected.provider, diff.providerChanged],
            ['model', baseline.modelName, selected.modelName, baseline.modelName !== selected.modelName]
        ];
        const flags = basis.map(([label, before, after, changed]) => {
            const known = typeof before === 'string' && before.trim() && typeof after === 'string' && after.trim();
            const flag = known && typeof changed === 'boolean' ? (changed ? 'changed' : 'unchanged') : 'unknown';
            return `<dt>${escapeHtml(t(label))}</dt><dd>${escapeHtml(t(flag))}</dd>`;
        }).join('');
        return `<p class="small mb-2">${escapeHtml(snapshotLabel(baseline))} → ${escapeHtml(snapshotLabel(selected))}</p>`
            + (partial ? questionNote('comparisonIncomplete') : '')
            + (rows || scores ? rows + scores : questionNote('noArchitectureChanges'))
            + `<h3 class="h6">${escapeHtml(t('basisChanges'))}</h3><dl class="portfolio-card-meta mb-0">${flags}</dl>`;
    }

    function comparisonRelation(signature) {
        const parts = typeof signature === 'string' ? signature.split('|') : [];
        if (parts.length !== 4) return `<code>${escapeHtml(signature)}</code>`;
        const [source, type, target, origin] = parts;
        return `${directedRelation(source, target, type)} · <code>${escapeHtml(origin)}</code>`;
    }

    function renderScoreChanges(changes) {
        const entries = Object.entries(changes || {});
        if (!entries.length) return '';
        const value = score => Number.isFinite(score) ? `${score}%` : t('unknown');
        const kind = type => type ? humanize(type) : t('unknown');
        const parent = (code, score) => code ? `${code} (${value(score)})` : (Number.isFinite(score) ? value(score) : t('unknown'));
        const pair = (before, after) => `<td>${escapeHtml(before)} → ${escapeHtml(after)}</td>`;
        const rows = entries.map(([code, change]) => `<tr><th scope="row"><code>${escapeHtml(code)}</code></th>`
            + pair(value(change.oldScore), value(change.newScore)) + pair(value(change.oldRawScore), value(change.newRawScore))
            + pair(kind(change.oldKind), kind(change.newKind))
            + pair(parent(change.oldParentCode, change.oldParentScore), parent(change.newParentCode, change.newParentScore)) + '</tr>').join('');
        return `<div class="table-responsive"><table class="table table-sm"><caption class="caption-top">${escapeHtml(t('scoreChanges'))}</caption>`
            + '<thead><tr>' + ['node', 'effectiveScore', 'rawScore', 'scoreKind', 'parentScore']
                .map(label => `<th scope="col">${escapeHtml(t(label))}</th>`).join('')
            + `</tr></thead><tbody>${rows}</tbody></table></div>`;
    }

    function metric(label, value) {
        return `<div><div class="card h-100"><div class="card-body"><div class="h3">${value}</div><div class="small text-body-secondary">${escapeHtml(label)}</div></div></div></div>`;
    }

    function snapshotConfidence(value, origin) {
        // These proposals have no calibrated confidence; do not render a fabricated 0% or score product.
        const analysis = state.snapshotDetail?.analysis;
        return origin === 'FRAGMENT_PROPOSAL' || analysis?.relationSearchReport || window.TaxonomyCandidateEvidence?.isCandidate(analysis)
            ? '—' : `${Math.round(value * 100)}%`;
    }

    function snapshotScore(mapping, field) {
        const analysis = state.snapshotDetail?.analysis;
        if (mapping.mappingOrigin === 'FRAGMENT_PROPOSAL' || window.TaxonomyCandidateEvidence?.isCandidate(analysis)) return '—';
        if (!analysis?.relationSearchReport) {
            return field === 'rawScore' ? `${mapping.directScore}%` : `${Math.round(mapping.relevance * 100)}%`;
        }
        // The index uses numeric defaults. Only immutable analysis evidence can
        // establish whether this node was assessed and what its original score was.
        const value = analysis.scoreDetails?.[mapping.nodeCode]?.[field];
        return Number.isFinite(value) && value >= 0 && value <= 100 ? `${value}%` : '—';
    }

    function renderMappings(mappings) {
        const target = document.getElementById('mappingTable');
        if (!mappings.length) return renderEmpty(target, t('noMappings'));
        target.innerHTML = `<table class="table table-sm align-middle"><caption>${escapeHtml(t('architecture'))}</caption>`
            + `<thead><tr><th>${escapeHtml(t('node'))}</th><th>${escapeHtml(t('score'))}</th><th>${escapeHtml(t('relevance'))}</th>`
            + `<th>${escapeHtml(t('confidence'))}</th><th>${escapeHtml(t('origin'))}</th><th>${escapeHtml(t('review'))}</th><th>${escapeHtml(t('action'))}</th></tr></thead>`
            + `<tbody>${mappings.map(mapping => `<tr><td><code>${escapeHtml(mapping.nodeCode)}</code><div class="small">${escapeHtml(mapping.nodeTitle || '')}</div><div class="small text-body-secondary">${escapeHtml(mapping.hierarchyPath || '')}</div></td>`
                + `<td>${snapshotScore(mapping, 'rawScore')}</td><td>${snapshotScore(mapping, 'effectiveRelevance')}</td><td>${snapshotConfidence(mapping.confidence, mapping.mappingOrigin)}</td>`
                + `<td>${escapeHtml(humanize(mapping.mappingOrigin))}</td><td>${escapeHtml(humanize(mapping.reviewStatus))}</td><td>${escapeHtml(humanize(mapping.actionStatus))}</td></tr>`).join('')}</tbody></table>`;
    }

    function renderRelations(relations) {
        const target = document.getElementById('relationTable');
        if (!relations.length) return renderEmpty(target, t('noRelations'));
        const candidate = window.TaxonomyCandidateEvidence?.isCandidate(state.snapshotDetail?.analysis);
        target.innerHTML = `<table class="table table-sm align-middle"><caption>${escapeHtml(t('relation'))}</caption>`
            + `<thead><tr><th>${escapeHtml(t('relation'))}</th><th>${escapeHtml(t('relevance'))}</th><th>${escapeHtml(t('confidence'))}</th><th>${escapeHtml(t('review'))}</th></tr></thead>`
            + `<tbody>${relations.map(relation => {
                const proposal = relation.relationOrigin === 'FRAGMENT_PROPOSAL';
                return `<tr><td><code>${escapeHtml(relation.sourceCode)}</code> → <code>${escapeHtml(relation.targetCode)}</code><div class="small">${escapeHtml(relation.relationType)}</div>`
                    + (proposal ? `<span class="badge bg-warning text-dark">${escapeHtml(humanize(relation.relationOrigin))}</span>` : '') + '</td>'
                    + `<td>${candidate || proposal ? '—' : `${Math.round(relation.relevance * 100)}%`}</td><td>${snapshotConfidence(relation.confidence, relation.relationOrigin)}</td><td>${escapeHtml(humanize(relation.reviewStatus))}</td></tr>`;
            }).join('')}</tbody></table>`;
    }

    function renderDecisions() {
        const target = document.getElementById('decisionList');
        target.textContent = '';
        const mappings = state.snapshotDetail && state.snapshotDetail.elementMappings || [];
        if (!mappings.length) return renderEmpty(target, t('noMappings'));
        mappings.forEach(mapping => {
            const card = document.createElement('article');
            card.className = 'card';
            card.innerHTML = `<div class="card-body"><div class="d-flex justify-content-between gap-2"><div><code>${escapeHtml(mapping.nodeCode)}</code> · <strong>${escapeHtml(mapping.nodeTitle || '')}</strong></div>`
                + `<span class="badge ${mapping.reviewStatus === 'CONFIRMED' ? 'text-bg-success' : 'text-bg-warning'}">${escapeHtml(humanize(mapping.reviewStatus))}</span></div>`
                + `<dl class="portfolio-card-meta mt-2"><dt>${escapeHtml(t('action'))}</dt><dd>${escapeHtml(humanize(mapping.actionStatus))}</dd>`
                + `<dt>${escapeHtml(t('evidence'))}</dt><dd>${escapeHtml(mapping.actionEvidence || '—')}</dd>`
                + `<dt>${escapeHtml(t('author'))}</dt><dd>${escapeHtml(mapping.decisionBy || '—')}</dd>`
                + `<dt>${escapeHtml(t('created'))}</dt><dd>${escapeHtml(formatDate(mapping.decisionAt))}</dd></dl></div>`;
            target.appendChild(card);
        });
    }

    function renderSolutions() {
        const target = document.getElementById('solutionList');
        target.textContent = '';
        const solutions = (state.portfolio && state.portfolio.solutions || []).filter(projectSolution =>
            (projectSolution.requirements || []).some(link => link.requirementId === requirementId));
        if (!solutions.length) return renderEmpty(target, t('noSolutions'));
        solutions.forEach(projectSolution => {
            const link = projectSolution.requirements.find(item => item.requirementId === requirementId);
            const column = document.createElement('div');
            column.className = 'col-12 col-xl-6';
            column.innerHTML = `<article class="card h-100"><div class="card-header d-flex justify-content-between gap-2"><strong>${escapeHtml(projectSolution.solution.title)}</strong>`
                + `<span class="badge ${projectSolution.status === 'SELECTED' ? 'text-bg-success' : 'text-bg-secondary'}">${escapeHtml(humanize(projectSolution.status))}</span></div>`
                + `<div class="card-body"><p>${escapeHtml(projectSolution.solution.description || '')}</p>`
                + `<dl class="portfolio-card-meta"><dt>${escapeHtml(t('coverage'))}</dt><dd>${link.coveragePercent}%</dd>`
                + `<dt>${escapeHtml(t('review'))}</dt><dd>${escapeHtml(humanize(link.reviewStatus))}</dd>`
                + `<dt>${escapeHtml(t('evidence'))}</dt><dd>${escapeHtml(link.evidence || '—')}</dd></dl>`
                + `<h3 class="h6 mt-3">${escapeHtml(t('productCandidates'))}</h3>`
                + `<ul class="list-group list-group-flush border rounded">${(projectSolution.productCandidates || []).map(candidate => `<li class="list-group-item"><strong>${escapeHtml(candidate.product.manufacturer + ' ' + candidate.product.productName)}</strong>`
                    + `<div class="small">${candidate.coveragePercent}% · ${escapeHtml(humanize(candidate.selectionStatus))}</div>`
                    + `<div class="small text-body-secondary">${escapeHtml(candidate.product.sourceReference)}</div></li>`).join('') || '<li class="list-group-item">—</li>'}</ul></div></article>`;
            target.appendChild(column);
        });
    }

    function renderTasks() {
        const target = document.getElementById('taskList');
        target.textContent = '';
        const tasks = [];
        const {currentVersion, currentVersionId, currentAnalysisSnapshotId, requirementKey} = state.requirement;
        const versionContext = `${t('taskCurrentVersion')} v${currentVersion?.versionNumber ?? '—'}`;
        const requirementContext = `${t('taskRequirement')} ${requirementKey || '—'}`;
        const owner = typeof state.requirement.ownerUsername === 'string' && state.requirement.ownerUsername.trim()
            ? state.requirement.ownerUsername.trim() : t('taskUnassigned');
        const currentId = currentVersionId ?? currentVersion?.id;
        const currentSnapshot = evidence.authorizedSnapshot(state.snapshots, currentAnalysisSnapshotId, route);
        const analyzedId = state.portfolio?.selectedSnapshotVersionIds?.[requirementId]
            ?? currentSnapshot?.requirementVersionId;
        const detail = state.snapshotContext?.() ? state.snapshotDetail : null;
        const currentDetail = detail && evidence.sameSnapshot(currentSnapshot, detail.summary) ? detail : null;
        const snapshotVersions = [currentSnapshot?.requirementVersionId, currentDetail?.summary.requirementVersionId]
            .filter(version => version != null);
        const hasVersionEvidence = analyzedId != null && currentId != null
            && snapshotVersions.every(version => String(version) === String(analyzedId));
        if (!currentAnalysisSnapshotId || !hasVersionEvidence || String(analyzedId) !== String(currentId)) {
            const message = currentAnalysisSnapshotId && !hasVersionEvidence ? 'taskUnverifiedAnalysis' : 'stale';
            tasks.push({message, context: versionContext, action: 'taskViewVersion', destination: 'versionsPane'});
        } else {
            // Version currency does not establish completeness. A historical result must
            // never stand in for the current result, and conflicting reads remain unknown.
            const statuses = [state.portfolio?.selectedSnapshotStatuses?.[requirementId],
                currentSnapshot?.status, currentDetail?.summary.status].filter(status => status != null);
            const status = statuses.every(value => value === statuses[0]) ? statuses[0] : null;
            const incomplete = {PARTIAL:'taskCurrentAnalysisPartial', FAILED:'taskCurrentAnalysisFailed',
                CANCELLED:'taskCurrentAnalysisCancelled'};
            const message = !currentSnapshot ? 'taskUnverifiedAnalysis' : incomplete[status]
                || (status !== 'SUCCESS' ? 'taskUnverifiedAnalysisStatus'
                    : !currentDetail ? 'taskCurrentAnalysisNotDisplayed' : null);
            if (message) tasks.push({message, context: versionContext, destination: 'snapshotList',
                action: currentSnapshot ? 'taskViewCurrentAnalysis' : 'taskViewAnalyses', snapshotId: currentSnapshot?.id});
        }
        if (detail) {
            const context = `${t('snapshot')} ${snapshotLabel(detail.summary)}`;
            if (!hasPersistedArchitecture(detail)) {
                tasks.push({message: 'taskNoArchitecture', context, action: 'taskViewSnapshot', destination: 'snapshotDetail'});
            }
            const authorQuestions = snapshotHasQuestions(detail);
            if (authorQuestions || snapshotHasArchitectureQuestions(detail)) {
                tasks.push({message: 'openSnapshotQuestions', context, action: 'taskViewQuestions',
                    destination: state.account?.architectureMutationAllowed
                        ? (authorQuestions ? 'snapshotClarification' : 'snapshotArchitectureClarification') : 'snapshotOpenQuestions'});
            }
            if (asArray(detail.elementMappings).some(mapping => mapping.reviewStatus !== 'CONFIRMED')) {
                tasks.push({message: 'unreviewed', context, action: 'taskViewDecisions', destination: 'decisionsPane'});
            }
        }
        const links = (state.portfolio && state.portfolio.solutions || []).flatMap(solution => solution.requirements || [])
            .filter(link => link.requirementId === requirementId && link.reviewStatus === 'CONFIRMED');
        if (!links.length) {
            tasks.push({message: 'noConfirmedSolution', context: requirementContext,
                action: 'taskViewSolutions', destination: 'solutionsPane'});
        }
        if (!currentVersion?.source) {
            tasks.push({message: 'sourceMissing', context: versionContext, action: 'taskViewSource', destination: 'textPane'});
        }
        if (!tasks.length) tasks.push({message: 'allClear'});
        tasks.forEach(({message, context, action, destination, snapshotId}) => {
            const item = document.createElement('div');
            item.className = 'list-group-item';
            item.innerHTML = (context ? `<div class="small text-body-secondary">${escapeHtml(context)}</div>` : '')
                + `<div>${escapeHtml(t(message))}</div>`
                + (destination ? `<div class="small text-body-secondary">${escapeHtml(t('taskRequirementOwner'))}: ${escapeHtml(owner)}</div>`
                    + `<a href="#${destination}"${snapshotId ? ` data-task-snapshot-id="${escapeHtml(snapshotId)}"` : ''}>${escapeHtml(t(action))}</a>` : '');
            target.appendChild(item);
        });
    }

    function navigateToTask(event) {
        const link = event.target.closest('a[href^="#"]');
        if (!link || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
        const destination = document.getElementById(link.hash.slice(1));
        const pane = destination?.closest('[role="tabpanel"]');
        if (!pane) return;
        event.preventDefault();
        const snapshotId = link.dataset.taskSnapshotId;
        if (snapshotId) {
            if (!pageActive || suspendedSelection || snapshotId !== state.requirement.currentAnalysisSnapshotId
                    || !evidence.authorizedSnapshot(state.snapshots, snapshotId, route)) return;
            const button = Array.from(document.getElementById('snapshotList').querySelectorAll('[data-snapshot-id]'))
                .find(candidate => candidate.dataset.snapshotId === snapshotId);
            if (!button) return;
            activateDetailTab('analyses-tab');
            button.focus();
            // The existing selection lifecycle retains this focus only while it still
            // belongs to the list; a delayed response cannot steal focus back.
            return selectSnapshot(snapshotId);
        }
        if (pane.id === 'versionsPane' && state.requirement.currentVersion) {
            selectVersion(state.requirement.currentVersion.id);
        }
        activateDetailTab(pane.getAttribute('aria-labelledby'));
        if (!destination.matches('button, [tabindex]')) destination.tabIndex = -1;
        destination.focus();
    }

    async function createVersion(event) {
        event.preventDefault();
        if (state.versionSaveInFlight) return;
        state.versionSaveInFlight = true;
        const current = window.TaxonomyApiClient.captureContext();
        const activePage = window.TaxonomyApiClient.captureContext({contextSensitive:false});
        clearNewVersionError();
        let saving = false;
        try {
            const form = document.getElementById('newVersionForm');
            if (!state.versionAttempt) {
                const sourcePage = document.getElementById('sourcePage').value;
                const base = state.versionDraftBase;
                window.TaxonomyRequirementIntake.attach(form, {textElement:document.getElementById('versionText'),projectId:projectId,versionTarget:base});
                const beforeReview = versionDraftFingerprint();
                const payload = {
                requirementKey:state.requirement.requirementKey.slice(0,48)+'-'+Date.now().toString(36),
                title:state.requirement.title,
                text: document.getElementById('versionText').value,
                changeReason: document.getElementById('changeReason').value,
                source: {
                    sourceArtifactId: state.versionDraftSource?.sourceArtifactId || null,
                    sourceVersionId: state.versionDraftSource?.sourceVersionId || null,
                    sourceFragmentIds: state.versionDraftSource?.sourceFragmentIds || [],
                    sectionReference: document.getElementById('sourceSection').value || null,
                    pageNumber: sourcePage ? Number(sourcePage) : null,
                    originalText: document.getElementById('sourceOriginal').value || null
                }
                };
                const command = await window.TaxonomyRequirementIntake.prepareVersion(form,payload,projectId,requirementId,
                    base?.requirementVersionId,base?.contentHash);
                if (!command || !current() || beforeReview !== versionDraftFingerprint()) return;
                state.versionAttempt = {command:command,captured:versionDraftFingerprint()};
            }
            const {command,captured} = state.versionAttempt;
            saving = true;
            setBusy(true);
            const saved = await window.TaxonomyArchitectureLifecycle.saveRequirement(command);
            if (!activePage() || !window.TaxonomyArchitectureLifecycle.isCurrentRequirementPublication(saved)) return;
            if (['CHECKPOINT_PENDING','RECONCILIATION_REQUIRED'].includes(saved.publication?.state)) {
                versionRetryLabel(true);
                const target=document.getElementById('newVersionError');target.textContent='';target.classList.remove('d-none');
                window.TaxonomyArchitectureLifecycle.showPublicationRecovery(target,saved);
                return;
            }
            state.versionAttempt=null;versionRetryLabel(false);
            if (command.choice === 'LINK') {
                showSavedRequirement(saved,locale==='de'?'Die bestehende Anforderung wurde verknüpft. Ihr Text bleibt für eine neue Version erhalten.':'The existing requirement was linked. Your text is retained for a new version.');return;
            }
            if (command.choice==='CHANGE' && saved.requirementId===requirementId)
                captureVersionDraftBase(saved.requirement.currentVersion);
            const unchanged = captured === versionDraftFingerprint();
            if (unchanged) {
                state.versionFormDirty = false;
                window.TaxonomyUtils.hideModal(document.getElementById('newVersionModal'));
            }
            showSavedRequirement(saved,command.choice==='CHANGE'?t('versionCreated'):
                (locale==='de'?'Eine neue Anforderung wurde angelegt.':'A new requirement was created.'));
            await loadAll(!unchanged);
        } catch (error) {
            if (!current() || error?.code === 'ABORTED') return;
            if ([400,403,404,409,412,422].includes(error?.status)) { state.versionAttempt=null;versionRetryLabel(false); }
            else if (state.versionAttempt) versionRetryLabel(true);
            const target = document.getElementById('newVersionError');
            target.textContent = error?.responseBody?.detail || error?.responseBody?.message || error?.message || t('failed');
            target.classList.remove('d-none');
            target.focus();
        } finally {
            state.versionSaveInFlight = false;
            if (saving) setBusy(false);
        }
    }

    function captureVersionDraftBase(version) {
        state.versionDraftBase=version?{projectId:projectId,requirementId:requirementId,requirementVersionId:version.id,contentHash:version.contentHash}:null;
        state.versionDraftSource=version?.source || null;
    }

    function versionRetryLabel(retry) {
        const button=document.querySelector('#newVersionForm button[type="submit"]');
        if(!button.dataset.versionOriginalLabel) button.dataset.versionOriginalLabel=button.textContent;
        const pending=retry?(locale==='de'?'Gespeicherten Vorgang wiederholen':'Retry saved operation'):null;
        if(window.TaxonomyRequirementIntake?.setPendingLabel) {
            window.TaxonomyRequirementIntake.setPendingLabel(document.getElementById('newVersionForm'),pending);
        } else {
            button.textContent=pending||button.dataset.versionOriginalLabel;
            button.setAttribute?.('aria-label',button.textContent);
        }
    }

    function showSavedRequirement(saved,message) {
        showInfo(message);
        const link=document.createElement('a');link.textContent=locale==='de'?'Gespeicherte Anforderung öffnen':'Open saved requirement';link.target='_blank';link.rel='noopener';link.className='ms-2';
        const context=saved.publication?.context || {};
        const url=new URL(applicationUrl('/projects/'+saved.projectId+'/requirements/'+saved.requirementId),window.location.href);
        if(context.repositoryId) url.searchParams.set('repositoryId',context.repositoryId);
        if (context.workspaceId !== undefined) url.searchParams.set('workspaceId', context.workspaceId ?? '');
        else if (context.workspaceScopeKey !== undefined) url.searchParams.set('workspaceId', context.workspaceScopeKey === '__shared__' ? '' : context.workspaceScopeKey);
        if(context.branch) url.searchParams.set('branch',context.branch);link.href=url.href;
        document.getElementById('detailInfo').appendChild(link);
    }

    function versionDraftFingerprint() {
        return JSON.stringify(['versionText','changeReason','sourceSection','sourcePage','sourceOriginal']
            .map(id => document.getElementById(id).value));
    }

    function clearNewVersionError() {
        const target = document.getElementById('newVersionError');
        target.textContent = '';
        target.classList.add('d-none');
    }

    async function analyzeRequirement(fullReview = false) {
        if (state.copilotBusy) return;
        setBusy(true);
        try {
            const response = await api().analyzeRequirement(projectId, requirementId, {
                ...window.TaxonomyCandidateEvidence.reviewOptions(fullReview),
                provider: null,
                maxArchitectureNodes: 25,
                requirementVersionId: state.selectedVersion?.id ?? null,
                idempotencyKey: `detail:${requirementId}:${Date.now()}`
            });
            showInfo(t('analysisQueued'));
            const location = response.headers.get('Location');
            if (location) pollAnalysis(analysisJobId(location));
        } catch (error) {
            showError(error);
        } finally {
            setBusy(false);
        }
    }

    function analysisJobId(location) {
        const match = new URL(location, window.location.href).pathname
            .match(/\/analysis-jobs\/([^/]+)$/);
        return match ? decodeURIComponent(match[1]) : null;
    }

    async function pollAnalysis(jobId) {
        if (!jobId) return;
        for (;;) {
            await new Promise(resolve => setTimeout(resolve, 1500));
            try {
                const job = await api().getAnalysisJob(projectId, jobId);
                document.getElementById('requirementLive').textContent = humanize(job.status);
                if (['SUCCESS', 'PARTIAL', 'FAILED', 'CANCELLED'].includes(job.status)) {
                    await loadAll(false, {preserveVersionSelection: true});
                    if (job.items && job.items[0] && job.items[0].snapshotId) {
                        await selectSnapshot(job.items[0].snapshotId);
                    }
                    return;
                }
            } catch (error) {
                showError(error);
                return;
            }
        }
    }

    function applyCapabilities() {
        const mayChange = state.account?.architectureMutationAllowed === true;
        const versionButton = document.getElementById('newVersionButton');
        versionButton.disabled = !mayChange || !state.versionDraftBase?.requirementVersionId
                || !state.versionDraftBase?.contentHash;
        versionButton.title = state.account && !mayChange ? t('permission') : '';
    }

    function api() {
        if (!window.TaxonomyPortfolioApi) {
            throw new Error('Portfolio API boundary is not available');
        }
        return window.TaxonomyPortfolioApi;
    }

    function addDefinition(target, term, value) {
        const dt = document.createElement('dt'); dt.textContent = term;
        const dd = document.createElement('dd'); dd.textContent = value;
        target.append(dt, dd);
    }

    function renderEmpty(target, message) {
        target.textContent = '';
        const paragraph = document.createElement('p');
        paragraph.className = 'text-body-secondary mb-0 p-3';
        paragraph.textContent = message;
        target.appendChild(paragraph);
    }

    function setBusy(active) {
        state.busy += active ? 1 : -1;
        state.busy = Math.max(0, state.busy);
        document.getElementById('detailBusy').classList.toggle('d-none', state.busy === 0);
    }

    function showError(error) {
        const target = document.getElementById('detailError');
        target.textContent = error?.message || t('failed');
        target.classList.remove('d-none');
        target.focus();
    }

    function showInfo(message) {
        const target = document.getElementById('detailInfo');
        target.textContent = message;
        target.classList.remove('d-none');
        document.getElementById('requirementLive').textContent = message;
    }

    function humanize(value) { return window.TaxonomyI18n.formatEnum(value); }

    function statusClass(status) {
        if (['SUCCESS', 'CONFIRMED', 'ACTIVE', 'SELECTED'].includes(status)) return 'text-bg-success';
        if (['FAILED', 'REJECTED', 'CANCELLED'].includes(status)) return 'text-bg-danger';
        if (['PARTIAL', 'PROPOSED', 'DRAFT', 'PENDING'].includes(status)) return 'text-bg-warning';
        return 'text-bg-secondary';
    }

    function formatDate(value) {
        if (!value) return '—';
        const date = new Date(value);
        return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString(locale);
    }

    function escapeHtml(value) { return window.TaxonomyUtils.escapeHtml(value); }
})();
