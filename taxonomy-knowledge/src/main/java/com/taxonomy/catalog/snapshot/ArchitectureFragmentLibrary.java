package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.snapshot.ArchitectureFragmentCatalogue.Definition;
import com.taxonomy.catalog.snapshot.ArchitectureFragmentCatalogue.Slot;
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

/** Optional source-bound C3 architecture review patterns. All state is request-local. */
final class ArchitectureFragmentLibrary {
    private ArchitectureFragmentLibrary() {}
    private static final ArchitectureFragmentCatalogue CATALOGUE = ArchitectureFragmentCatalogue.load();
    record Lead(ArchitectureFragmentCatalogue.Definition definition, List<Role> roles) {}

    private static final Pattern BEFORE_NEGATION = Pattern.compile(
            "(?iuU)\\b(?:kein(?:e[nmrs]?)?|nicht|ohne|no|not|without|never|cannot|can't|can’t)\\s+(?:[\\p{L}-]+\\s+){0,3}$");
    private static final Pattern AFTER_NEGATION = Pattern.compile(
            "(?iuU)^\\s+(?:(?:ist|sind|wird|werden|bleibt|darf|soll|erfolgt|findet|erfolgen|is|are|must|does|shall)\\s+)?(?:entfällt|widerrufen|zurückgezogen|gestrichen|ausgeschlossen|untersagt|nicht|not|withdrawn|revoked|forbidden|prohibited|excluded|out of scope)\\b");

    // A prohibition on what a job or result may do does not exclude the entity itself.
    private static final Pattern ENTITY_BEFORE_NEGATION = Pattern.compile(
            "(?iuU)\\b(?:kein(?:e[nmrs]?)?|no|without|ohne)\\s+"
                    + "(?:(?:an?|the|einen?|den|accepted|new|confirmed|angenommen[enmr]*|neu[enmr]*|bestätigt[enmr]*)\\s+){0,2}$");
    private static final Pattern ENTITY_AFTER_NEGATION = Pattern.compile(
            "(?iuU)^\\s+(?:(?:is|are|must|shall|ist|sind|wird|werden|darf|dürfen|soll|sollen)\\s+)?"
                    + "(?:absent|prohibited|forbidden|excluded|withdrawn|entfällt|widerrufen|gestrichen|ausgeschlossen|untersagt|"
                    + "not (?:be )?(?:accepted|created|submitted|processed|permitted|supported|used|required|needed|available|in scope)|"
                    + "nicht (?:angenommen|angelegt|erstellt|verarbeitet|zugelassen|vorgesehen|erforderlich|verfügbar))\\b");

    private static final Pattern UNRESOLVED = Pattern.compile(
            "(?iuU)\\b(?:noch offen|offen(?: ist)?,? ob|ungeklärt|zu klären|undecided|unclear whether|to be determined)\\b"
                    + "|^\\s*(?:soll(?:en)?|kann|können|darf|dürfen|wird|werden|ist|sind|should|shall|can|may|will|is|are)\\b[^?]*\\?$");

    private static final Pattern SERVICE_REQUIRED = Pattern.compile(
            "(?iuU)\\b(?:muss|müssen|soll(?:en)?|benötig(?:t|en)|erforderlich|notwendig|erfordert|verpflichtend|"
                    + "must|shall|require[sd]?|needs?|needed|mandatory|necessary)\\b");
    // In a list, a single qualification may govern several services beyond the local negation window.
    private static final Pattern QUALIFIED_SERVICE = Pattern.compile(
            "(?iuU)\\?|\\b(?:kein(?:e[nmrs]?)?|nicht|ohne|entfällt|entfallen|ausgeschlossen|zurückgezogen|"
                    + "vermeiden|verzichten|ausgefallen|unverfügbar|ob|falls|eventuell|optional|offen|außer|ausgenommen|"
                    + "ausser|mit\\s+ausnahme|bis\\s+auf|es\\s+sei\\s+denn|"
                    + "no|not|never|without|cannot|excluded|withdrawn|avoid|unavailable|except|unless|if|whether|maybe|may)\\b");
    private static final Pattern ACTION_SUBJECT = Pattern.compile(
            "(?iuU)\\b(?:berechtigte[nrms]?|authori[sz]ed|teamchat|chat|gemeinsame[nrms]?|shared)\\b");
    private static final Pattern MESSAGE_EXCHANGE = Pattern.compile(
            "(?iuU)\\b(?:(?:chat|sofort|kurz)?nachrichten\\s+austauschen|exchange\\s+(?:new\\s+)?(?:(?:chat|instant)\\s+)?messages)\\b");
    private static final Pattern DOCUMENT_CHANGE = Pattern.compile(
            "(?iuU)\\b\\p{L}*(?:dokument(?:e|en)?|documents?)\\b.{0,110}\\b(?:speichern|bearbeiten|save|edit)\\b");
    private static final Pattern UNRELATED_CHANNEL = Pattern.compile(
            "(?iuU)\\b(?:sms|e-?mail|postfach|mailbox|fax|oder|or|unberechtigte[nrms]?|unauthori[sz]ed)\\b");
    private static final Pattern WITHOUT = Pattern.compile("(?iuU)\\b(?:ohne|without)\\b");
    private static final Pattern LOCAL_SUBJECT = Pattern.compile(
            "(?iuU)^\\s*(?:dafür|hierfür|dazu|benötigt|erforderlich|das system|die anwendung|der dienst|"
                    + "it|this|we|the (?:system|application|service)|required)\\b");
    private static final Pattern ARTICLE = Pattern.compile("(?iuU)^\\s*(?:(?:der|die|das|ein|eine|an?|the)\\s+)?");
    private static final Pattern SYSTEM_SCOPE = Pattern.compile(
            "(?iuU)\\b(?:systemweit|system[- ]wide|für (?:jede anwendung|jeden dienst|alle (?:anwendungen|dienste)|"
                    + "(?:jede|alle) (?:(?:aus)?gewählte[n]? |unterstützte[n]? )?(?:nutzer|benutzer)?funktion(?:en)?)|"
                    + "for (?:each|every|all) (?:applications?|services?|(?:(?:selected|chosen|supported) )?(?:user )?functions?))\\b");
    // Shared roles have no local evidence. Only inherit a service list when the entire clause is
    // accounted for, so a restriction on either side of the scope cannot silently disappear.
    private static final List<Pattern> SERVICE_NAMES = CATALOGUE.definitions().stream()
            .flatMap(definition -> definition.services().stream()).map(Slot::expression).distinct().toList();
    private static final Pattern DECLARATION_WORDS = Pattern.compile(
            "(?iuU)[\\s,.:;!]+|\\b(?:der|die|das|und|sowie|ist|sind|sein|werden|verfügbar|bereitgestellt|"
                    + "system|vorschlag|notwendige[n]?|erforderliche[n]?|anwendungen|identitätsdienste|"
                    + "als|prüfbare[n]?|abhängigkeiten|ausweisen|nachweisen|"
                    + "the|and|is|are|be|available|provided|proposal|applications|identity services|"
                    + "as|verifiable|testable|dependencies|list|identify|document)\\b");

    /** Reserve bounded slots for evidenced roles before expanding recorded relations. */
    static Ranking augment(List<ArchitectureFragmentMatch> matches, RetainedCataloguePreview.Selection selection,
            Ranking ranking, Set<String> roots, int perRoot) {
        if (matches.isEmpty()) return ranking;
        var existing = new LinkedHashMap<String,Node>();
        ranking.nodes().forEach(n -> existing.put(n.code(), n));
        var bound = new LinkedHashMap<String,Node>();
        var explicit = new LinkedHashMap<String,Node>();
        var preferred = new LinkedHashMap<String,Node>();
        for (var match : matches) {
            if (match.status() != Status.SUGGESTED) continue;
            var workflowRoles = match.roles().stream().filter(r -> r.reviewRole() != null)
                    .flatMap(r -> java.util.stream.Stream.of(r.id(), r.reviewRole())).collect(java.util.stream.Collectors.toSet());
            for (var binding : match.candidates()) {
                String code = binding.code();
                var target = selection.node(code);
                if (!roots.contains(target.taxonomyRoot()) || !selection.architectureCandidate(code)) continue;
                Node found = existing.get(code);
                // A newly added peer must not evict an already-ranked binding at the per-root limit.
                // Keep direct matches and their original scores intact.
                var destination = workflowRoles.contains(binding.role()) ? explicit
                        : match.localImplementation() != null ? preferred : bound;
                destination.putIfAbsent(code, found != null && found.architectureCandidate() ? found : project(target, true));
            }
        }
        if (bound.isEmpty() && explicit.isEmpty() && preferred.isEmpty()) return ranking;
        var ordered = new ArrayList<>(explicit.values());
        ordered.addAll(preferred.values());
        ordered.addAll(bound.values());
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
                var source = selection.node(parent);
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
    static List<Lead> recognize(String original) {
        var sentences = sentences(original);
        var leads = new ArrayList<Lead>();
        for (var definition : CATALOGUE.definitions()) {
            List<Role> roles = roles(definition, sentences);
            if (!roles.isEmpty()) leads.add(new Lead(definition, roles));
        }
        return List.copyOf(leads);
    }

    static Map<String, RootCatalogueSnapshot.Node> pinnedNodes(List<RootCatalogueSnapshot> snapshots) {
        var nodes = new HashMap<String, RootCatalogueSnapshot.Node>();
        for (var root : snapshots) {
            var publication = root.catalogueProvenance().workbook();
            if (publication.use() != CatalogueSourceJournal.Use.APPLIED || !CATALOGUE.workbooks().contains(publication.sha256())
                    || (root.catalogueDefinition() != null && !CatalogueDefinition.standard().spec().equals(root.catalogueDefinition()))) continue;
            for (var node : root.nodes()) {
                if (CATALOGUE.bindingCodes().contains(node.code()) && root.rootCode().equals(node.taxonomyRoot())
                        && node.code().startsWith(root.rootCode() + "-")) nodes.put(node.code(), node);
            }
        }
        return Map.copyOf(nodes);
    }

    static List<ArchitectureFragmentMatch> bind(List<Lead> leads, Map<String, RootCatalogueSnapshot.Node> nodes,
            Set<String> admitted, List<Relationship> recorded, AnalysisModelBinding model, CatalogueDefinition catalogue) {
        var result = new ArrayList<ArchitectureFragmentMatch>();
        for (var lead : leads) {
            var definition = lead.definition();
            var roles = lead.roles();
            if (!RetainedCataloguePreview.permitsArchitectureFragments(model)) {
                result.add(new ArchitectureFragmentMatch(definition.id(), ArchitectureFragmentMatch.VERSION,
                        Status.PROFILE_SUPPRESSED, List.of(), List.of(), List.of()));
                continue;
            }
            var present = roles.stream().filter(r -> r.finding() == Finding.PRESENT).map(Role::id).toList();
            var bindings = definition.bindings().stream().filter(b -> present.contains(b.role()) && admitted.contains(b.code()))
                    .filter(b -> nodes.containsKey(b.code()) && b.uuid().equalsIgnoreCase(nodes.get(b.code()).uuid()))
                    .map(b -> new Binding(b.code(), b.uuid(), b.role(), nodes.get(b.code()).state())).toList();
            // An optional service alone cannot make a fragment eligible when the base bindings were filtered out.
            if (!definition.services().isEmpty() && bindings.stream().noneMatch(binding ->
                    definition.slots().stream().anyMatch(slot -> slot.id().equals(binding.role())))) bindings = List.of();
            boolean excluded = roles.stream().anyMatch(r -> r.required() && r.finding() == Finding.NEGATED);
            boolean complete = roles.stream().allMatch(r -> !r.required() || r.finding() == Finding.PRESENT);
            Status status = excluded ? Status.EXCLUDED : complete && !bindings.isEmpty() ? Status.SUGGESTED : Status.INCOMPLETE;
            var codes = bindings.stream().map(Binding::code).toList();
            var edges = status != Status.SUGGESTED ? List.<Relationship>of() : recorded.stream()
                    .filter(e -> codes.contains(e.sourceCode()) && codes.contains(e.targetCode()))
                    .filter(e -> model == null || !model.excludedRelationTypes().contains(e.relationType()))
                    .filter(e -> catalogue.allows(nodes.get(e.sourceCode()).taxonomyRoot(), e.relationType(), nodes.get(e.targetCode()).taxonomyRoot()))
                    .distinct().toList();
            boolean includeGuidance = !bindings.isEmpty() && status != Status.EXCLUDED;
            result.add(new ArchitectureFragmentMatch(definition.id(), ArchitectureFragmentMatch.VERSION, status, roles, bindings, edges,
                    includeGuidance ? definition.references() : List.of(), includeGuidance ? definition.checks() : List.of(),
                    includeGuidance ? questions(definition, present) : List.of(),
                    model != null && status == Status.SUGGESTED ? model.fragmentPreferences().get(definition.id()) : null));
        }
        // Stable within each group. This ordering also feeds the bounded candidate-review pass.
        if (model != null && !model.fragmentPreferences().isEmpty())
            result.sort(Comparator.comparing(match -> match.localImplementation() == null));
        return List.copyOf(result);
    }

    private static List<LocalizedText> questions(Definition definition, List<String> present) {
        if (definition.serviceQuestions().isEmpty()) return definition.questions();
        var result = new ArrayList<>(definition.questions());
        for (String id : present) {
            var question = definition.serviceQuestions().get(id);
            if (question != null) result.add(question);
        }
        return result;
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

    /** Evaluate each slot once per sentence, then select a local sequence without combining distant branches. */
    private static List<Role> roles(Definition definition, List<SourceSpan> sentences) {
        // Most requirements contain no anchor for most families. Skip their remaining slots.
        var anchors = observations(definition.anchor(), sentences);
        if (Arrays.stream(anchors).allMatch(Objects::isNull)) return List.of();
        var findings = new LinkedHashMap<Slot, Role[]>();
        for (var slot : definition.slots()) {
            findings.put(slot, slot.equals(definition.anchor()) ? anchors : observations(slot, sentences));
        }
        int window = definition.sentenceWindow();
        List<Role> best = List.of();
        int bestScore = 1;
        int bestSteps = 0;
        int bestStart = 0;
        for (int start = 0; start < sentences.size(); start++) {
            var roles = new ArrayList<Role>();
            int score = 0;
            for (var entry : findings.entrySet()) {
                Slot slot = entry.getKey();
                Role role = new Role(slot.id(), slot.required(), Finding.MISSING, null);
                for (int i = start; i < Math.min(start + window + 2, sentences.size()); i++) {
                    Role found = entry.getValue()[i];
                    if (found == null) continue;
                    boolean negated = found.finding() == Finding.NEGATED;
                    if (slot.required() && i >= start + window && !negated) continue;
                    role = found;
                    if (negated) break;
                }
                if (slot.required() && role.finding() != Finding.MISSING) score++;
                roles.add(role);
            }
            if (roles.stream().noneMatch(r -> r.id().equals(definition.anchor().id()) && r.finding() != Finding.MISSING)) continue;
            int steps = (int) roles.stream().filter(r -> r.reviewRole() != null).count();
            boolean negated = roles.stream().anyMatch(r -> r.required() && r.finding() == Finding.NEGATED);
            boolean previouslyNegated = best.stream().anyMatch(r -> r.required() && r.finding() == Finding.NEGATED);
            if (score > bestScore || score == bestScore && !best.isEmpty()
                    && (negated || !previouslyNegated && steps > bestSteps)) {
                best = roles;
                bestScore = score;
                bestSteps = steps;
                bestStart = start;
            }
        }
        // Optional infrastructure must neither improve a partial match nor move the selected workflow window.
        if (!best.isEmpty() && best.stream().allMatch(r -> !r.required() || r.finding() == Finding.PRESENT)) {
            if (definition.id().equals("PROTECTED_COLLABORATION")) {
                int actionEnd = actionWindowEnd(sentences, bestStart, window + 2);
                preferAction(best, sentences, bestStart, actionEnd, "messaging", MESSAGE_EXCHANGE);
                preferAction(best, sentences, bestStart, actionEnd, "documents", DOCUMENT_CHANGE);
            }
            for (var service : definition.services()) {
                var role = serviceRole(definition, service, sentences, bestStart, bestStart + window + 2);
                if (role != null) best.add(role);
            }
        }
        return List.copyOf(best);
    }

    // Keep at most two semicolon continuations with their sentence for citation only. Qualification,
    // refusals, service scope and the initial slot match continue to use individual clauses.
    private static int actionWindowEnd(List<SourceSpan> sentences, int start, int size) {
        int end = Math.min(start + size, sentences.size());
        int limit = Math.min(end + 2, sentences.size());
        for (int i = start; i < end && end < limit; i++) {
            if (sentences.get(i).exactText().endsWith(";")) end++;
        }
        return end;
    }

    // Refine a confirmed lexical match only within its bounded context. A secondary clause cannot
    // establish a missing role, decide a tie between windows, or lift a prior refusal.
    private static void preferAction(List<Role> roles, List<SourceSpan> sentences, int start, int end,
                                     String key, Pattern action) {
        for (int i = 0; i < roles.size(); i++) {
            Role role = roles.get(i);
            if (!key.equals(role.id()) || role.finding() != Finding.PRESENT) continue;
            SourceSpan selected = null;
            for (int j = start; j < Math.min(end, sentences.size()); j++) {
                SourceSpan sentence = sentences.get(j);
                String text = sentence.exactText();
                if (text.length() > 320 || text.contains("?") || UNRELATED_CHANNEL.matcher(text).find()) continue;
                var boundary = WITHOUT.matcher(text);
                String positive = boundary.find() ? text.substring(0, boundary.start()) : text;
                if (!SERVICE_REQUIRED.matcher(positive).find() || QUALIFIED_SERVICE.matcher(positive).find()
                        || !ACTION_SUBJECT.matcher(positive).find() || !action.matcher(positive).find()) continue;
                if (selected != null) return; // Several distinct actions require manual attribution.
                selected = sentence;
            }
            if (selected != null) roles.set(i, new Role(key, role.required(), role.finding(), selected, role.reviewRole()));
            return;
        }
    }

    private static Role serviceRole(Definition definition, Slot service, List<SourceSpan> sentences, int start, int end) {
        var mentions = observations(service, sentences);
        Role result = null;
        for (int i = 0; i < mentions.length; i++) {
            if (mentions[i] == null) continue;
            var sentence = sentences.get(i);
            String text = sentence.exactText();
            if (!SYSTEM_SCOPE.matcher(text).find()
                    && (definition.systemScopeOnly().contains(service.id())
                        || i < start || i >= end || !localServiceContext(definition, text))) continue;
            if (mentions[i].finding() != Finding.PRESENT || QUALIFIED_SERVICE.matcher(text).find()) return null;
            if (definition.systemScopeOnly().contains(service.id()) && !unrestrictedServiceList(text)) continue;
            if (SERVICE_REQUIRED.matcher(text).find()) {
                // Retain the whole declaration, including scope and obligation at the head of a long list.
                result = new Role(service.id(), false, Finding.PRESENT, sentence);
            }
        }
        return result;
    }

    private static boolean unrestrictedServiceList(String text) {
        String remainder = SYSTEM_SCOPE.matcher(text).replaceFirst(" ");
        for (Pattern name : SERVICE_NAMES) remainder = name.matcher(remainder).replaceAll(" ");
        remainder = SERVICE_REQUIRED.matcher(remainder).replaceAll(" ");
        return DECLARATION_WORDS.matcher(remainder).replaceAll("").isEmpty();
    }

    // Proximity alone does not connect another application's service obligation to this fragment.
    private static boolean localServiceContext(Definition definition, String text) {
        if (LOCAL_SUBJECT.matcher(text).find() || definition.slots().stream()
                .anyMatch(slot -> slot.required() && slot.expression().matcher(text).find())) return true;
        String subject = ARTICLE.matcher(text).replaceFirst("");
        return definition.services().stream().anyMatch(slot -> slot.expression().matcher(subject).lookingAt());
    }

    private static Role[] observations(Slot slot, List<SourceSpan> sentences) {
        var found = new Role[sentences.size()];
        for (int i = 0; i < sentences.size(); i++) {
            var sentence = sentences.get(i);
            String text = sentence.exactText();
            // Workflow steps use complete declarative clauses. A quoted option, negation, question
            // or reversal must not become an asserted step merely because it names a familiar role.
            if (slot.reviewRole() != null) {
                int left = text.length() - text.stripLeading().length();
                int right = text.stripTrailing().length();
                int contentEnd = right > left && ".!;".indexOf(text.charAt(right - 1)) >= 0 ? right - 1 : right;
                if (slot.expression().matcher(text).region(left, contentEnd).matches()) {
                    var span = new SourceSpan(sentence.start() + left, sentence.start() + right, text.substring(left, right));
                    found[i] = new Role(slot.id(), slot.required(), Finding.PRESENT, span, slot.reviewRole());
                }
                continue;
            }
            var matcher = slot.expression().matcher(text);
            var before = slot.entity() ? ENTITY_BEFORE_NEGATION : BEFORE_NEGATION;
            var after = slot.entity() ? ENTITY_AFTER_NEGATION : AFTER_NEGATION;
            while (matcher.find()) {
                // Check repeated mentions too: "an offer, but the offer is withdrawn".
                boolean negated = slot.polarity() && (before.matcher(text)
                        .region(Math.max(0, matcher.start() - 160), matcher.start()).find()
                        || after.matcher(text).region(matcher.end(), text.length()).lookingAt());
                // A bare reference can cancel an earlier commitment but cannot establish one.
                if (!negated && slot.hasNegativeReferences() && matcher.start("negativeReference") >= 0) continue;
                if (found[i] == null || negated) {
                    Finding finding = negated ? Finding.NEGATED
                            : slot.polarity() && UNRESOLVED.matcher(text).find() ? Finding.UNRESOLVED : Finding.PRESENT;
                    // Retain a readable original clause when it fits. For longer clauses expand
                    // to nearby word boundaries without splitting a UTF-16 surrogate pair.
                    int left = text.length() <= 320 ? 0 : Math.max(0, matcher.start() - 72);
                    int right = text.length() <= 320 ? text.length() : Math.min(text.length(), matcher.end() + 72);
                    int floor = Math.max(0, left - 32), ceiling = Math.min(text.length(), right + 32);
                    while (left > floor && !Character.isWhitespace(text.charAt(left - 1))) left--;
                    while (right < ceiling && !Character.isWhitespace(text.charAt(right))) right++;
                    if (left > 0 && Character.isLowSurrogate(text.charAt(left))) left--;
                    if (right < text.length() && Character.isLowSurrogate(text.charAt(right))) right++;
                    var span = new SourceSpan(sentence.start() + left, sentence.start() + right, text.substring(left, right));
                    found[i] = new Role(slot.id(), slot.required(), finding, span);
                }
                if (negated || !slot.polarity()) break;
            }
        }
        return found;
    }
}
