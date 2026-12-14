/* Recorded requirement-to-catalogue evidence. No score thresholds or implied human approval. */
(function () {
    'use strict';
    if (window.TaxonomyRequirementEvidence) return;
    const order = ['CONFLICT', 'UNRESOLVED', 'SUPPORTED', 'NOT_APPLICABLE', 'OUT_OF_SCOPE', 'NOT_ASSESSED'];
    const colors = {CONFLICT:'danger', UNRESOLVED:'warning', SUPPORTED:'success'};
    const labels = {
        en: {
            processRemaining:'Additional sentences to review in the original', processTitle:'Business process in the original requirement', processScope:'Business process draft for review against the whole requirement. Numbering follows the wording. Implementation in the catalogue model requires separate evidence.',
            processTransfer:'Handoff', processCondition:'Conditional step', processElse:'Otherwise for step', processUnbound:'Alternative · check reference', processAction:'Action', processFrom:'From', processTo:'To', processObject:'Object',
            title:'Requirement contributions and evidence', explanation:'AI proposals for the recorded requirement. Colour describes the evidence assessment; it is separate from numerical ranking and human approval.',
            SUPPORTED:'Supported', UNRESOLVED:'Clarification needed', CONFLICT:'Conflicting evidence', NOT_APPLICABLE:'Not applicable', OUT_OF_SCOPE:'Outside the considered scope', NOT_ASSESSED:'Not assessed',
            DIRECT_SUBJECT:'Direct subject', PROVIDES:'Provides', SUPPORTS:'Supports', REQUIRES:'Requires', CONSTRAINS:'Constrains', UNDETERMINED:'Undetermined',
            EXPLICIT:'Explicit source', INFERRED:'Inferred from source', UNSPECIFIED:'Unspecified', REQUIRED:'Required', OPTIONAL:'Optional', ALTERNATIVE:'Alternative', CONTEXT:'Context',
            DELIVERY:'Requested delivery', EXISTING_ENVIRONMENT:'Existing environment', EXCLUDED:'Excluded',
            PRODUCT:'Product', SERVICE:'Service', PROCESS:'Process', INFORMATION:'Information', ROLE:'Role', CAPABILITY:'Capability',
            FUNCTIONAL:'Functional', QUALITY:'Quality', CONSTRAINT:'Constraint', ORGANIZATIONAL:'Organizational', GOAL:'Goal',
            quote:'Original passage', rationale:'Interpretation', question:'Open question', condition:'Condition', kinds:'Recorded aspects',
            questionOwner:'Responsible for clarification', ARCHITECTURE:'Architecture', REQUIREMENT_AUTHOR:'Requirement author',
            classified:'Nodes with recorded assessments', missing:'Scored nodes without assessment metadata', relation:'Contribution', basis:'Basis', necessity:'Necessity', scope:'Scope', details:'Inspect recorded passages'
        },
        de: {
            processRemaining:'Weitere Sätze im Original zu prüfen', processTitle:'Fachablauf aus dem Originaltext', processScope:'Fachentwurf zur Prüfung anhand der gesamten Anforderung. Die Nummerierung folgt dem Wortlaut. Die Umsetzung im Katalogmodell benötigt eigene Nachweise.',
            processTransfer:'Übergabe', processCondition:'Bedingter Schritt', processElse:'Andernfalls zu Schritt', processUnbound:'Alternative · Bezug prüfen', processAction:'Folge', processFrom:'Von', processTo:'An', processObject:'Gegenstand',
            title:'Anforderungsbeiträge und Beleglage', explanation:'KI-Vorschläge zur aufgezeichneten Anforderung. Die Farbe beschreibt die Bewertung der Beleglage; sie ist unabhängig von numerischer Gewichtung und fachlicher Freigabe.',
            SUPPORTED:'Belegt', UNRESOLVED:'Klärung erforderlich', CONFLICT:'Widersprüchliche Belege', NOT_APPLICABLE:'Nicht anwendbar', OUT_OF_SCOPE:'Außerhalb des betrachteten Umfangs', NOT_ASSESSED:'Nicht beurteilt',
            DIRECT_SUBJECT:'Direkter Gegenstand', PROVIDES:'Stellt bereit', SUPPORTS:'Unterstützt', REQUIRES:'Benötigt', CONSTRAINS:'Schränkt ein', UNDETERMINED:'Ungeklärt',
            EXPLICIT:'Explizite Quelle', INFERRED:'Aus Quelle abgeleitet', UNSPECIFIED:'Nicht festgelegt', REQUIRED:'Erforderlich', OPTIONAL:'Optional', ALTERNATIVE:'Alternative', CONTEXT:'Kontext',
            DELIVERY:'Geforderter Leistungsumfang', EXISTING_ENVIRONMENT:'Bestehende Umgebung', EXCLUDED:'Ausgeschlossen',
            PRODUCT:'Produkt', SERVICE:'Service', PROCESS:'Prozess', INFORMATION:'Information', ROLE:'Rolle', CAPABILITY:'Fähigkeit',
            FUNCTIONAL:'Funktional', QUALITY:'Qualität', CONSTRAINT:'Randbedingung', ORGANIZATIONAL:'Organisatorisch', GOAL:'Ziel',
            quote:'Originalpassage', rationale:'Interpretation', question:'Offene Frage', condition:'Bedingung', kinds:'Erfasste Aspekte',
            questionOwner:'Zuständig für die Klärung', ARCHITECTURE:'Architektur', REQUIREMENT_AUTHOR:'Anforderungsautor',
            classified:'Knoten mit aufgezeichneter Beurteilung', missing:'Bewertete Knoten ohne Beurteilungsmetadaten', relation:'Beitrag', basis:'Belegart', necessity:'Verbindlichkeit', scope:'Umfang', details:'Aufgezeichnete Passagen prüfen'
        }
    };
    Object.assign(labels.en, {
        independent:'Independent prohibitions and constraints', pathTitle:'Selected design evidence path', conditionalPathTitle:'Selected conditional design evidence path', otherSteps:'Additional verified handoffs',
        openDecisions:'Open decisions in the original requirement', operational:'Operational handoff', searchDetails:'Inspect the recorded workflow search',
        verified:'Attributed model-verified relationship witnesses', passages:'Evidence by source passage', revision:'Source revision', roots:'Catalogue roots', allRoots:'All admitted roots', unrecorded:'Passage overview was not recorded for this revision.',
        of:'of', withEvidence:'passages with evidence in scope', unvisited:'without attributed evidence', unattached:'unattributable records',
        measured:'Coverage counts nonblank source passages. Multiple records for the same passage count once. Functional fulfilment and acceptance were not assessed here.',
        passage:'Passage', openPassage:'Open passage', more:'Additional open issues', all:'Inspect all passages and evidence', stop:'Recorded stop reason',
        previous:'Previous', next:'Next', page:'Page', record:'Evidence record', CONDITIONAL:'Conditional',
        EXACT:'Exact occurrence', NO_QUOTE:'No recorded quote', REPEATED:'Repeated quote', MULTIPLE_PASSAGES:'Cross-passage quote',
        UNMATCHED:'No exact match', OTHER_SOURCE:'Different source revision',
        SATISFIED:'Satisfied', catalogueCondition:'Catalogue condition', VERIFIED_RELATION:'Model-verified relationship', OPEN_RELATION:'Pending catalogue relationship review',
        SOURCE_CONTRIBUTION:'Source contribution', NODE_ASSESSMENT:'Node assessment', INCOMING:'Incoming', OUTGOING:'Outgoing',
        externalTitle:'Handoffs to external recipients', recipient:'Recipient in the requirement', VERIFIED_DESIGN:'Verified in the design', REJECTED:'Rejected in design review',
        flows:'Required workflows', actor:'Actor', object:'Business object', transitions:'Inspect handoffs', openTransition:'Open handoff',
        connected:'Connected, model-checked path', disconnected:'No end-to-end path has been confirmed without conditions.',
        pathGapsTitle:'Open workflow issues', pathGaps:{
            MISSING_START:'No initial transfer has been proposed.',
            MISSING_END:'The final transfer is missing.',
            UNCONFIRMED_STEPS:'Transfers still need independent confirmation.',
            UNMAPPED_STEPS:'Concrete counterparts or allowed catalogue relationships are missing.',
            DISCONNECTED_BOUNDARY:'Transfers do not join at the same element and object state.',
            CONDITION_COMPATIBILITY_OPEN:'The conditions have not been shown to hold together.',
            CONDITION_CONFLICT:'The path requires opposite outcomes of the same decision.',
            NO_FUNCTIONAL_TRANSFER:'No functional transfer has been described.'
        },
        branchSteps:'Verified handoffs for this decision outcome', matchedSteps:'Examples with matching endpoint and state',
        conditionalSequence:'Handoffs linked under conditions', conditionalReview:'Whether all conditions can hold together remains open.',
        catalogueRelation:'Catalogue relationship', offeredCount:'Catalogue elements queried for handoffs', noWorkflow:'No workflow proposal has been recorded yet.',
        dutyTitle:'Requirement duties', dutyPartial:'The inventory may be incomplete. Review the original requirement.',
        dutyNext:'Next duty to review', dutyAll:'Inspect duties and design evidence', dutyEvidence:'Proposed verification', dutySpans:'Distinct source occurrences', dutyEntries:'Entries across those occurrences', dutyWitnesses:'Inspect the recorded evidence',
        dutyEmpty:'Review the source text for duties that still need recording.', dutyCandidate:'Passage flagged for duty identification', dutyCandidates:'Passages flagged for duty identification',
        dutyModel:'Model interpretation', dutySupported:'Supported in the design', dutyProhibition:'Prohibition',
        dutyFunction:'Function', dutyConflict:'Resolve conflicting evidence', dutyCondition:'Check conditions',
        branchConsistent:'The recorded decisions agree on this branch.', branchConflict:'This route requires opposite outcomes for the same decision.',
        holds:'Applies', doesNotHold:'Does not apply',
        OPEN:'Open', CHECKED:'Model-checked', unmapped:'Endpoint still open',
        START:'Start', INTERMEDIATE:'Intermediate step', END:'End'
    });
    Object.assign(labels.de, {
        independent:'Eigenständige Verbote und Randbedingungen', pathTitle:'Ausgewählter Nachweispfad im Entwurf', conditionalPathTitle:'Ausgewählter bedingter Nachweispfad im Entwurf', otherSteps:'Weitere geprüfte Einzelübergaben',
        openDecisions:'Offene Entscheidungen im Originaltext', operational:'Operative Übergabe', searchDetails:'Aufgezeichnete Ablaufsuche prüfen',
        verified:'Zugeordnete modellgeprüfte Beziehungsbelege', passages:'Belege nach Quellpassage', revision:'Quellstand', roots:'Katalogwurzeln', allRoots:'Alle zugelassenen Wurzeln', unrecorded:'Passagenübersicht für diesen Stand nicht aufgezeichnet.',
        of:'von', withEvidence:'Passagen mit Belegen im betrachteten Umfang', unvisited:'ohne zugeordneten Beleg', unattached:'nicht zuordenbare Belege',
        measured:'Die Abdeckung zählt Textpassagen mit Inhalt. Mehrere Belege für dieselbe Passage zählen einmal. Funktionale Erfüllung und fachliche Abnahme wurden hier nicht bewertet.',
        passage:'Passage', openPassage:'Passage öffnen', more:'Weitere offene Punkte', all:'Alle Passagen und Belege prüfen', stop:'Aufgezeichneter Stoppgrund',
        previous:'Zurück', next:'Weiter', page:'Seite', record:'Beleg', CONDITIONAL:'Bedingt',
        EXACT:'Eindeutige Fundstelle', NO_QUOTE:'Kein Zitat aufgezeichnet', REPEATED:'Mehrfach vorkommendes Zitat',
        MULTIPLE_PASSAGES:'Passagenübergreifendes Zitat', UNMATCHED:'Keine exakte Fundstelle', OTHER_SOURCE:'Anderer Quellstand',
        SATISFIED:'Erfüllt', catalogueCondition:'Katalogbedingung', VERIFIED_RELATION:'Modellgeprüfte Beziehung', OPEN_RELATION:'Offene Beziehungsprüfung im Katalog',
        SOURCE_CONTRIBUTION:'Quellbeitrag', NODE_ASSESSMENT:'Knotenbeurteilung', INCOMING:'Eingehend', OUTGOING:'Ausgehend',
        externalTitle:'Übergaben an externe Empfänger', recipient:'Empfänger laut Anforderung', VERIFIED_DESIGN:'Im Entwurf bestätigt', REJECTED:'Im Entwurf verworfen',
        flows:'Geforderte Abläufe', actor:'Akteur', object:'Fachliches Objekt', transitions:'Übergaben prüfen', openTransition:'Offene Übergabe',
        connected:'Zusammenhängender, modellgeprüfter Pfad', disconnected:'Für diesen Ablauf ist noch kein durchgehend und ohne Vorbehalt bestätigter Pfad dokumentiert.',
        pathGapsTitle:'Offene Punkte im Ablauf', pathGaps:{
            MISSING_START:'Der Anfang des Ablaufs ist noch nicht beschrieben.',
            MISSING_END:'Der abschließende Übergabeschritt fehlt.',
            UNCONFIRMED_STEPS:'Übergaben sind noch nicht unabhängig bestätigt.',
            UNMAPPED_STEPS:'Konkrete Gegenstellen oder zulässige Katalogbeziehungen fehlen.',
            DISCONNECTED_BOUNDARY:'Übergaben schließen bei Element oder Objektzustand nicht aneinander an.',
            CONDITION_COMPATIBILITY_OPEN:'Die gemeinsame Gültigkeit der Bedingungen ist noch nicht belegt.',
            CONDITION_CONFLICT:'Der Pfad setzt gegensätzliche Ausgänge derselben Entscheidung voraus.',
            NO_FUNCTIONAL_TRANSFER:'Es ist keine funktionale Übergabe beschrieben.'
        },
        branchSteps:'Geprüfte Übergaben für diesen Entscheidungsausgang', matchedSteps:'Beispiele mit übereinstimmendem Katalogelement und Zustand',
        conditionalSequence:'Unter Bedingungen verknüpfte Übergaben', conditionalReview:'Die gemeinsame Erfüllung der Bedingungen ist offen.',
        catalogueRelation:'Katalogbeziehung', offeredCount:'Katalogelemente mit angefragten Übergaben', noWorkflow:'Bisher ist kein Ablaufvorschlag gespeichert.',
        dutyTitle:'Einzelne Pflichten der Anforderung', dutyPartial:'Die Liste kann unvollständig sein. Zur Prüfung den Originaltext heranziehen.',
        dutyNext:'Als Nächstes prüfen', dutyAll:'Pflichten und Entwurfsbelege ansehen', dutyEvidence:'Vorgeschlagener Nachweis', dutySpans:'Verschiedene Originalstellen', dutyEntries:'Einträge zu diesen Stellen', dutyWitnesses:'Zugeordnete Belege ansehen',
        dutyEmpty:'Originaltext auf noch zu erfassende Pflichten prüfen.', dutyCandidate:'Zur Pflichtenerfassung vorgemerkte Textstelle', dutyCandidates:'Zur Pflichtenerfassung vorgemerkte Textstellen',
        dutyModel:'Modellinterpretation', dutySupported:'Im Entwurf belegt', dutyProhibition:'Verbot',
        dutyFunction:'Funktion', dutyConflict:'Widersprüchliche Belege klären', dutyCondition:'Bedingungen prüfen',
        branchConsistent:'Die aufgezeichneten Entscheidungen sind auf diesem Zweig miteinander vereinbar.',
        branchConflict:'Dieser Weg setzt entgegengesetzte Ausgänge derselben Entscheidung voraus.',
        holds:'Trifft zu', doesNotHold:'Trifft nicht zu',
        OPEN:'Offen', CHECKED:'Modellgeprüft', unmapped:'Endpunkt offen',
        START:'Anfang', INTERMEDIATE:'Zwischenschritt', END:'Ende'
    });
    Object.assign(labels.en, {
        operationTitle:'Procurement workflow design', operationalCondition:'Supported under the stated condition', documentedAward:'Award decision', returnForRevision:'Return for revision',
        operationReview:'Independent model review', prerequisites:'Verified report submission', witnesses:'Evidence',
        SUBMITTED_REPORT_AT_AUTHORITY:'Authority has the submitted report', DECISION_RECORDED:'Decision recorded',
        DECISION_TO_AWARD_RECORDED:'Decision to award recorded', DECISION_TO_AWARD_SIGNED:'Decision to award signed',
        DECISION_TO_REJECT_RECORDED:'Rejection recorded', DECISION_TO_REJECT_SIGNED:'Rejection signed', DECISION_SIGNED:'Decision signed', AWARD_GRANTED:'Award granted', AWARD_CONFIRMED:'Award confirmed',
        REJECTED_REPORT_AT_AUTHORITY:'Authority rejected the recommendation', RETURN_DISPATCHED:'Existing report sent back',
        SAME_REPORT_AT_PANEL_FOR_REVISION:'Panel received the same report for revision'
    });
    Object.assign(labels.de, {
        operationTitle:'Fachlicher Ablaufentwurf zur Vergabe', operationalCondition:'Unter der angegebenen Bedingung belegt', documentedAward:'Zuschlagsentscheidung', returnForRevision:'Rückgabe zur Überarbeitung',
        operationReview:'Unabhängige Modellprüfung', prerequisites:'Geprüfte Berichtsvorlage', witnesses:'Belege',
        SUBMITTED_REPORT_AT_AUTHORITY:'Bericht liegt der Leitung vor', DECISION_RECORDED:'Entscheidung dokumentiert',
        DECISION_TO_AWARD_RECORDED:'Positive Zuschlagsentscheidung dokumentiert', DECISION_TO_AWARD_SIGNED:'Positive Zuschlagsentscheidung unterzeichnet',
        DECISION_TO_REJECT_RECORDED:'Ablehnung dokumentiert', DECISION_TO_REJECT_SIGNED:'Ablehnung unterzeichnet', DECISION_SIGNED:'Entscheidung unterzeichnet', AWARD_GRANTED:'Zuschlag erteilt', AWARD_CONFIRMED:'Zuschlag bestätigt',
        REJECTED_REPORT_AT_AUTHORITY:'Leitung hat die Empfehlung abgelehnt', RETURN_DISPATCHED:'Vorgelegter Bericht zurückgesandt',
        SAME_REPORT_AT_PANEL_FOR_REVISION:'Derselbe Bericht liegt dem Gremium zur Überarbeitung vor'
    });
    const array = value => Array.isArray(value) ? value : [];
    const escape = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
    function language(options) {
        return String(options?.locale || (typeof document !== 'undefined' ? document.documentElement?.lang : '') || 'en').startsWith('de') ? 'de' : 'en';
    }
    /** Plain text for the decision dialog and its printable evidence appendix. */
    function assessmentText(claims, options = {}) {
        const t = labels[language(options)];
        return array(claims).map(claim => {
            const state = order.includes(claim.evidenceStatus) ? claim.evidenceStatus : 'NOT_ASSESSED';
            const parts = [t[state]];
            for (const [label, value] of [[t.rationale,claim.rationale], [t.quote,claim.requirementQuote],
                    [t.condition,claim.condition], [t.question,claim.question]]) {
                if (typeof value === 'string' && value.trim()) parts.push(label + ': ' + value);
            }
            return parts.join('\n');
        }).join('\n\n');
    }

    function status(claims) {
        const values = array(claims).map(claim => claim?.evidenceStatus);
        return order.find(value => values.includes(value)) || 'NOT_ASSESSED';
    }
    function questions(analysis) {
        return Object.entries(analysis?.nodeAssessments || {}).flatMap(([code, claims]) => array(claims)
            .filter(claim => claim?.evidenceStatus === 'UNRESOLVED' && typeof claim.question === 'string' && claim.question.trim())
            .map(claim => ({code, question:claim.question, requirementQuote:claim.requirementQuote || '', rationale:claim.rationale || ''})));
    }
    function hasQuestionsFor(analysis, ownerMatches) {
        const eligible = item => ownerMatches(item)
            && typeof item?.question === 'string' && item.question.trim().length > 0;
        const report = analysis?.relationSearchReport ?? analysis?.architectureView?.relationSearchReport;
        return Object.values(analysis?.nodeAssessments || {}).some(claims => array(claims)
            .some(claim => claim?.evidenceStatus === 'UNRESOLVED' && eligible(claim)))
            || Object.values(analysis?.analysisCoverage?.nodes || {}).some(node => ownerMatches(node)
                && typeof node?.reason === 'string' && node.reason.startsWith('CLARIFICATION:')
                && node.reason.slice('CLARIFICATION:'.length).trim().length > 0)
            || array(report?.sources).some(eligible)
            || array(report?.result?.unfinished).some(work => work?.reason === 'UNRESOLVED' && eligible(work));
    }
    function hasAuthorQuestions(analysis) {
        return hasQuestionsFor(analysis, item => item?.questionOwner !== 'ARCHITECTURE');
    }
    function hasArchitectureQuestions(analysis) {
        return hasQuestionsFor(analysis, item => item?.questionOwner === 'ARCHITECTURE')
            || array(analysis?.functionalDesign?.gaps).some(gap => typeof gap === 'string' && /^Passage [1-9][0-9]{0,8}: \S/.test(gap));
    }
    function badge(value, text) {
        return '<span class="requirement-evidence-status text-bg-' + (colors[value] || 'secondary')
            + '" data-evidence-status="' + escape(value) + '">' + escape(text) + '</span>';
    }
    const views = new Map();
    const pageSize = 10;
    function witnessText(w, t, compact, displayedCriterion) {
        const loc = w.location || {};
        const location = Number.isInteger(loc.passage) ? t.passage + ' ' + (loc.passage + 1) : t[loc.attribution];
        const counterparts = array(w.counterparts);
        const fields = [location, t[w.kind], w.nodeCode, t[w.direction], w.relationType,
            ...(compact ? counterparts.slice(0, 3) : counterparts), compact && counterparts.length > 3 ? "…" : "",
            t[w.state], t[w.necessity], t[w.scope], w.condition, w.quote && '“' + w.quote + '”',
            w.interpretation, w.question, t[w.questionOwner]];
        if (!compact && w.duty?.requiredEvidence && w.duty.requiredEvidence !== displayedCriterion) fields.push(t.dutyEvidence, w.duty.requiredEvidence);
        if (!compact && w.confirmedHandoff) fields.push(w.confirmedHandoff.inputState + ' → ' + w.confirmedHandoff.outputState);
        if (!compact) for (const c of array(w.catalogueConditions)) {
            const position = c.location || {};
            fields.push(t.catalogueCondition, c.hypothesisId, c.preparationId, c.condition,
                t[c.disposition] || c.disposition, c.requirementQuote && '“' + c.requirementQuote + '”',
                Number.isInteger(position.start) ? '[' + position.start + ', ' + position.end + ')' : t[position.attribution], c.rationale);
        }
        return fields.filter(Boolean)
            .map(value => compact && String(value).length > 180 ? String(value).slice(0, 180) + '…' : value).join(' · ');
    }
    function sourcePage(register, t, page, pages) {
        const start = page * pageSize;
        const passages = array(register.passages), witnesses = array(register.witnesses);
        const items = passages.slice(start, start + pageSize).map((p, i) =>
            '<p><strong>' + escape(t.passage) + ' ' + (start + i + 1) + '</strong> [' + escape(p.span.start) + ', '
            + escape(p.span.end) + ')<br><span style="white-space:pre-wrap">' + escape(p.span.exactText) + '</span></p>')
            .concat(witnesses.slice(start, start + pageSize).map((w, i) =>
                '<p><strong>' + escape(t.record) + ' ' + (start + i + 1) + '</strong> ' + escape(witnessText(w, t, false)) + '</p>'));
        return items.join('') + pager(t, page, pages);
    }
    function pager(t, page, pages) {
        return '<div>' + escape(t.page) + ' ' + (page + 1) + ' / ' + pages + ' '
            + [[page - 1,t.previous],[page + 1,t.next]].filter(([n]) => n >= 0 && n < pages)
                .map(([n,label]) => '<button type="button" class="btn btn-sm btn-outline-secondary" data-passage-page="'
                    + n + '">' + escape(label) + '</button>').join(' ') + '</div>';
    }
    function showPage(details, requestedPage) {
        const view = views.get(details?.dataset?.sourcePassages);
        if (!view || view.register.sourceSha256 !== details.dataset.sourceRevision) return;
        const dutyPage = details.dataset.inventory === 'duties';
        const count = dutyPage ? array(view.register.duties).length
            : Math.max(array(view.register.passages).length, array(view.register.witnesses).length);
        const pages = Math.ceil(Math.max(count, 1) / pageSize);
        const page = Math.max(0, Math.min(requestedPage, pages - 1));
        details.dataset.page = String(page);
        const pageHtml = dutyPage ? dutyRows(view.register, view.t, page, pages)
            : sourcePage(view.register, view.t, page, pages);
        const list = details.querySelector('[data-passage-list]');
        if (list.__pageHtml !== pageHtml) {
            list.innerHTML = pageHtml;
            list.__pageHtml = pageHtml;
        }
    }
    function textPassageCoverage(register) {
        if (register.textPassageCoverage) return register.textPassageCoverage;
        // Older JSON exports contain the complete inventory but only the physical passage count.
        const passages = array(register.passages);
        if (passages.length !== register.overview.passages || !Array.isArray(register.witnesses)
                || passages.some(p => typeof p?.span?.exactText !== 'string')) return register.overview;
        // Match Java String.isBlank(), including control separators and excluding nonbreaking spaces.
        const blank = /^[\u0009-\u000D\u001C-\u0020\u1680\u2000-\u2006\u2008-\u200A\u2028\u2029\u205F\u3000]*$/u;
        const content = passages.map(p => !blank.test(p.span.exactText));
        const attributed = new Set(register.witnesses.map(w => w.location?.passage).filter(i => Number.isInteger(i) && content[i]));
        return {passages: content.filter(Boolean).length, withEvidence: attributed.size};
    }

    function sourceOverview(register, t, surface, scope) {
        const heading = '<h3 class="h6">' + escape(t.passages) + '</h3>';
        if (!register?.overview) {
            views.delete(surface);
            return heading + '<p>' + escape(t.unrecorded) + '</p>';
        }
        const o = register.overview;
        const coverage = textPassageCoverage(register);
        views.set(surface, {register, t});
        const lines = [t.revision + ' ' + String(register.sourceSha256).slice(0, 12),
            coverage.withEvidence + ' ' + t.of + ' ' + coverage.passages + ' ' + t.withEvidence + ' · ' + (coverage.passages - coverage.withEvidence) + ' '
                + t.unvisited + ' · ' + o.unattributable + ' ' + t.unattached,
            Object.entries(o.passagesByState || {}).map(([k, n]) => (t[k] || k) + ' ' + n).join(' · '), t.verified + ': ' + o.modelVerifiedWitnesses, t.measured];
        if (scope) lines.splice(1, 0, t.roots + ": " + (array(scope.taxonomyRoots).join(", ") || t.allRoots));
        let body = lines.filter(Boolean).map(line => '<p class="small mb-1">' + escape(line) + '</p>').join('');
        for (const i of array(o.priorities)) {
            const w = register.witnesses?.[i];
            if (!w) continue;
            const p = w.location?.passage;
            body += '<p class="small mb-1">' + escape(witnessText(w, t, true))
                + (Number.isInteger(p) ? ' <button type="button" class="btn btn-link btn-sm" data-show-passage="' + p
                    + '">' + escape(t.openPassage) + ' ' + (p + 1) + '</button>' : '') + '</p>';
        }
        lines.length = 0;
        if (register.stopReason) {
            const value = String(register.stopReason);
            const message = window.TaxonomyCandidateEvidence?.warningText?.(value, t === labels.de ? 'de' : 'en');
            lines.push(t.stop + ': ' + (message && message !== value ? message : value.slice(0, 180)));
        }
        lines.push(t.more + ': ' + o.omittedIssues);
        return heading + body + lines.filter(Boolean).map(line => '<p class="small mb-1">' + escape(line) + '</p>').join('')
            + '<details data-source-passages="' + surface + '" data-source-revision="' + escape(register.sourceSha256) + '"><summary>' + escape(t.all) + '</summary><div data-passage-list tabindex="-1"></div></details>';
    }
    function dutyStates(t) {
        return {CONFLICT:t.CONFLICT, OPEN:t.OPEN, CONDITIONAL:t.CONDITIONAL, DESIGN_SUPPORTED:t.dutySupported};
    }
    function dutyRows(register, t, page, pages) {
        const states = dutyStates(t);
        const kinds = {FUNCTION:t.dutyFunction, PROHIBITION:t.dutyProhibition, QUALITY:t.QUALITY, CONSTRAINT:t.CONSTRAINT};
        const field = (label, value) => value ? '<dt>' + escape(label) + '</dt><dd class="text-break">' + escape(value) + '</dd>' : '';
        const items = array(register.duties).slice(page * pageSize, (page + 1) * pageSize).map(duty => {
            const sources = array(duty.witnessIndices).filter(i => Number.isSafeInteger(i) && i >= 0)
                .map(i => array(register.witnesses)[i]).filter(Boolean);
            const label = duty.origin === 'SOURCE_CANDIDATE' ? t.dutyCandidate : (states[duty.state] || t.OPEN) + ' · ' + t.dutyModel;
            return '<li class="mb-2"><strong>' + escape(label) + '</strong>'
                + '<blockquote class="text-break mb-1">' + escape(duty.span.exactText) + '</blockquote>'
                + '<dl class="requirement-evidence-meta">' + field(t.kinds, kinds[duty.kind]) + field(t.actor, duty.actor)
                + field(t.object, duty.object) + field(t.condition, duty.condition) + field(t.dutyEvidence, duty.requiredEvidence)
                + '</dl>' + (sources.length ? '<details><summary>' + escape(t.dutyWitnesses) + ' (' + sources.length + ')</summary>'
                    + sources.map(w => '<p class="small text-break">' + escape(witnessText(w, t, false, duty.requiredEvidence)) + '</p>').join('')
                    + '</details>' : '') + '</li>';
        });
        return '<ol start="' + (page * pageSize + 1) + '">' + items.join('') + '</ol>' + pager(t, page, pages);
    }
    function dutyOverview(register, t, surface) {
        if (register?.extractionStatus !== 'PARTIAL') return '';
        const duties = array(register.duties).filter(duty => duty?.span?.exactText);
        const states = dutyStates(t);
        const state = duty => Object.hasOwn(states, duty.state) ? duty.state : 'OPEN';
        const reviewed = duties.filter(duty => duty.origin !== 'SOURCE_CANDIDATE');
        const flagged = duties.length - reviewed.length;
        const counts = new Map();
        for (const duty of reviewed) counts.set(state(duty), (counts.get(state(duty)) || 0) + 1);
        const countsText = Object.entries(states).filter(([key]) => counts.has(key))
            .map(([key, label]) => label + ' ' + counts.get(key)).join(' · ');
        const spans = new Set(duties.map(duty => duty.span.start + '/' + duty.span.end));
        const distinct = spans.size < duties.length ? t.dutySpans + ' ' + spans.size + ' · ' + t.dutyEntries + ' ' + duties.length : '';
        const next = ['CONFLICT', 'OPEN', 'CONDITIONAL'].map(key => reviewed.find(duty => state(duty) === key)).find(Boolean);
        const issue = array(next?.witnessIndices).map(i => register.witnesses?.[i]).find(w => w?.question);
        const action = [next?.state === 'CONFLICT' ? t.dutyConflict : next?.state === 'CONDITIONAL' ? t.dutyCondition : '',
            next?.requiredEvidence ? t.dutyEvidence + ' · ' + next.requiredEvidence : '',
            issue && [t[issue.questionOwner], issue.question].filter(Boolean).join(' · ')].filter(Boolean).join(' · ');
        return '<section data-duty-review><h3 class="h6">' + escape(t.dutyTitle) + '</h3>'
            + (distinct ? '<p class="mb-1">' + escape(distinct) + '</p>' : '')
            + (countsText ? '<p class="mb-1">' + escape(countsText) + '</p>' : '')
            + (flagged ? '<p class="mb-1">' + escape(t.dutyCandidates + ': ' + flagged) + '</p>' : '')
            + (next ? '<p class="mb-1 text-break"><strong>' + escape(t.dutyNext) + '</strong> · ' + escape(next.span.exactText)
                + (action ? ' · ' + escape(action) : '') + '</p>' : '')
            + '<p class="small">' + escape(duties.length ? t.dutyPartial : t.dutyEmpty) + '</p>'
            + (duties.length ? '<details data-source-passages="' + surface + '" data-inventory="duties" data-source-revision="'
                + escape(register.sourceSha256) + '"><summary>' + escape(t.dutyAll) + '</summary><div data-passage-list tabindex="-1"></div></details>' : '')
            + '</section>';
    }
    function sourceProcess(analysis, t) {
        const register = analysis?.requirementEvidence, review = register?.sourceProcessReview;
        const report = analysis?.relationSearchReport || analysis?.architectureView?.relationSearchReport;
        if (!review?.sourceSha256 || review.sourceSha256 !== register.sourceSha256
                || (report && report.originalSha256 !== review.sourceSha256)) return '';
        const source = array(register.passages).map(p => p?.span?.exactText || '').join('');
        const numbers = new Map(), rows = [];
        function wording(range, within) {
            return Number.isSafeInteger(range?.start) && Number.isSafeInteger(range?.end) && range.start >= within.start
                && range.end <= within.end && range.end > range.start ? source.slice(range.start, range.end) : '';
        }
        const bounds = {start:0, end:source.length};
        for (const row of array(review.clauses)) {
            const quote = wording(row?.span, bounds);
            if (!quote || !['TRANSFER','CONDITION','OTHERWISE'].includes(row.kind)) continue;
            let label = row.kind === 'TRANSFER' ? t.processTransfer : t.processCondition;
            if (row.kind === 'OTHERWISE') label = numbers.has(row.alternativeTo)
                ? t.processElse + ' ' + numbers.get(row.alternativeTo) : t.processUnbound;
            const number = rows.length + 1;
            if (row.kind === 'CONDITION') numbers.set(row.span.start, number);
            let detail = '';
            const condition = wording(row.condition, row.span), action = wording(row.action, row.span);
            if (condition && action) detail += '<p class="mb-1">' + escape(t.condition + ' · ' + condition)
                + ' | ' + escape(t.processAction + ' · ' + action) + '</p>';
            if (row.transfer && action) {
                const from = wording(row.transfer.sender, row.action), to = wording(row.transfer.recipient, row.action);
                const object = wording(row.transfer.object, row.action), verb = wording(row.transfer.verb, row.action);
                if (from && to && object && verb) detail += '<p class="mb-1">' + escape(t.processFrom + ' · ' + from)
                    + ' | ' + escape(t.processTo + ' · ' + to) + ' | ' + escape(t.processObject + ' · ' + object) + '</p>';
            }
            rows.push('<li class="mb-2 text-break"><strong>' + escape(label) + '</strong> · ' + escape(quote) + detail + '</li>');
        }
        const remaining = Number.isSafeInteger(review.unexaminedSentences) && review.unexaminedSentences > 0
            ? '<p>' + escape(t.processRemaining) + ' · ' + review.unexaminedSentences + '</p>' : '';
        return rows.length || remaining ? '<section data-source-process><h3 class="h6">' + escape(t.processTitle) + '</h3><p class="small">'
            + escape(t.processScope) + '</p>' + remaining + (rows.length ? '<ol>' + rows.join('') + '</ol>' : '') + '</section>' : '';
    }
    function outcomeEvidence(analysis, t) {
        const register = analysis?.requirementEvidence, trace = register?.outcomeTrace;
        const report = Object.hasOwn(analysis || {}, 'relationSearchReport')
            ? analysis.relationSearchReport : analysis?.architectureView?.relationSearchReport;
        if (trace?.version !== 1 || !trace.sourceSha256 || trace.sourceSha256 !== register.sourceSha256
            || (report && report.originalSha256 !== trace.sourceSha256) || analysis?.analysisScope?.mode === 'TAXONOMIES_ONLY') return '';
        const roots = new Set(array(analysis?.analysisScope?.taxonomyRoots));
        const visible = new Set();
        const admit = node => { if (node && roots.has(node.root)) visible.add(node.id); };
        if (roots.size) {
            array(report?.sources).forEach(source => admit(source?.node));
            array(report?.result?.edges).forEach(edge => { admit(edge?.contribution?.source); admit(edge?.target); });
        }
        function stepLine(step) {
            const h = step.transfer;
            const guard = step.guard;
            const passage = step.passageIndex;
            return '<li class="mb-2 text-break"><strong>' + escape(h.inputState) + ' → ' + escape(h.outputState) + '</strong>'
                + '<br>' + escape(t.operational) + ' · ' + escape(h.sourceId) + ' → ' + escape(h.targetId)
                + '<br>' + escape(t.catalogueRelation) + ' · ' + escape(h.catalogueSourceId) + ' ' + escape(h.catalogueRelation) + ' → ' + escape(h.catalogueTargetId)
                + (h.condition ? '<br>' + escape(t.condition) + ' · ' + escape(h.condition) : '')
                + (typeof guard?.holds === 'boolean' ? ' · ' + escape(guard.holds ? t.holds : t.doesNotHold) + ' · ' + escape(guard.propositionQuote) : '')
                + '<br><small>' + escape(t.record) + ' #' + (step.witnessIndex + 1) + '</small>'
                + (Number.isInteger(passage) && register.passages?.[passage] ? ' <button type="button" class="btn btn-link btn-sm" data-show-passage="' + passage
                    + '">' + escape(t.openPassage) + ' ' + (passage + 1) + '</button>' : '') + '</li>';
        }
        const cards = [];
        for (const outcome of array(trace.outcomes)) {
            const selected = array(outcome?.selectedPath), others = array(outcome?.additionalSteps), all = [...selected, ...others];
            if (typeof outcome?.id !== 'string' || !outcome.id || !all.length || !all.every(s => {
                const w = register.witnesses?.[s?.witnessIndex], h = w?.confirmedHandoff, x = s?.transfer;
                if (w?.kind !== 'VERIFIED_RELATION' || !h || !x || !Number.isSafeInteger(s.witnessIndex)
                    || h.goalQuote !== outcome.goal || h.actorQuote !== outcome.actor || h.objectQuote !== outcome.object
                    || h.inputState !== x.inputState || h.outputState !== x.outputState || h.position !== x.position
                    || x.condition !== (w.condition || '') || x.catalogueRelation !== w.relationType || h.type !== w.relationType
                    || h.direction !== w.direction || w.counterparts?.length !== 1 || w.counterparts[0] !== h.peerId
                    || (s.passageIndex ?? null) !== (w.location?.passage ?? null) || !['INCOMING','OUTGOING'].includes(h.transfer)
                    || !['INCOMING','OUTGOING'].includes(h.direction)
                    || x.state !== (w.state === 'CONDITIONAL' ? 'CONDITIONAL' : w.state === 'SUPPORTED' ? 'CHECKED' : '')
                    || s.guard?.propositionQuote !== h.branch?.propositionQuote || s.guard?.conditionQuote !== h.branch?.conditionQuote
                    || s.guard?.holds !== h.branch?.holds) return false;
                const from = outgoing => outgoing ? w.nodeCode : h.peerId;
                return x.sourceId === from(h.transfer === 'OUTGOING') && x.targetId === from(h.transfer === 'INCOMING')
                    && x.catalogueSourceId === from(h.direction === 'OUTGOING') && x.catalogueTargetId === from(h.direction === 'INCOMING')
                    && (!roots.size || [w.nodeCode, h.peerId].every(id => visible.has(id)));
            })) continue;
            const states = {CONNECTED:t.pathTitle, BRANCH_CONSISTENT:t.conditionalPathTitle, PARTIAL:t.disconnected,
                COMPATIBILITY_OPEN:t.conditionalReview, CONFLICT:t.branchConflict};
            if (!Object.hasOwn(states, outcome.state)) continue;
            if (selected.length) {
                const guarded = selected.filter(s => s.transfer.state === 'CONDITIONAL');
                const first = guarded[0]?.guard;
                if (selected.length < 2 || new Set(selected.map(s => s.witnessIndex)).size !== selected.length
                    || !selected.some(s => s.transfer.catalogueRelation !== 'ASSIGNED_TO')
                    || !selected.every((s, i) => s.transfer.position === (i === 0 ? 'START' : i === selected.length - 1 ? 'END' : 'INTERMEDIATE')
                        && (i === 0 || selected[i - 1].transfer.targetId === s.transfer.sourceId && selected[i - 1].transfer.outputState === s.transfer.inputState))
                    || (guarded.length ? outcome.state !== 'BRANCH_CONSISTENT' || !first || !guarded.every(s => s.guard
                        && s.guard.holds === first.holds && s.guard.propositionQuote === first.propositionQuote
                        && s.guard.conditionQuote === first.conditionQuote && s.transfer.condition === first.conditionQuote)
                        : outcome.state !== 'CONNECTED')) continue;
            } else if (['CONNECTED','BRANCH_CONSISTENT'].includes(outcome.state)) continue;
            cards.push('<article class="mb-3 text-break" data-outcome-id="' + escape(outcome.id) + '"><blockquote class="mb-1">' + escape(outcome.goal)
                + '</blockquote><p class="small mb-1">' + escape(t.actor) + ' · ' + escape(outcome.actor) + ' | ' + escape(t.object) + ' · ' + escape(outcome.object)
                + ' | ID ' + escape(outcome.id.slice(0, 12)) + '</p><p class="mb-1"><strong>' + escape(states[outcome.state]) + '</strong></p>'
                + (selected.length && ['CONNECTED','BRANCH_CONSISTENT'].includes(outcome.state) ? '<ol data-selected-handoffs>' + selected.map(stepLine).join('') + '</ol>' : '')
                + (others.length ? '<details data-additional-handoffs><summary>' + escape(t.otherSteps) + ' (' + others.length + ')</summary><ul>'
                    + others.map(stepLine).join('') + '</ul></details>' : '') + '</article>');
        }
        if (cards.length) {
            const states = dutyStates(t);
            const constraints = array(register.duties).filter(d => d?.span?.exactText && ['PROHIBITION','CONSTRAINT'].includes(d.kind));
            if (constraints.length) cards.push('<section><h3 class="h6">' + escape(t.independent) + '</h3><ul>'
                + constraints.map(d => '<li class="text-break">' + escape(d.origin === 'SOURCE_CANDIDATE' ? t.dutyCandidate : states[d.state] || t.OPEN) + ' · ' + escape(d.span.exactText)
                    + (d.requiredEvidence ? ' · ' + escape(d.requiredEvidence) : '') + '</li>').join('') + '</ul></section>');
        }
        const source = array(register.passages).map(p => p?.span?.exactText || '').join('');
        const decisions = array(trace.sourceDecisions).filter(d => typeof d?.quote === 'string' && d.quote.trim()
            && Number.isSafeInteger(d.start) && Number.isSafeInteger(d.end) && d.start >= 0 && d.end <= source.length
            && d.quote === source.slice(d.start, d.end));
        if (decisions.length) cards.push('<section><h3 class="h6">' + escape(t.openDecisions) + '</h3><ul>' + decisions.map(d => '<li class="text-break">' + escape(d.quote) + '</li>').join('') + '</ul></section>');
        return cards.length ? '<section data-outcome-trace><h3 class="h6">' + escape(t.flows) + '</h3>' + cards.join('') + '</section>' : '';
    }
    function workflowEvidence(analysis, t) {
        const report = Object.hasOwn(analysis || {}, 'relationSearchReport')
            ? analysis.relationSearchReport : analysis?.architectureView?.relationSearchReport;
        const register = analysis?.requirementEvidence;
        if (!report || analysis?.analysisScope?.mode === 'TAXONOMIES_ONLY'
                || (register?.sourceSha256 && register.sourceSha256 !== report.originalSha256)) return '';
        const allowedRoots = new Set(array(analysis?.analysisScope?.taxonomyRoots));
        const flows = array(report.functionalFlows);
        const heading = '<h3 class="h6">' + escape(t.flows) + '</h3>';
        if (!flows.length) {
            if (!Number.isSafeInteger(report.functionalFlowSourcesOffered) || report.functionalFlowSourcesOffered <= 0) return '';
            const offered = allowedRoots.size ? array(report.sources).filter(source =>
                source?.flowPeersOffered === true && allowedRoots.has(source.node?.root)).length : report.functionalFlowSourcesOffered;
            if (!offered) return '';
            return '<section data-functional-flows>' + heading + '<p class="small">' + escape(t.offeredCount) + ': ' + offered
                + '. ' + escape(t.noWorkflow) + '</p></section>';
        }
        const nodes = new Map();
        if (allowedRoots.size) {
            const add = node => { if (node?.id && node.root) nodes.set(node.id, node.root); };
            array(report.sources).forEach(source => add(source?.node));
            array(report.result?.edges).forEach(edge => { add(edge?.contribution?.source); add(edge?.target); });
        }
        const textPresent = value => typeof value === 'string' && value.trim().length > 0;
        const label = step => step.inputState + ' → ' + step.outputState;
        function validPath(path, steps, conditional) {
            if (path.length < 2 || new Set(path).size !== path.length) return false;
            let previous, sawCondition = false;
            for (const [i, index] of path.entries()) {
                if (!Number.isSafeInteger(index)) return false;
                const step = steps[index];
                if (!step || !(step.state === 'CHECKED' || (conditional && step.state === 'CONDITIONAL'))
                        || !textPresent(step.sourceId) || !textPresent(step.targetId)
                        || step.position !== (i === 0 ? 'START' : i === path.length - 1 ? 'END' : 'INTERMEDIATE')
                        || (previous && (previous.targetId !== step.sourceId || previous.outputState !== step.inputState))) return false;
                if (step.state === 'CONDITIONAL') sawCondition = true;
                previous = step;
            }
            return !conditional || sawCondition;
        }
        function catalogueRelation(step) {
            const from = step.catalogueSourceId, to = step.catalogueTargetId;
            if (![from, to, step.catalogueRelation].every(textPresent)
                    || !((from === step.sourceId && to === step.targetId) || (from === step.targetId && to === step.sourceId))) return '';
            return '<br>' + escape(t.catalogueRelation) + ' · ' + escape(from) + ' '
                + escape(step.catalogueRelation) + ' → ' + escape(to);
        }
        function pathDiagnostics(flow, steps) {
            const items = [];
            for (const diagnostic of array(flow.pathDiagnostics)) {
                if (typeof diagnostic?.kind !== 'string' || !Object.hasOwn(t.pathGaps, diagnostic.kind)) continue;
                const indices = diagnostic.stepIndices;
                if (!Array.isArray(indices) || !indices.length || indices.length > steps.length
                        || new Set(indices).size !== indices.length) continue;
                let valid = true;
                for (const index of indices) {
                    if (!Number.isSafeInteger(index) || index < 0 || index >= steps.length || !steps[index]) {
                        valid = false;
                        break;
                    }
                }
                if (!valid) continue;
                items.push('<li>' + escape(t.pathGaps[diagnostic.kind]) + ' <span class="text-muted">· '
                    + indices.map(index => '#' + (index + 1)).join(', ') + '</span></li>');
            }
            return items.length ? '<div class="small mb-2" data-workflow-diagnostics><strong>'
                + escape(t.pathGapsTitle) + '</strong><ul class="mb-1">' + items.join('') + '</ul></div>' : '';
        }
        function branchEvidence(flow, steps) {
            const groups = [];
            for (const branch of array(flow.branchEvidence)) {
                const guard = branch?.guard;
                const indices = array(branch?.stepIndices);
                if (!textPresent(guard?.propositionQuote) || !textPresent(guard.conditionQuote)
                        || typeof guard.holds !== 'boolean' || !indices.length
                        || !indices.every(i => Number.isSafeInteger(i) && steps[i]?.state === 'CONDITIONAL'
                            && textPresent(steps[i].condition))) continue;
                const included = new Set(indices);
                const links = array(branch.joins).filter(join => {
                    const a = steps[join?.before], b = steps[join?.after];
                    return Number.isSafeInteger(join?.before) && Number.isSafeInteger(join.after) && join.before !== join.after
                        && (included.has(join.before) || included.has(join.after)) && a && b
                        && (included.has(join.before) || a.state === 'CHECKED') && (included.has(join.after) || b.state === 'CHECKED')
                        && a.position !== 'END' && b.position !== 'START' && a.targetId === b.sourceId && a.outputState === b.inputState
                        && [a,b].every(step => textPresent(step.catalogueRelation) && step.catalogueRelation !== 'ASSIGNED_TO');
                });
                groups.push('<li>' + escape(guard.holds ? t.holds : t.doesNotHold) + ' · ' + escape(guard.propositionQuote)
                    + ' · ' + escape(t.condition) + ': ' + escape(guard.conditionQuote) + '<br>' + escape(t.branchSteps)
                    + ': ' + indices.map(i => i + 1).join(', ') + (links.length ? '<br>' + escape(t.matchedSteps) + ': '
                        + links.map(join => (join.before + 1) + ' → ' + (join.after + 1)).join(', ') : '') + '</li>');
            }
            return groups.length ? '<ul class="small" data-branch-evidence>' + groups.join('') + '</ul>' : '';
        }
        function goalLink(quote) {
            if (!register?.overview || !report.originalSha256 || report.originalSha256 !== register.sourceSha256) return '';
            let index = -1;
            for (const [i, passage] of array(register.passages).entries()) {
                const text = passage?.span?.exactText;
                if (typeof text !== 'string') continue;
                const at = text.indexOf(quote);
                if (at < 0) continue;
                if (index >= 0 || text.indexOf(quote, at + 1) >= 0) return '';
                index = i;
            }
            return index < 0 ? '' : ' <button type="button" class="btn btn-link btn-sm" data-show-passage="' + index + '">'
                + escape(t.openPassage) + ' ' + (index + 1) + '</button>';
        }
        const content = [];
        for (const flow of flows) {
            const steps = array(flow?.steps);
            if (![flow?.goalQuote, flow?.actorQuote, flow?.objectQuote].every(textPresent) || !steps.length
                    || !steps.every(step => textPresent(step?.inputState) && textPresent(step.outputState)
                        && (textPresent(step.sourceId) || textPresent(step.targetId))
                        && ['START','INTERMEDIATE','END'].includes(step.position)
                        && ['OPEN','CONDITIONAL','CHECKED'].includes(step.state))) continue;
            // Suppress the entire cross-scope flow, including its quoted goal and conditions.
            if (allowedRoots.size && !steps.every(step => [step.sourceId,step.targetId]
                .filter(Boolean).every(id => allowedRoots.has(nodes.get(id))))) continue;
            const checkedPath = array(flow.connectedPath);
            const conditionalPath = array(flow.conditionalPath);
            const joined = validPath(checkedPath, steps, false);
            const review = flow.conditionReview;
            const guarded = review?.state !== 'CONFLICT' && validPath(conditionalPath, steps, true);
            const guardLabels = array(review?.guards).filter(guard => textPresent(guard?.propositionQuote)
                && typeof guard.holds === 'boolean').map(guard => (guard.holds ? t.holds : t.doesNotHold) + ' · ' + guard.propositionQuote);
            const gap = steps.find(step => step.state === 'OPEN');
            const chosen = joined ? checkedPath : guarded && review?.state === 'BRANCH_CONSISTENT' ? conditionalPath : [];
            const chosenSet = new Set(chosen);
            const others = steps.map((_, i) => i).filter(i => !chosenSet.has(i));
            function line(i) {
                const step = steps[i];
                return '<li class="mb-1 text-break"><strong>' + escape(label(step)) + '</strong> · '
                    + escape(t[step.state]) + '<br>' + escape(t[step.position]) + ' · ' + escape(step.sourceId || t.unmapped)
                    + ' → ' + escape(step.targetId || t.unmapped) + catalogueRelation(step) + (textPresent(step.condition) ? '<br>' + escape(t.condition) + ': ' + escape(step.condition) : '')
                    + '<br><small>#' + (i + 1) + '</small></li>';
            }
            content.push('<article class="mb-3"><blockquote class="mb-1 text-break">' + escape(flow.goalQuote) + goalLink(flow.goalQuote) + '</blockquote>'
                + '<p class="small mb-1">' + escape(t.actor) + ': ' + escape(flow.actorQuote) + ' · ' + escape(t.object) + ': ' + escape(flow.objectQuote) + '</p>'
                + (joined || !guarded ? '<p class="mb-1">' + (joined ? escape(t.connected) + ': '
                    + checkedPath.map(i => i + 1).join(' → ') : escape(t.disconnected)) + '</p>' : '')
                + (guarded ? '<p class="mb-1">' + escape(t.conditionalSequence) + ' · '
                    + conditionalPath.map(i => i + 1).join(' → ') + '. ' + escape(review?.state === 'BRANCH_CONSISTENT' ? t.branchConsistent : t.conditionalReview) + '</p>' : '')
                + (review?.state === 'CONFLICT' ? '<p class="mb-1">' + escape(t.branchConflict) + '</p>' : '')
                + ((guarded || review?.state === 'CONFLICT') && guardLabels.length
                    ? '<ul class="small">' + guardLabels.map(line => '<li>' + escape(line) + '</li>').join('') + '</ul>' : '')
                + branchEvidence(flow, steps)
                + (!chosen.length ? pathDiagnostics(flow, steps) : '')
                + (gap ? '<p class="small mb-1">' + escape(t.openTransition) + ': ' + escape(label(gap)) + '</p>' : '')
                + (chosen.length ? '<ol data-selected-workflow-steps>' + chosen.map(line).join('') + '</ol>' : '')
                + (others.length ? '<details><summary>' + escape(t.transitions) + ' (' + others.length + ')</summary><ul>'
                    + others.map(line).join('') + '</ul></details>' : '') + '</article>');
        }
        return content.length ? '<section data-functional-flows>' + heading + content.join('') + '</section>' : '';
    }
    function operationalDesign(analysis, t) {
        const register = analysis?.requirementEvidence;
        const design = register?.operationalDesign, context = design?.context;
        const report = analysis?.relationSearchReport || analysis?.architectureView?.relationSearchReport;
        if (!context?.sourceSha256 || context.sourceSha256 !== register.sourceSha256
                || (report && report.originalSha256 !== context.sourceSha256)
                || analysis?.analysisScope?.mode === 'TAXONOMIES_ONLY') return '';
        const participants = new Map(array(design.participants).map(node => [node.id, node]));
        const roots = array(analysis?.analysisScope?.taxonomyRoots);
        if (![context.authority, context.report, context.panel].every(id => participants.has(id)
                && (!roots.length || roots.includes(participants.get(id).root)))) return '';
        const original = array(register.passages).map(p => p?.span?.exactText || '').join('');
        const witnesses = array(register.witnesses);
        const rows = [];
        for (const [role, key] of [['documentedAward', 'decision'], ['returnForRevision', 'revision']]) {
            const step = array(register.workflowSteps).find(row => row.fragment === 'PROCUREMENT_AWARD' && row.role === role);
            const span = context[key], finding = design.review?.[key], path = design.proposal?.[key];
            if (!step || !span?.exactText || !Number.isInteger(span.start) || !Number.isInteger(span.end) || span.start < 0
                    || span.end > original.length || original.slice(span.start, span.end) !== span.exactText
                    || span.start !== step.source?.start || span.end !== step.source.end || span.exactText !== step.source.exactText
                    || !finding || !path || !['DESIGN_SUPPORTED','CONDITIONAL','OPEN','CONFLICT'].includes(step.modelState)
                    || (step.operationalReviewId && step.operationalReviewId !== design.review.proposalId)) continue;
            const refs = array(step.prerequisiteWitnesses), direct = array(step.witnesses);
            if (![...refs, ...direct].every(i => Number.isInteger(i) && witnesses[i])) continue;
            const state = {DESIGN_SUPPORTED:t.dutySupported, CONDITIONAL:t.operationalCondition, OPEN:t.OPEN, CONFLICT:t.CONFLICT}[step.modelState];
            const transitions = array(path.steps);
            if (!transitions.every(part => participants.has(part.fromCode) && participants.has(part.toCode))) continue;
            const items = transitions.map(part => '<li>' + escape(t[part.input] || part.input) + ' → '
                    + escape(t[part.output] || part.output) + ' · ' + escape(part.fromCode)
                    + (part.fromCode === part.toCode ? '' : ' → ' + escape(part.toCode)) + '</li>').join('');
            const proof = (indices, heading) => indices.length ? '<details><summary>' + escape(heading) + '</summary><ul>'
                + indices.map(i => '<li>' + escape(witnessText(witnesses[i], t, true)) + '</li>').join('') + '</ul></details>' : '';
            rows.push('<details class="mb-2"><summary>' + escape(t[role]) + ' · ' + escape(state) + '</summary>'
                + '<blockquote class="my-1">' + escape(span.exactText) + '</blockquote>'
                + (path.conditionQuote ? '<p>' + escape(t.condition) + ' · ' + escape(path.conditionQuote) + (typeof path.conditionHolds === 'boolean'
                    ? ' · ' + escape(path.conditionHolds ? t.holds : t.doesNotHold) : '') + '</p>' : '')
                + (items ? '<ol>' + items + '</ol>' : '') + '<p>' + escape(t.operationReview) + ' · ' + escape(finding.rationale) + '</p>'
                + proof(refs, t.prerequisites) + proof(direct, t.witnesses) + '</details>');
        }
        return rows.length ? '<section data-operational-design class="text-break"><h3 class="h6">' + escape(t.operationTitle)
                + '</h3>' + rows.join('') + '</section>' : '';
    }
    function externalHandoffs(analysis, t) {
        const register = analysis?.requirementEvidence;
        const entries = array(register?.externalHandoffs);
        if (!entries.length) return '';
        const report = Object.hasOwn(analysis || {}, 'relationSearchReport')
            ? analysis.relationSearchReport : analysis?.architectureView?.relationSearchReport;
        if (analysis?.analysisScope?.mode === 'TAXONOMIES_ONLY'
            || (report && register.sourceSha256 !== report.originalSha256)) return '';
        const roots = new Set(array(analysis?.analysisScope?.taxonomyRoots));
        const visible = new Set();
        const admit = node => { if (node && roots.has(node.root)) visible.add(node.id); };
        if (roots.size) {
            array(report?.sources).forEach(source => admit(source?.node));
            array(report?.result?.edges).forEach(edge => { admit(edge?.contribution?.source); admit(edge?.target); });
        }
        const rows = entries.filter(e => e && ['OPEN', 'REJECTED', 'VERIFIED_DESIGN'].includes(e.state)
            && (!roots.size || [e.sourceId, e.predecessorSourceId, e.predecessorTargetId].every(id => visible.has(id))));
        if (!rows.length) return '';
        return '<section data-external-handoffs class="text-break"><h3 class="h6">' + escape(t.externalTitle) + '</h3>'
            + rows.map(e => '<article class="mb-3"><strong>' + escape(t[e.state]) + '</strong> · ' + escape(e.sourceId)
                + '<blockquote class="my-1">' + escape(e.goalQuote) + '</blockquote>'
                + (e.recipientQuote ? '<p class="mb-1">' + escape(t.recipient) + ' · ' + escape(e.recipientQuote) + '</p>' : '')
                + (e.condition ? '<p class="mb-1">' + escape(t.condition) + ' · ' + escape(e.condition) + '</p>' : '')
                + '<p class="mb-1">' + escape(e.inputState) + ' → ' + escape(e.outputState) + '</p>'
                + (e.rationale ? '<p class="small mb-1">' + escape(e.rationale) + '</p>' : '') + '</article>').join('') + '</section>';
    }
    function html(analysis, options) {
        options = options || {};
        const t = labels[language(options)], map = analysis?.nodeAssessments || {};
        const entries = Object.entries(map).filter(([code, claims]) => (!options.nodeCode || options.nodeCode === code) && array(claims).length)
            .sort((a,b) => order.indexOf(status(a[1])) - order.indexOf(status(b[1])) || a[0].localeCompare(b[0]));
        const kinds = new Set(), names = new Map();
        function visit(nodes) {
            array(nodes).forEach(node => { if (!node) return; names.set(node.code, node.name || node.nameEn || node.code); visit(node.children); });
        }
        visit(options.tree || analysis?.tree);
        entries.forEach(([, claims]) => array(claims).forEach(claim => {
            if (typeof claim.requirementQuote !== 'string' || !claim.requirementQuote.trim()) return;
            [...array(claim.subjectKinds), ...array(claim.requirementKinds)].forEach(kind => { if (kind !== 'UNSPECIFIED') kinds.add(kind); });
        }));
        const missing = Object.keys(analysis?.scores || {}).filter(code => !array(map[code]).length && (!options.nodeCode || code === options.nodeCode)).length;
        const trace = options.nodeCode ? '' : outcomeEvidence(analysis, t);
        const search = options.nodeCode ? '' : workflowEvidence(analysis, t);
        const compact = options.compact && !options.nodeCode;
        const coverage = analysis?.requirementEvidence?.overview ? textPassageCoverage(analysis.requirementEvidence) : null;
        const overview = coverage ? coverage.withEvidence + ' ' + t.of + ' ' + coverage.passages + ' ' + t.withEvidence : t.unrecorded;
        const close = compact ? '</div></details>' : '</section>';
        let result = '<' + (compact ? 'details data-evidence-overview' : 'section')
            + ' class="requirement-evidence border rounded p-3 my-3" data-requirement-evidence>'
            + (compact ? '<summary class="fw-semibold" data-evidence-overview-summary>' + escape(t.title)
                + '<span class="d-block small fw-normal">' + escape(overview) + '</span></summary><div class="mt-3">' : '')
            + (options.nodeCode ? '' : sourceProcess(analysis, t) + operationalDesign(analysis, t) + trace + (trace.includes('data-outcome-id=') && search ? '<details><summary>' + escape(t.searchDetails) + '</summary>' + search + '</details>' : search)
                + externalHandoffs(analysis, t) + dutyOverview(analysis?.requirementEvidence, t, options.surface === 'portfolio' ? 'portfolio' : 'live')
                + sourceOverview(analysis?.requirementEvidence, t, options.surface === 'portfolio' ? 'portfolio' : 'live', analysis?.analysisScope))
            + '<h3 class="h6 mt-3">' + escape(t.title) + '</h3><p class="small text-body-secondary">' + escape(t.explanation) + '</p>';
        if (!entries.length) return result + '<p class="mb-0">' + badge('NOT_ASSESSED', t.NOT_ASSESSED) + '</p>' + close;
        result += '<p class="small mb-2">' + escape(t.classified) + ': ' + entries.length + ' · ' + escape(t.missing) + ': ' + missing + '</p>';
        if (kinds.size) result += '<p class="small">' + escape(t.kinds) + ': ' + escape(Array.from(kinds).map(k => t[k] || k).join(' · ')) + '</p>';
        result += '<details class="requirement-evidence-list"><summary>' + escape(t.details) + '</summary>';
        entries.forEach(([code, claims]) => {
            const aggregate = status(claims);
            result += '<details class="requirement-evidence-node mt-2" data-evidence-node="' + escape(code) + '"><summary>'
                + badge(aggregate, t[aggregate]) + ' <strong>' + escape(code) + '</strong>'
                + (names.has(code) && names.get(code) !== code ? ' · ' + escape(names.get(code)) : '') + '</summary>';
            array(claims).forEach(claim => {
                const value = order.includes(claim.evidenceStatus) ? claim.evidenceStatus : 'NOT_ASSESSED';
                result += '<article class="requirement-evidence-claim mt-2 p-3 border rounded">' + badge(value, t[value])
                    + '<dl class="requirement-evidence-meta mt-2">';
                [['relation',claim.contributionType],['basis',claim.evidenceBasis],['necessity',claim.necessity],['scope',claim.scope]].forEach(([key,v]) => {
                    result += '<dt>' + escape(t[key]) + '</dt><dd>' + escape(t[v] || v || t.UNSPECIFIED) + '</dd>';
                });
                result += '<dt>' + escape(t.kinds) + '</dt><dd>' + escape([...array(claim.subjectKinds), ...array(claim.requirementKinds)].map(v => t[v] || v).join(' · ')) + '</dd></dl>';
                [['quote',claim.requirementQuote],['condition',claim.condition],['rationale',claim.rationale],['question',claim.question]].forEach(([key,v]) => {
                    if (typeof v !== 'string' || !v.trim()) return;
                    result += '<div class="requirement-evidence-' + key + ' mt-2"><strong>' + escape(t[key]) + '</strong>'
                        + (key === 'quote' ? '<blockquote>' : '<p>') + escape(v) + (key === 'quote' ? '</blockquote>' : '</p>') + '</div>';
                });
                if (typeof claim.question === 'string' && claim.question.trim()
                        && ['REQUIREMENT_AUTHOR', 'ARCHITECTURE'].includes(claim.questionOwner)) {
                    result += '<p class="small text-body-secondary mb-0">' + escape(t.questionOwner) + ': <span>'
                        + escape(t[claim.questionOwner]) + '</span></p>';
                }
                result += '</article>';
            });
            result += '</details>';
        });
        return result + '</details>' + close;
    }
    function refresh() {
        if (typeof document === 'undefined' || !window.TaxonomyState) return;
        const state = window.TaxonomyState, anchor = document.getElementById('statusArea');
        if (!anchor) return;
        let host = document.getElementById('taxonomyRequirementEvidence');
        if (!host) { host = document.createElement('div'); host.id = 'taxonomyRequirementEvidence'; anchor.insertAdjacentElement('afterend', host); }
        const visible = Boolean(state.currentRequirementEvidence) || array(state.currentRelationSearchReport?.functionalFlows).length > 0
            || state.currentRelationSearchReport?.functionalFlowSourcesOffered > 0
            || state.currentScores !== null || Object.keys(state.currentNodeAssessments || {}).length > 0;
        host.hidden = !visible;
        if (!visible) views.delete("live");
        const next = visible ? html({analysisScope:state.lastAnalysisScope, requirementEvidence:state.currentRequirementEvidence,
            relationSearchReport:state.currentRelationSearchReport, nodeAssessments:state.currentNodeAssessments || {}, scores:state.currentScores || {}, tree:state.taxonomyData},
            {compact:compactViewport?.matches === true}) : '';
        const openInventories = Array.from(host.querySelectorAll?.('[data-source-passages][open]') || []);
        if (host.__evidenceHtml === next) {
            openInventories.forEach(details => showPage(details, Number(details.dataset.page || 0)));
            return;
        }
        const opened = Array.from(host.querySelectorAll?.('details[open][data-evidence-node]') || []).map(node => node.dataset.evidenceNode);
        const listOpen = host.querySelector?.('.requirement-evidence-list')?.open;
        const overviewOpen = host.querySelector?.('[data-evidence-overview]')?.open;
        const overviewFocused = document.activeElement?.matches?.('[data-evidence-overview-summary]');
        if (typeof overviewOpen === 'boolean') host.__evidenceOverviewOpen = overviewOpen;
        host.innerHTML = next; host.__evidenceHtml = next;
        const overview = host.querySelector?.('[data-evidence-overview]');
        if (overview) overview.open = host.__evidenceOverviewOpen === true;
        if (overviewFocused) host.querySelector?.('[data-evidence-overview-summary]')?.focus?.({preventScroll:true});
        for (const details of host.querySelectorAll?.('[data-source-passages]') || []) {
            const previous = openInventories.find(old => old.dataset.sourceRevision === details.dataset.sourceRevision
                && old.dataset.inventory === details.dataset.inventory);
            if (previous) {
                details.open = true;
                showPage(details, Number(previous.dataset.page || 0));
            }
        }
        const list = host.querySelector?.('.requirement-evidence-list'); if (list) list.open = Boolean(listOpen);
        host.querySelectorAll?.('[data-evidence-node]').forEach(node => { node.open = opened.includes(node.dataset.evidenceNode); });
    }
    let scheduled = false;
    const compactViewport = window.matchMedia?.('(max-width: 480px) and (max-height: 320px)');
    function schedule() {
        if (scheduled) return;
        scheduled = true;
        queueMicrotask(() => { scheduled = false; refresh(); });
    }
    window.TaxonomyRequirementEvidence = {html, status, assessmentText, questions, hasAuthorQuestions, hasArchitectureQuestions, refresh:schedule};
    if (typeof document !== 'undefined' && document.addEventListener) {
        compactViewport?.addEventListener?.('change', schedule);
        document.addEventListener('toggle', event => {
            if (event.target?.open && event.target.matches?.('[data-source-passages]')) showPage(event.target, Number(event.target.dataset.page || 0));
        }, true);
        document.addEventListener('click', event => {
            const button = event.target?.closest?.('[data-passage-page],[data-show-passage]');
            if (!button) return;
            const details = button.dataset.showPassage == null ? button.closest('[data-source-passages]')
                : button.closest('[data-requirement-evidence]').querySelector('[data-source-passages]:not([data-inventory])');
            if (!details) return;
            const page = button.dataset.showPassage == null ? Number(button.dataset.passagePage)
                : Math.floor(Number(button.dataset.showPassage) / pageSize);
            details.dataset.page = String(page);
            details.open = true;
            showPage(details, page);
            details.querySelector('[data-passage-list]')?.focus?.({preventScroll:true});
            details.scrollIntoView?.({block:'nearest'});
        });
        ['taxonomy:view-rendered','taxonomy:analysis-progress','taxonomy:analysis-invalidated','taxonomy:analysis-evidence-imported',
            'taxonomy:analysis-draft-restored','taxonomy:analysis-draft-reset'].forEach(name => document.addEventListener(name, schedule));
        schedule();
    }
}());
