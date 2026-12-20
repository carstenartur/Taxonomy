package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.service.CatalogueOverlayService.NodeMetadata;
import com.taxonomy.catalog.service.CatalogueOverlayService.OverlayMetadata;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CataloguePreviewIndexTest {
    private static final CatalogueSourceIdentity SOURCE = new CatalogueSourceIdentity("repo", "desk", "main", "v1");
    private static final NodeMetadata META = new NodeMetadata("CATEGORY", List.of(), 1, false, null);

    @Test
    void independentlyRanksMatchingNodesAndUsesPathOnlyNodesForNavigation() {
        var result = index().query("permit", Set.of());
        assertThat(result.matches()).extracting(CataloguePreviewIndex.Match::code)
                .containsExactly("BP.review", "IP.form");
        assertThat(result.matches()).extracting(CataloguePreviewIndex.Match::score).containsOnly(100.0);
        assertThat(result.ancestors()).extracting(CataloguePreviewIndex.Match::code)
                .containsExactly("BP", "IP", "BP.office");
        assertThat(result.ancestors()).extracting(CataloguePreviewIndex.Match::score).containsOnly(0.0);
        assertThat(result.associations()).containsExactly(
                new CataloguePreviewIndex.Association("BP.review", "IP.form", List.of("permit")));
    }

    @Test
    void sourceReviewUsesOnlyTheOfferedCataloguesOwnCompleteTitlesWithinOneAffirmativeClause() {
        var index = index();
        var offered = List.of("IP.form", "BP.office", "BP.review", "missing");
        assertThat(index.sourceReviewCandidates("The front desk shall review permit forms.", offered))
                .containsExactly("IP.form", "BP.review");
        assertThat(index.sourceReviewCandidates("Die Behörde muss den Antrag prüfen.", offered))
                .containsExactly("BP.review");
        assertThat(index.sourceReviewCandidates("Review the permit.", List.of("IP.form"))).isEmpty();
        for (String passage : List.of("We value public transparency.", "The permit is issued.",
                "A review is required. The permit is valid.", "The clerk must not review the permit.",
                "Die Behörde könnte den Antrag prüfen.", "Antrag prüfen?", " ")) {
            assertThat(index.sourceReviewCandidates(passage, offered)).as(passage).isEmpty();
        }
    }

    @Test
    void sourceReviewDoesNotBorrowCuesFromAnotherCatalogueWithTheSameCode() {
        var rows = List.of(node("CR", null, "CR", 0, "Services", "Dienste", null),
                node("CR-1007", "CR", "CR", 1, "Room reservations", "Raumbuchungen", "Needs access control"));
        var custom = new CataloguePreviewIndex(List.of(root("CR", rows)));
        var offered = List.of("CR-1007");
        assertThat(custom.sourceReviewCandidates("Room reservations are required.", offered)).containsExactly("CR-1007");
        assertThat(custom.sourceReviewCandidates("Access control is required.", offered)).isEmpty();
        assertThat(custom.sourceReviewCandidates("Zugriffskontrolle ist erforderlich.", offered)).isEmpty();
    }

    @Test
    void anUnseenGermanCompoundRequiresBothCompletePartsInTheSameCatalogueNode() {
        var nodes = List.of(node("UA", null, "UA", 0, "Catalogue", "Katalog", null),
                node("UA.translation", "UA", "UA", 1, "Translator", "Text und Übersetzung", null),
                node("UA.text", "UA", "UA", 1, "Editor", "Text bearbeiten", null),
                node("UA.interpreter", "UA", "UA", 1, "Interpreter", "Mündliche Übersetzung", null),
                node("UA.calendar", "UA", "UA", 1, "Scheduling", "Kalender für Veranstaltungen", null),
                node("UA.list", "UA", "UA", 1, "List", "Wortliste", null));
        var index = new CataloguePreviewIndex(List.of(root("UA", nodes)));
        var hit = index.query("Das Stadtarchiv benötigt eine Textübersetzung.", Set.of("UA"));
        var offered = nodes.stream().map(RootCatalogueSnapshot.Node::code).toList();
        assertThat(index.sourceReviewCandidates("Eine Textübersetzung ist erforderlich.", offered))
                .containsExactly("UA.translation");
        assertThat(index.sourceReviewCandidates("Das Archiv benötigt keinen Veranstaltungskalender.", offered)).isEmpty();
        assertThat(hit.matches()).extracting(CataloguePreviewIndex.Match::code).containsExactly("UA.translation");
        assertThat(index.query("Veranstaltungskalender", Set.of("UA")).matches())
                .extracting(CataloguePreviewIndex.Match::code).containsExactly("UA.calendar");
        for (var unrelated : List.of("Textwortliste", "Bergwerksübersetzung", "Textübersetzungskartoffel"))
            assertThat(index.query(unrelated, Set.of("UA")).matches()).as(unrelated).isEmpty();
        assertThat(hit.associations()).isEmpty();
        assertThat(index.query("Textübersetzung", Set.of("UA")).matches().getFirst().score())
                .isLessThan(index.query("Übersetzung", Set.of("UA")).matches().getFirst().score());

        var literal = new ArrayList<>(nodes);
        literal.add(node("UA.exact", "UA", "UA", 1, "Translation job", "Textübersetzung", null));
        var exactIndex = new CataloguePreviewIndex(List.of(root("UA", literal)));
        assertThat(exactIndex.query("Textübersetzung", Set.of("UA")).matches())
                .extracting(CataloguePreviewIndex.Match::code).containsExactly("UA.exact");
    }

    @Test
    void livePassagesCanReorderGroundedRowsWithoutPromotingAnIncidentalWord() {
        var rows = List.of(node("IP", null, "IP", 0, "Messages", "Meldungen", null),
                node("IP.sea", "IP", "IP", 1, "Submarine report requests", "Anfragen zu U-Boot-Meldungen", null),
                node("IP.request", "IP", "IP", 1, "Space booking", "Raumanfrage", null),
                node("IP.review", "IP", "IP", 1, "Review flight equipment", "Prüfung von Fluggeräten", null));
        var index = new CataloguePreviewIndex(List.of(root("IP", rows)));
        var roots = Set.of("IP");
        String municipal = "Raumanfrage in der Stadtteilkultureinrichtung. Es handelt sich um eine Anfrage. "
                + "Erst nach der Prüfung und Abschluss des Mietvertrages ist die Raumanmietung verbindlich.";
        var live = index.liveQuery(municipal);
        var result = live.whole(roots, 1, java.util.Optional.empty());
        assertThat(result.matches()).extracting(CataloguePreviewIndex.Match::code).containsExactly("IP.request");
        assertThat(result.ancestors()).extracting(CataloguePreviewIndex.Match::code).containsExactly("IP");
        assertThat(result.associations()).isEmpty();
        assertThat(live.passage("Es handelt sich um eine Anfrage.", roots, 12).matches()).isEmpty();
        // Detailed retrieval stays broad and an explicit short search can still find this subject.
        assertThat(index.query("Anfrage", roots).matches()).extracting(CataloguePreviewIndex.Match::code)
                .contains("IP.sea");
        assertThat(index.liveQuery("Anfragen zu U-Boot-Meldungen").whole(roots, 1, java.util.Optional.empty()).matches())
                .extracting(CataloguePreviewIndex.Match::code).containsExactly("IP.sea");
    }

    @Test
    void componentEligibilityUsesChildrenOutsideTheMatches() {
        var index = index();
        var wrapper = index.query("Front desk", Set.of("BP")).matches();
        assertThat(wrapper).extracting(CataloguePreviewIndex.Match::architectureCandidate).containsExactly(false);
        assertThat(index.query("tasks", Set.of("BP")).matches())
                .extracting(CataloguePreviewIndex.Match::architectureCandidate).containsExactly(false);
        assertThat(index.query("permit", Set.of()).matches())
                .extracting(CataloguePreviewIndex.Match::architectureCandidate).containsExactly(true, true);
    }

    @Test
    void doesNotPropagateScoresToRelatedNodesOnChangedTextOrAcrossRootFilters() {
        var index = index();
        var english = index.query("transparency", Set.of());
        assertThat(english.matches()).extracting(CataloguePreviewIndex.Match::code).containsExactly("IP.form");
        assertThat(english.matches().getFirst().score()).isEqualTo(65.0);
        assertThat(english.associations()).isEmpty();
        // The two independently scored titles share "permit", but this wording refers to other topics.
        var unrelated = index.query("review forms", Set.of());
        assertThat(unrelated.matches()).extracting(CataloguePreviewIndex.Match::code)
                .containsExactlyInAnyOrder("BP.review", "IP.form");
        assertThat(unrelated.associations()).isEmpty();
        var german = index.query("Anträge", Set.of());
        assertThat(german.associations()).containsExactly(
                new CataloguePreviewIndex.Association("BP.review", "IP.form", List.of("antrag")));
        var scoped = index.query("Anträge", Set.of("BP"));
        assertThat(scoped.matches()).extracting(CataloguePreviewIndex.Match::code).containsExactly("BP.review");
        assertThat(scoped.ancestors()).extracting(CataloguePreviewIndex.Match::root).containsOnly("BP");
        assertThat(scoped.associations()).isEmpty();
        assertThat(index.query("quuxxyz", Set.of()).matches()).isEmpty();
        assertThat(index.query("  ", Set.of())).isEqualTo(new CataloguePreviewIndex.Result(List.of(), List.of(), List.of()));
        assertThatThrownBy(() -> index.query("permit", Set.of("UNKNOWN"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void boundsTiesPerRootAndDoesNotPrecomputeGenericHeadingLinks() {
        var bp = new ArrayList<RootCatalogueSnapshot.Node>();
        bp.add(node("BP", null, "BP", 0, "Tasks", null, null));
        for (int i = 0; i < 17; i++) bp.add(node("BP." + i, "BP", "BP", 1, "Permit", null, null));
        var ip = root("IP", List.of(node("IP", null, "IP", 0, "Permits", null, null)));
        var result = new CataloguePreviewIndex(List.of(root("BP", bp), ip)).query("permit", Set.of());
        assertThat(result.matches()).hasSize(13);
        assertThat(result.matches()).extracting(CataloguePreviewIndex.Match::code).isSorted();
        assertThat(result.associations()).isEmpty();
    }

    @Test
    void doesNotConflateEmergencyWithEmergentOrUseSurfaceTermsFromAnotherEndpoint() {
        var bp = root("BP", List.of(node("BP", null, "BP", 0, "Emergency planning", null, null)));
        var ip = root("IP", List.of(node("IP", null, "IP", 0, "Emergent plans", null, null)));
        var ci = root("CI", List.of(node("CI", null, "CI", 0, "Coordinate emergencies", null, null)));
        var result = new CataloguePreviewIndex(List.of(bp, ip, ci)).query("emergency", Set.of());
        assertThat(result.matches()).extracting(CataloguePreviewIndex.Match::code).containsExactly("BP", "CI");
        assertThat(result.associations()).containsExactly(new CataloguePreviewIndex.Association("BP", "CI", List.of("emergency")));
    }

    @Test
    void rejectsDuplicateRootsAndMixedPublicationIdentities() {
        var bp = root("BP", List.of(node("BP", null, "BP", 0, "Tasks", null, null)));
        assertThatThrownBy(() -> new CataloguePreviewIndex(List.of(bp, bp))).isInstanceOf(IllegalArgumentException.class);
        var foreign = new RootCatalogueSnapshot(2, new CatalogueSourceIdentity("other", "desk", "main", "v1"),
                "IP", List.of(node("IP", null, "IP", 0, "Forms", null, null)), bp.overlayMetadata(), bp.catalogueProvenance());
        assertThatThrownBy(() -> new CataloguePreviewIndex(List.of(bp, foreign))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void candidateBudgetIsAppliedAfterExcludingNavigationAndOtherRoots() {
        var result = index().query("Front desk permit forms", Set.of("BP"), 1, true);
        assertThat(result.matches()).extracting(CataloguePreviewIndex.Match::code).containsExactly("BP.review");
        assertThat(result.matches()).extracting(CataloguePreviewIndex.Match::architectureCandidate).containsOnly(true);
        assertThat(result.ancestors()).extracting(CataloguePreviewIndex.Match::code).containsExactly("BP", "BP.office");
        assertThatThrownBy(() -> index().query("permit", Set.of(), 0, true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> index().query("permit", Set.of(), 257, true)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void fusesEvidenceBeforeEitherChannelsPerRootTruncation() {
        var nodes = new ArrayList<RootCatalogueSnapshot.Node>();
        nodes.add(node("BP", null, "BP", 0, "Tasks", null, null));
        for (int i = 0; i < 20; i++)
            nodes.add(node("BP.a" + i, "BP", "BP", 1, "Permit", null, null));
        nodes.add(node("BP.zz", "BP", "BP", 1, "Permit", null, null));
        var index = new CataloguePreviewIndex(List.of(root("BP", nodes)));
        var result = index.hybrid("permit", Set.of("BP"), Map.of("BP.zz", 100.0), 1, true);
        assertThat(result.matches()).extracting(CataloguePreviewIndex.Match::code).containsExactly("BP.zz");
        assertThat(result.ancestors()).extracting(CataloguePreviewIndex.Match::code).containsExactly("BP");
    }

    @Test
    void semanticAdmissionRequiresEvidenceBeforeRanksCanFillAQuota() {
        var items = new ArrayList<RootCatalogueSnapshot.Node>();
        items.add(node("BP", null, "BP", 0, "Work", null, null));
        var scores = new java.util.HashMap<String, Double>();
        for (int i = 0; i < 80; i++) {
            var code = "BP." + i;
            items.add(node(code, "BP", "BP", 1, i == 0 ? "Permit" : "Task " + i, null, null));
            scores.put(code, 42d + i % 4);
        }
        var index = new CataloguePreviewIndex(List.of(root("BP", items)));
        // A flat field of middling positives must not produce twelve arbitrary winners.
        var roots = Set.of("BP");
        assertThat(index.hybrid("Approval", roots, scores, 12, true).matches()).isEmpty();
        assertThat(index.liveQuery("Approval").whole(roots, 12, java.util.Optional.of(scores)).matches()).isEmpty();
        // One semantic outlier still works without lexical overlap. Foreign scores do not raise its floor.
        scores.put("BP.0", 73d);
        scores.put("IP.foreign", 100d);
        assertThat(index.liveQuery("Approval").whole(roots, 12, java.util.Optional.of(scores)).matches())
                .extracting(CataloguePreviewIndex.Match::code).containsExactly("BP.0");
        var weak = Map.of("BP.0", 3d, "BP.3", 15d);
        assertThat(index.hybrid("Approval", roots, weak, 12, true).matches()).isEmpty();
        // A weak semantic signal cannot erase or double the score of a direct lexical match.
        assertThat(index.hybrid("Permit", roots, weak, 12, true).matches())
                .extracting(CataloguePreviewIndex.Match::score).containsExactly(50.0);
    }

    @Test
    void ignoresInvalidSemanticScoresAndCannotReintroduceExcludedRoots() {
        var result = index().hybrid("unmatched", Set.of("BP"),
                Map.of("BP.review", 45.0, "IP.form", 100.0, "foreign", 100.0, "BP", Double.NaN,
                        "BP.office", Double.POSITIVE_INFINITY), 12, true);
        assertThat(result.matches()).extracting(CataloguePreviewIndex.Match::code).containsExactly("BP.review");
        assertThat(result.associations()).isEmpty();
        assertThatThrownBy(() -> index().hybrid("permit", Set.of("UNKNOWN"), Map.of(), 12, true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void livePreviewResolvesOnlyWholeCatalogueCodesWithoutSemanticDriftOrScopeBypass() {
        var index = new CataloguePreviewIndex(List.of(
                root("UA", List.of(node("UA", null, "UA", 0, "Applications", "Anwendungen", null),
                        node("UA-1605", "UA", "UA", 1, "Room reservations", "Raumbuchungen", null))),
                root("IP", List.of(node("IP", null, "IP", 0, "Documents", "Dokumente", null),
                        node("IP-7", "IP", "IP", 1, "Permit forms", "Antragsformulare", null)))));
        var distractor = java.util.Optional.of(Map.of("IP-7", 98d));
        for (String code : List.of("UA-1605", "  ua-1605 ", "Ua-1605")) {
            var live = index.liveQuery(code);
            var result = live.whole(Set.of(), 12, java.util.Optional.empty());
            assertThat(result.matches()).extracting(CataloguePreviewIndex.Match::code).containsExactly("UA-1605");
            assertThat(result.ancestors()).extracting(CataloguePreviewIndex.Match::code).containsExactly("UA");
            assertThat(live.whole(Set.of(), 12, distractor)).isEqualTo(result);
            assertThat(live.whole(Set.of("IP"), 12, distractor).matches()).isEmpty();
        }
        assertThat(index.liveQuery("UA").whole(Set.of(), 12, distractor).matches()).isEmpty();
        for (String text : List.of("UA-160", "UA-1606", "No UA-1605.")) {
            assertThat(index.liveQuery(text).whole(Set.of(), 12, java.util.Optional.empty()).matches()).isEmpty();
        }
        assertThat(index.liveQuery("Permit forms without UA-1605").whole(Set.of(), 12, java.util.Optional.empty()).matches())
                .extracting(CataloguePreviewIndex.Match::code).containsExactly("IP-7");
        assertThat(index.sourceReviewCandidates("UA-1605", List.of("UA-1605"))).isEmpty();
    }

    @Test
    void emptyLongPreviewRecoversOnlyAnAffirmedRareTitleThatLeadsSemanticRetrieval() {
        var items = new ArrayList<RootCatalogueSnapshot.Node>();
        items.add(node("UA", null, "UA", 0, "Applications", "Anwendungen", null));
        items.add(node("UA.clock", "UA", "UA", 1, "Time tracking", "Anwendungen für Arbeitszeiterfassung", null));
        var scores = new java.util.HashMap<String, Double>();
        scores.put("UA.clock", 58.0);
        for (int i = 0; i < 80; i++) {
            var code = "UA." + i;
            items.add(node(code, "UA", "UA", 1, "Task " + i, "Vorgang " + i, null));
            scores.put(code, i % 2 == 0 ? 20d : 40d);
        }
        var index = new CataloguePreviewIndex(List.of(root("UA", items)));
        var roots = Set.of("UA");
        String detail = " Beschäftigte aller Standorte erfassen Beginn, Ende und Pausen im Browser. "
                + "Jede Änderung verlangt eine erneute Freigabe durch die zuständige Führungskraft.";
        String original = "Wir benötigen eine unternehmensweite Arbeitszeiterfassung." + detail;
        var live = index.liveQuery(original);
        assertThat(live.whole(roots, 12, java.util.Optional.empty()).matches()).isEmpty();
        assertThat(live.whole(roots, 12, java.util.Optional.of(scores)).matches())
                .extracting(CataloguePreviewIndex.Match::code).containsExactly("UA.clock");
        for (String phrase : List.of("Keine Arbeitszeiterfassung.", "Arbeitszeiterfassung?", "Ein Browser genügt.")) {
            assertThat(index.liveQuery(phrase + detail).whole(roots, 12, java.util.Optional.of(scores)).matches())
                    .as(phrase).isEmpty();
        }
        scores.put("UA.1", 58.0);
        assertThat(live.whole(roots, 12, java.util.Optional.of(scores)).matches()).isEmpty();
        scores.put("UA.clock", 39.0);
        assertThat(live.whole(roots, 12, java.util.Optional.of(scores)).matches()).isEmpty();
    }

    private static CataloguePreviewIndex index() {
        return new CataloguePreviewIndex(List.of(
                root("BP", List.of(node("BP", null, "BP", 0, "Tasks", "Aufgaben", null),
                        node("BP.office", "BP", "BP", 1, "Front desk", "Büro", null),
                        node("BP.review", "BP.office", "BP", 2, "Review permit", "Antrag prüfen", null))),
                root("IP", List.of(node("IP", null, "IP", 0, "Documents", "Dokumente", null),
                        node("IP.form", "IP", "IP", 1, "Permit forms", "Antrag erfassen", "Public transparency")))));
    }

    private static RootCatalogueSnapshot root(String code, List<RootCatalogueSnapshot.Node> nodes) {
        return new RootCatalogueSnapshot(RootCatalogueSnapshot.SCHEMA_VERSION, SOURCE, code, nodes,
                new OverlayMetadata(false, "preview", "test", "v1", null, 0), CatalogueSnapshotServiceTest.provenance(null));
    }

    private static RootCatalogueSnapshot.Node node(String code, String parent, String root, int level, String en,
                                                  String de, String description) {
        var node = new TaxonomyNode();
        node.setCode(code); node.setTaxonomyRoot(root); node.setLevel(level); node.setParentCode(parent);
        node.setNameEn(en); node.setNameDe(de); node.setDescriptionEn(description);
        return RootCatalogueSnapshot.Node.capture(node, META, false);
    }
}
