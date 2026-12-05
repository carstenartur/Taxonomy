package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.ArchitectureFragmentMatch.*;
import com.taxonomy.dto.CatalogueAnalysisPreview.Relationship;
import com.taxonomy.reformulation.Statement.SourceSpan;
import java.util.*;
import java.util.regex.Pattern;

/** Optional C3 review patterns for public administration workflows. All state is request-local. */
final class ArchitectureFragmentLibrary {
    private ArchitectureFragmentLibrary() {}
    private static final Set<String> WORKBOOKS = Set.of(
            "6b19743eff1487a76ea3e5b788d90831ba1705da31790cf58f2d69a979b14130",
            "000b695bcd09a2ec7aff889cf62b2f83929861a3f147eaa3c2b60e2bf77b7f9d");
    private static Pattern words(String expression) {
        return Pattern.compile("(?iu)\\b(?:" + expression + ")\\b");
    }
    private record Slot(String id, boolean required, Pattern expression) {}
    private record Definition(String id, List<Slot> slots, List<Binding> bindings) {}
    private static Slot required(String id, String expression) { return new Slot(id, true, words(expression)); }
    private static Slot optional(String id, String expression) { return new Slot(id, false, words(expression)); }
    private static final List<Definition> DEFINITIONS = List.of(
            new Definition("APPLICATION_DECISION", List.of(
                    required("application", "antrag|anträge|antrags|anfrage[n]?|application[s]?|request[s]?"),
                    required("review", "prüf(?:ung|en|t)|geprüft|sachprüfung|bewert(?:ung|et)|review(?:ed|s)?|assessment"),
                    required("decision", "entscheid(?:ung|et|en)|genehmig(?:ung|t)|bewillig(?:ung|t)|ablehn(?:ung|en)|abgelehnt|bestätig(?:ung|t)|abschluss (?:des |eines )?mietvertrag(?:s|es)?|mietvertrag (?:wurde |wird )?abgeschlossen|decision|approv(?:al|ed)|reject(?:ion|ed)")),
                    List.of(new Binding("CR-1065", "9a740413-5005-459b-9100-7e7cc08fa41d", "review"),
                            new Binding("UA-1584", "0ca1d6cd-c11e-4f74-8a71-f2a3bc46c867", "application"),
                            new Binding("BR-1117", "fe66526c-4392-4025-bf15-b51de3c04adc", "decision"))),
            new Definition("EVIDENCE_ASSIGNMENT", List.of(
                    required("evidence", "nachweis(?:e|en|es)?|beleg(?:e|en)?|bescheinigung(?:en)?|evidence|certificate[s]?"),
                    required("retrieval", "abruf(?:en)?|abgerufen|abruft|fordert?|anfordern|angefordert|retrieve[ds]?|retrieval|fetch(?:ed)?"),
                    required("assignment", "zuordn(?:en|ung)|zugeordnet|ordnet|verknüpf(?:t|en|ung)|link(?:ed|s)?|assign(?:ed|ment)?"),
                    required("case", "akte[n]?|fall(?:s)?|vorgang(?:s)?|antrag|case|file|application")),
                    List.of(new Binding("CR-1086", "6143f4be-fb3c-40ac-b38a-4926edc272f2", "retrieval"),
                            new Binding("CR-1198", "37e0f1d2-056a-4f48-a168-744d349ff274", "assignment"),
                            new Binding("BP-1535", "2312aea1-475e-49fd-85d7-7b0b9d71873e", "retrieval"))),
            new Definition("WAITLIST_OFFER", List.of(
                    required("release", "storniert|stornierung|freigabe|frei(?:gegeben|geworden)|cancell?ation|cancell?ed|released?"),
                    required("offer", "angebot(?:s|e)?|anbieten|angeboten|offer(?:ed|s)?"),
                    required("recipient", "vorgemerkte[nmrs]? (?:person|bewerber[in]*|verein)|wartende[nmrs]?(?: person)?|nachrückende[nmrs]?(?: person)?|person on (?:the )?wait(?:ing)?[ -]?list|waitlisted (?:person|applicant)"),
                    required("receipt", "erhält|erhalten|erhielt|zugestellt|zugesandt|unterbreitet|receive[sd]?|sent|offered"),
                    required("priority", "(?:erste[nmrs]?|nächste[nmrs]?|first|next)\\s+(?:(?:berechtigte[nmrs]?|eligible|qualified)\\s+)?(?:vorgemerkte[nmrs]?|wartende[nmrs]?|nachrückende[nmrs]?|person on (?:the )?wait(?:ing)?[ -]?list|waitlisted (?:person|applicant))"),
                    optional("acceptancePeriod", "annahmefrist|acceptance deadline|within [0-9]+ (?:hours|days)|innerhalb (?:von )?[0-9]+ (?:stunden|tagen)"),
                    optional("nonBinding", "(?:keine|keinen|ohne) (?:neue |verbindliche )(?:reservierung|buchung)|no binding (?:reservation|booking)"),
                    optional("openChannel", "(?:zustellweg|benachrichtigungsweg|delivery channel)[^.!?;]{0,50}?(?:offen|undecided|open)")),
                    List.of(new Binding("UA-1505", "d5f74ee0-2ee2-4e01-9f93-647a6983774d", "offer"),
                            new Binding("IP-1384", "453b6118-cb5d-41a4-b074-d263b1b2bbc8", "offer"))));

    private static final Pattern BEFORE_NEGATION = Pattern.compile(
            "(?iu)\\b(?:kein(?:e[nmrs]?)?|nicht|ohne|no|not|without|never)\\s+(?:[\\p{L}-]+\\s+){0,3}$");
    private static final Pattern AFTER_NEGATION = Pattern.compile(
            "(?iu)^\\s+(?:(?:ist|sind|wird|werden|darf|soll|erfolgt|findet|erfolgen|is|are|must|does|shall)\\s+)?(?:entfällt|widerrufen|zurückgezogen|gestrichen|ausgeschlossen|untersagt|nicht|not|withdrawn|revoked|forbidden|prohibited)\\b");

    private static final Pattern UNRESOLVED = Pattern.compile(
            "(?iu)\\b(?:noch offen|offen(?: ist)?,? ob|ungeklärt|zu klären|undecided|unclear whether|to be determined)\\b");

    /** Reserve bounded candidate slots for evidenced roles that local search missed, before expanding recorded relations. */
    static Ranking augment(String original, AnalysisModelBinding model, RetainedCataloguePreview.Selection selection,
            Ranking ranking, Set<String> roots, int perRoot) {
        if (!RetainedCataloguePreview.permitsArchitectureFragments(model)) return ranking;
        var retained = new LinkedHashMap<String, RootCatalogueSnapshot.Node>();
        var eligible = new HashSet<String>();
        for (var root : selection.snapshots()) {
            if (!roots.contains(root.rootCode())) continue;
            for (var node : root.nodes()) {
                retained.put(node.code(), node);
                if (selection.architectureCandidate(node.code())) eligible.add(node.code());
            }
        }
        var existing = new LinkedHashMap<String,Node>();
        ranking.nodes().forEach(n -> existing.put(n.code(), n));
        var additions = new LinkedHashMap<String,Node>();
        for (var match : match(original, model, selection.snapshots(), eligible, List.of())) {
            if (match.status() != Status.SUGGESTED) continue;
            for (var binding : match.candidates()) {
                String code = binding.code();
                Node found = existing.get(code);
                if (found == null || !found.architectureCandidate())
                    additions.putIfAbsent(code, project(retained.get(code), true));
            }
        }
        if (additions.isEmpty()) return ranking;
        var ordered = new ArrayList<>(additions.values());
        ranking.nodes().stream().filter(Node::architectureCandidate).forEach(ordered::add);
        var counts = new HashMap<String, Integer>();
        var selected = new LinkedHashMap<String, Node>();
        for (var node : Ranking.fairCandidates(ordered)) {
            if (counts.getOrDefault(node.taxonomyRoot(), 0) >= perRoot) continue;
            counts.merge(node.taxonomyRoot(), 1, Integer::sum);
            selected.put(node.code(), node);
        }
        var ancestors = new LinkedHashMap<String, Node>();
        // Scored navigational matches are independently visible in the ordinary preview.
        existing.values().stream().filter(n -> !n.architectureCandidate() && n.score() != null)
                .forEach(n -> ancestors.put(n.code(), n));
        var visible = new ArrayList<>(selected.values());
        visible.addAll(ancestors.values());
        for (var node : visible) {
            String parent = node.parentCode();
            while (parent != null && !selected.containsKey(parent)) {
                var source = retained.get(parent);
                if (source == null) break;
                ancestors.putIfAbsent(parent, existing.containsKey(parent) && !existing.get(parent).architectureCandidate()
                        ? existing.get(parent) : project(source, false));
                parent = source.parentCode();
            }
        }
        selected.keySet().forEach(ancestors::remove);
        var nodes = new ArrayList<>(ancestors.values());
        nodes.addAll(selected.values());
        return new Ranking(ranking.method(), List.copyOf(nodes), ranking.associations().stream()
                .filter(pair -> selected.containsKey(pair.sourceCode()) && selected.containsKey(pair.targetCode())).toList());
    }

    private static Node project(RootCatalogueSnapshot.Node node, boolean candidate) {
        return new Node(node.code(), node.parentCode(), node.taxonomyRoot(), node.nameEn(), node.nameDe(), null,
                node.analysisRole(), candidate, node.sortOrder(), candidate ? "ARCHITECTURE_FRAGMENT" : "ANCESTOR");
    }

    /** Detect role mentions first. Catalogue roles bind only to UUIDs in an admitted, unmodified C3 workbook. */
    static List<ArchitectureFragmentMatch> match(String original, AnalysisModelBinding model, List<RootCatalogueSnapshot> snapshots,
            Set<String> admitted, List<Relationship> recorded) {
        var nodes = new HashMap<String, RootCatalogueSnapshot.Node>();
        for (var root : snapshots) {
            var publication = root.catalogueProvenance().workbook();
            if (publication.use() != CatalogueSourceJournal.Use.APPLIED || !WORKBOOKS.contains(publication.sha256())
                    || (root.catalogueDefinition() != null && !CatalogueDefinition.standard().spec().equals(root.catalogueDefinition()))) continue;
            for (var node : root.nodes()) {
                if (admitted.contains(node.code()) && node.code().startsWith(root.rootCode() + "-")) nodes.put(node.code(), node);
            }
        }
        var catalogue = snapshots.isEmpty() || snapshots.getFirst().catalogueDefinition() == null
                ? CatalogueDefinition.standard() : snapshots.getFirst().catalogueDefinition().definition();
        return match(original, nodes, recorded, model, catalogue);
    }

    static List<ArchitectureFragmentMatch> match(String original, Map<String, RootCatalogueSnapshot.Node> nodes,
            List<Relationship> recorded, AnalysisModelBinding model, CatalogueDefinition catalogue) {
        var sentences = sentences(original);
        var result = new ArrayList<ArchitectureFragmentMatch>();
        for (var definition : DEFINITIONS) {
            List<Role> roles = roles(definition, sentences);
            if (roles.isEmpty()) continue;
            if (!RetainedCataloguePreview.permitsArchitectureFragments(model)) {
                result.add(new ArchitectureFragmentMatch(definition.id(), ArchitectureFragmentMatch.VERSION,
                        Status.PROFILE_SUPPRESSED, List.of(), List.of(), List.of()));
                continue;
            }
            var present = roles.stream().filter(r -> r.finding() == Finding.PRESENT).map(Role::id).toList();
            var bindings = definition.bindings().stream().filter(b -> present.contains(b.role()))
                    .filter(b -> nodes.containsKey(b.code()) && b.uuid().equalsIgnoreCase(nodes.get(b.code()).uuid())).toList();
            boolean excluded = roles.stream().anyMatch(r -> r.required() && r.finding() == Finding.NEGATED);
            boolean complete = roles.stream().allMatch(r -> !r.required() || r.finding() == Finding.PRESENT);
            Status status = excluded ? Status.EXCLUDED : complete && !bindings.isEmpty() ? Status.SUGGESTED : Status.INCOMPLETE;
            var codes = bindings.stream().map(Binding::code).toList();
            var edges = status != Status.SUGGESTED ? List.<Relationship>of() : recorded.stream()
                    .filter(e -> codes.contains(e.sourceCode()) && codes.contains(e.targetCode()))
                    .filter(e -> model == null || !model.excludedRelationTypes().contains(e.relationType()))
                    .filter(e -> catalogue.allows(nodes.get(e.sourceCode()).taxonomyRoot(), e.relationType(), nodes.get(e.targetCode()).taxonomyRoot()))
                    .distinct().toList();
            result.add(new ArchitectureFragmentMatch(definition.id(), ArchitectureFragmentMatch.VERSION, status, roles, bindings, edges));
        }
        return List.copyOf(result);
    }

    private static List<SourceSpan> sentences(String original) {
        var spans = new ArrayList<SourceSpan>();
        int start = 0;
        for (int i = 0; i < original.length(); i++) {
            int end;
            switch (original.charAt(i)) {
                case '.', '!', '?', ';' -> end = i + 1;
                case '\r', '\n' -> end = i;
                default -> { continue; }
            }
            if (i > start) addSentence(spans, original, start, end);
            start = i + 1;
        }
        if (start < original.length()) addSentence(spans, original, start, original.length());
        return spans;
    }

    private static void addSentence(List<SourceSpan> spans, String original, int start, int end) {
        String text = original.substring(start, end);
        if (!text.isBlank()) spans.add(new SourceSpan(start, end, text));
    }

    /** Prefer a single local sequence of duties. Never join a trigger and recipient from distant workflow branches. */
    private static List<Role> roles(Definition definition, List<SourceSpan> sentences) {
        List<Role> best = List.of();
        int bestScore = 1;
        for (int start = 0; start < sentences.size(); start++) {
            var roles = new ArrayList<Role>();
            int score = 0;
            int window = definition.id().equals("WAITLIST_OFFER") ? 1 : 3;
            for (Slot slot : definition.slots()) {
                Role role = new Role(slot.id(), slot.required(), Finding.MISSING, null);
                // A later explicit withdrawal in the surrounding source cancels an earlier positive lead.
                int count = window + 2;
                for (int i = start; i < Math.min(start + count, sentences.size()); i++) {
                    SourceSpan sentence = sentences.get(i);
                    var m = slot.expression().matcher(sentence.exactText());
                    if (!m.find()) continue;
                    boolean polarityApplies = slot.required() || slot.id().equals("acceptancePeriod");
                    boolean negated = polarityApplies && (BEFORE_NEGATION.matcher(sentence.exactText().substring(0, m.start())).find()
                            || AFTER_NEGATION.matcher(sentence.exactText().substring(m.end())).find());
                    if (slot.required() && i >= start + window && !negated) continue;
                    int left = Math.max(0, m.start() - 72), right = Math.min(sentence.exactText().length(), m.end() + 72);
                    boolean unresolved = polarityApplies && UNRESOLVED.matcher(sentence.exactText()).find();
                    role = new Role(slot.id(), slot.required(), negated ? Finding.NEGATED : unresolved ? Finding.UNRESOLVED : Finding.PRESENT,
                            new SourceSpan(sentence.start() + left, sentence.start() + right, sentence.exactText().substring(left, right)));
                    if (negated) break;
                }
                if (slot.required() && role.finding() != Finding.MISSING) score++;
                roles.add(role);
            }
            // The subject (application, evidence, or waitlisted recipient) distinguishes the families.
            String subject = definition.id().equals("WAITLIST_OFFER") ? "recipient" : definition.slots().getFirst().id();
            if (roles.stream().noneMatch(r -> r.id().equals(subject) && r.finding() != Finding.MISSING)) continue;
            if (score > bestScore || score == bestScore && !best.isEmpty()
                    && roles.stream().anyMatch(r -> r.required() && r.finding() == Finding.NEGATED)) {
                best = roles;
                bestScore = score;
            }
        }
        return best;
    }
}
