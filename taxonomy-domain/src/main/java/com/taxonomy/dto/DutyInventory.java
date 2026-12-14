package com.taxonomy.dto;

import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Handoff;
import com.taxonomy.dto.RequirementDuty.Kind;
import com.taxonomy.dto.RequirementDuty.Origin;
import com.taxonomy.dto.RequirementDuty.State;
import com.taxonomy.dto.RequirementEvidenceRegister.Witness;
import com.taxonomy.reformulation.Statement.SourceSpan;

import java.text.BreakIterator;
import java.util.*;
import java.util.regex.Pattern;

/** Combines revision-bound semantic extraction with unreviewed explicit clauses from the entire original. */
final class DutyInventory {
    private DutyInventory() { }

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS;
    private static final Pattern MANDATORY = Pattern.compile(
            "\\b(?:muss|müssen|verpflichtend|erforderlich|shall|must|required|mandatory|"
                    + "may\\s+not|prohibited|forbidden)\\b", FLAGS);
    private static final Pattern RESTRICTED_PERMISSION = Pattern.compile("\\b(?:darf|dürfen)\\b", FLAGS);
    // German "darf" is deontic in a stated scope. English "may" alone can also signal a prediction.
    private static final Pattern PERMISSION_SCOPE = Pattern.compile(
            "^(?:ohne|mit|bei|für|intern|extern|innerhalb|außerhalb)\\b", FLAGS);
    private static final Pattern EXPLICIT_PERMISSION = Pattern.compile(
            "\\b(?:is|are) (?:permitted|allowed|authori[sz]ed) to\\b", FLAGS);
    private static boolean scopedPermission(String quote) {
        return EXPLICIT_PERMISSION.matcher(quote).find()
                || RESTRICTED_PERMISSION.matcher(quote).find() && PERMISSION_SCOPE.matcher(quote).find();
    }
    private static final Pattern ONLY = Pattern.compile("\\b(?:nur|ausschließlich|erst)\\b", FLAGS);
    private static final Pattern PROHIBITION = Pattern.compile(
            "\\b(?:nicht|kein(?:e|er|en|em|es)?|niemals|nie|not|never|prohibited|forbidden|unzulässig)\\b", FLAGS);
    // These persistence and prevention clauses assert the absence of a business effect. A connected
    // delivery path does not show that the underlying balance or protected state was preserved.
    private static final Pattern PRESERVED_EFFECT = Pattern.compile(
            "\\b(?:unchanged|unverändert|idempoten(?:t|ce|cy|z)|prevent(?:s|ed|ing)?|verhinder(?:n|t)|"
                    + "remains?\\s+(?:blocked|locked)|bleib(?:t|en)(?:\\s+[\\p{L}-]+){0,5}\\s+gesperrt)\\b", FLAGS);
    private static final String NUMBER = "[+−-]?(?:\\d+(?:[.,]\\d+)?|[.,]\\d+)";
    private static final String MEASUREMENT_UNIT = "(?:[%‰]|(?:ns|[µμu]s|ms|s|secs?|mins?|h|hrs?|"
            + "nanoseconds?|microseconds?|milliseconds?|seconds?|minutes?|hours?|days?|weeks?|months?|years?|"
            + "(?:nano|mikro|milli)?sekunden?|minuten?|stunden?|tag(?:e|en)?|wochen?|monat(?:e|en)?|jahr(?:e|en)?|"
            + "(?:[kmgt]i?)?(?:b|bits?|bytes?)(?:/s|ps)?|hz|khz|mhz|ghz)\\b)";
    private static final Pattern LIMIT = Pattern.compile("[≤≥]|\\b(?:höchstens|mindestens|maximal|minimal|at least|at most|"
            + "no more than|no less than|within|innerhalb)\\b"
            + "|(?:[<>]=?\\s*|\\b(?:less than|more than|under|over|weniger als|mehr als|unter|über)\\s+)" + NUMBER
            + "|(?<![\\p{L}\\p{N}_-])" + NUMBER + "\\s*" + MEASUREMENT_UNIT, FLAGS);

    // A threshold can select which business action is permitted. Its operand is not necessarily
    // a measured quality of the system. Keep source text and inclusivity exactly as supplied.
    private static final String QUANTITY = "(?:" + NUMBER + "|(?:ein(?:s|e[nmrs]?)?|zwei|drei|vier|fünf|sechs|sieben|acht|neun|zehn|elf|zwölf|"
            + "one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\\b)";
    private static final String COMPARISON = "(?:ab|bis(?:\\s+einschließlich)?|(?:weniger|mehr)\\s+als|"
            + "unter|über|at\\s+least|at\\s+most|(?:less|more|fewer)\\s+than|above|below|up\\s+to)\\s+";
    private static final Pattern DECISION_THRESHOLD = Pattern.compile(
            "(?:^|\\b(?:bei|for|if|when|wenn|falls)\\s+(?:[\\p{L}-]+\\s+){0,4})" + COMPARISON + QUANTITY, FLAGS);
    private static final Pattern UNIT_AFTER_THRESHOLD = Pattern.compile("\\s*" + MEASUREMENT_UNIT, FLAGS);
    private static final Pattern CONDITIONAL_SENTENCE = Pattern.compile(
            "^(?:wenn|falls|sobald|sofern|wird|werden|ändert\\s+sich|ändern\\s+sich|if|when|unless|once)\\b[^,;?!]+,\\s*\\S", FLAGS);
    private static final Pattern PREREQUISITE = Pattern.compile(
            "\\b(?:erst|nur)\\s+(?:nach|bei|durch|wenn|sobald|mit)\\b|^(?:erst|nur)\\s+(?:die|der|das|ein(?:e[nmrs]?)?)\\b"
            + "|\\bonly\\s+(?:after|when|upon|with|if)\\b", FLAGS);
    // Explicit prerequisite statements can be declarative. Preserve their complete sentence,
    // including the event, the required fact and any exception or negation.
    private static final Pattern DECLARED_PREREQUISITE = Pattern.compile(
            "\\b(?:erfordert|erfordern|benötigt|benötigen|requires?)\\b"
                    + "|\\b(?:setzt|setzen)\\b[^;.!?\\n]+\\bvoraus\\b"
                    + "|\\b(?:is|are) (?:a prerequisite for|conditional on)\\b", FLAGS);
    private static final Pattern LOSS_OF_VALIDITY = Pattern.compile(
            "\\b(?:entwertet|erlischt|erlöschen|verfällt|verfallen|ungültig|invalidates?|invalidated|expires?|no longer valid)\\b", FLAGS);
    private static final Pattern INSUFFICIENT_ALONE = Pattern.compile(
            "\\b(?:allein[e]?|für sich|by itself|alone)\\b", FLAGS);
    private static final Pattern UNDECIDED_QUESTION = Pattern.compile(
            "^(?:ob|wie|wann|wer|welch[\\p{L}]*|whether|how|when|who|which)\\b.*\\b(?:noch (?:offen|festzulegen|zu klären)"
            + "|remains? (?:open|undecided)|to be (?:determined|decided))\\b", FLAGS);

    private static boolean decisionThreshold(String text) {
        var threshold = DECISION_THRESHOLD.matcher(text);
        if (!threshold.find()) return false;
        return !UNIT_AFTER_THRESHOLD.matcher(text).region(threshold.end(), text.length()).lookingAt();
    }

    private static boolean businessRule(String text) {
        return decisionThreshold(text) || CONDITIONAL_SENTENCE.matcher(text).find()
                || PREREQUISITE.matcher(text).find() || LOSS_OF_VALIDITY.matcher(text).find()
                || INSUFFICIENT_ALONE.matcher(text).find() && PROHIBITION.matcher(text).find();
    }

    private record Key(String quote, String actor, String object) {}
    private record StepKey(Key scope, String source, String target, String type, String from, String to,
                           String input, String output, Handoff.Position position) {}

    static List<RequirementDuty> extract(String original, String digest, List<Witness> witnesses, RelationSearchReport report) {
        var result = new LinkedHashMap<String, RequirementDuty>();
        var modelFindings = modelFindings(digest, witnesses, true);
        for (var entry : modelFindings.entrySet()) {
            var witness = witnesses.get(entry.getValue().getFirst());
            var claim = witness.duty();
            claim.requireSource(original);
            result.put(entry.getKey(), new RequirementDuty(entry.getKey(), claimSpan(witness), claim.kind(), Origin.MODEL,
                    claim.actor(), claim.object(), claim.condition(), claim.requiredEvidence(), State.OPEN, List.of()));
        }
        var stepIndices = new HashMap<StepKey, List<Integer>>();
        for (int i = 0; i < witnesses.size(); i++) {
            var witness = witnesses.get(i);
            if (witness.confirmedHandoff() != null)
                stepIndices.computeIfAbsent(stepKey(witness), key -> new ArrayList<>()).add(i);
        }
        var flows = new HashMap<Key, FunctionalFlowReview>();
        if (report != null && !stepIndices.isEmpty() && !result.isEmpty()) {
            for (var flow : report.getFunctionalFlows())
                flows.put(new Key(flow.goalQuote(), flow.actorQuote(), flow.objectQuote()), flow);
        }
        result.replaceAll((id, duty) -> {
            var references = modelFindings.get(id);
            if (references.stream().anyMatch(i -> witnesses.get(i).state() == RequirementEvidenceRegister.State.CONFLICT))
                return duty.with(State.CONFLICT, references);
            if (duty.kind() == Kind.FUNCTION && references.stream().noneMatch(i -> RequirementDuty.ambiguousHandoffAnchor(witnesses.get(i).duty()))) {
                var flow = flows.get(new Key(duty.span().exactText(), duty.actor(), duty.object()));
                if (flow != null) {
                    var path = flow.connectedPath().isEmpty() ? flow.conditionalPath() : flow.connectedPath();
                    var indices = new ArrayList<Integer>();
                    for (int i : path) {
                        var step = flow.steps().get(i);
                        var scope = new Key(flow.goalQuote(), flow.actorQuote(), flow.objectQuote());
                        var key = new StepKey(scope, step.catalogueSourceId(), step.catalogueTargetId(), step.catalogueRelation(),
                                step.sourceId(), step.targetId(), step.inputState(), step.outputState(), step.position());
                        var choices = stepIndices.getOrDefault(key, List.of());
                        // Multiple verifier decisions for the same step can have different conditions.
                        if (choices.size() != 1) break;
                        indices.add(choices.getFirst());
                    }
                    var state = flow.connectedPath().isEmpty() || !duty.condition().isEmpty()
                            ? State.CONDITIONAL : State.DESIGN_SUPPORTED;
                    var candidate = duty.with(state, indices);
                    if (indices.size() == path.size() && provesPath(candidate, indices, witnesses, RequirementEvidenceRegister.CURRENT_VERSION)) return candidate;
                }
            }
            return duty.with(State.OPEN, references);
        });

        // Preserve uncovered source even if every taxonomy score is zero or no provider was admitted.
        // Suppress only a fully matching semantic span: a shorter extracted clause must not hide its siblings.
        var modelSpans = new HashSet<SourceSpan>();
        result.values().forEach(duty -> modelSpans.add(duty.span()));
        var sentences = BreakIterator.getSentenceInstance(Locale.ROOT);
        sentences.setText(original);
        for (int start = sentences.first(), end = sentences.next(); end != BreakIterator.DONE; start = end, end = sentences.next()) {
            int begin = start;
            for (int i = start; i < end; i++) {
                if (original.charAt(i) == '\n' || original.charAt(i) == ';') {
                    addCandidate(result, modelSpans, original, digest, begin, i);
                    begin = i + 1;
                }
            }
            addCandidate(result, modelSpans, original, digest, begin, end);
        }
        return result.values().stream().sorted(Comparator.comparingInt(d -> d.span().start())).toList();
    }

    private static void addCandidate(Map<String, RequirementDuty> duties, Set<SourceSpan> extracted, String source,
                                     String digest, int start, int end) {
        while (start < end && Character.isWhitespace(source.charAt(start))) start++;
        while (end > start && Character.isWhitespace(source.charAt(end - 1))) end--;
        if (start == end) return;
        String quote = source.substring(start, end);
        if (isOpenQuestion(quote)) return;
        boolean prohibited = PROHIBITION.matcher(quote).find();
        boolean limited = LIMIT.matcher(quote).find();
        boolean restrictedPermission = RESTRICTED_PERMISSION.matcher(quote).find() && (prohibited || ONLY.matcher(quote).find());
        if (!MANDATORY.matcher(quote).find() && !limited && !restrictedPermission && !PRESERVED_EFFECT.matcher(quote).find()
                && !businessRule(quote) && !scopedPermission(quote) && !DECLARED_PREREQUISITE.matcher(quote).find()) return;
        var span = new SourceSpan(start, end, quote);
        if (extracted.contains(span)) return;
        Kind kind = sourceKind(quote, RequirementEvidenceRegister.CURRENT_VERSION);
        String id = RequirementDuty.identity(digest, span, kind, Origin.SOURCE_CANDIDATE, "", "", "");
        duties.put(id, new RequirementDuty(id, span, kind, Origin.SOURCE_CANDIDATE, "", "", "", "", State.OPEN, List.of()));
    }

    static boolean isOpenQuestion(String quote) {
        return quote.endsWith("?") || UNDECIDED_QUESTION.matcher(quote).find();
    }

    // Explicit selections retain their own occurrence inside a located parent. Without a
    // selection, only an unambiguous clause within that parent can identify an extraction.
    private static SourceSpan claimSpan(Witness w) {
        if (w.duty() == null || w.location().start() == null) return null;
        String quote = w.duty().quote();
        if (w.duty().selection() != null) {
            int start = w.duty().selection().quoteStart();
            int relative = start - w.location().start();
            return relative >= 0 && w.quote().startsWith(quote, relative)
                    ? new SourceSpan(start, start + quote.length(), quote) : null;
        }
        int local = w.quote().indexOf(quote);
        if (local < 0 || w.quote().indexOf(quote, local + 1) >= 0) return null;
        int start = w.location().start() + local;
        return new SourceSpan(start, start + quote.length(), quote);
    }

    static Map<String, List<Integer>> modelFindings(String digest, List<Witness> witnesses, boolean bindFieldPositions) {
        var findings = new LinkedHashMap<String, List<Integer>>();
        for (int i = 0; i < witnesses.size(); i++) {
            var witness = witnesses.get(i);
            var span = claimSpan(witness);
            if (span == null) continue;
            var claim = witness.duty();
            String id = RequirementDuty.modelIdentity(digest, span, claim, bindFieldPositions);
            findings.computeIfAbsent(id, ignored -> new ArrayList<>()).add(i);
        }
        return findings;
    }

    private static StepKey stepKey(Witness witness) {
        Handoff handoff = witness.confirmedHandoff();
        boolean outgoing = witness.direction() == Direction.OUTGOING;
        boolean transfer = handoff.transfer() == Direction.OUTGOING;
        String node = witness.nodeCode(), peer = handoff.peerId();
        return new StepKey(new Key(handoff.goalQuote(), handoff.actorQuote(), handoff.objectQuote()),
                outgoing ? node : peer, outgoing ? peer : node, witness.relationType(), transfer ? node : peer,
                transfer ? peer : node, handoff.inputState(), handoff.outputState(), handoff.position());
    }

    static boolean provesPath(RequirementDuty duty, List<Integer> indices, List<Witness> witnesses, int version) {
        // A positive workflow alone cannot discharge a prohibition or establish a numeric operating bound,
        // even when an extracting model called it a FUNCTION.
        String goal = duty.span().exactText();
        if (PROHIBITION.matcher(goal).find() || PRESERVED_EFFECT.matcher(goal).find() || LIMIT.matcher(goal).find()
                || version >= 4 && (decisionThreshold(goal) || LOSS_OF_VALIDITY.matcher(goal).find())
                || version >= 5 && scopedPermission(goal)) return false;
        if (indices.size() < 2 || duty.kind() != Kind.FUNCTION || duty.actor().isBlank() || duty.object().isBlank()
                || new HashSet<>(indices).size() != indices.size()) return false;
        var scope = new Key(duty.span().exactText(), duty.actor(), duty.object());
        boolean guarded = !duty.condition().isEmpty(), operational = false;
        StepKey previous = null;
        var polarities = new HashMap<String, Boolean>();
        for (int i = 0; i < indices.size(); i++) {
            var w = witnesses.get(indices.get(i));
            if (w.confirmedHandoff() == null || !"REQUIRED".equals(w.necessity())) return false;
            var branch = w.confirmedHandoff().branch();
            if (branch != null) {
                Boolean previousPolarity = polarities.putIfAbsent(branch.propositionQuote(), branch.holds());
                if (previousPolarity != null && !previousPolarity.equals(branch.holds())) return false;
            }
            var step = stepKey(w);
            var position = i == 0 ? Handoff.Position.START : i == indices.size() - 1 ? Handoff.Position.END : Handoff.Position.INTERMEDIATE;
            if (!scope.equals(step.scope()) || step.position() != position || previous != null
                    && (!previous.to().equals(step.from()) || !previous.output().equals(step.input()))) return false;
            operational |= !"ASSIGNED_TO".equals(step.type());
            guarded |= w.state() == RequirementEvidenceRegister.State.CONDITIONAL;
            previous = step;
        }
        return operational && duty.state() == (guarded ? State.CONDITIONAL : State.DESIGN_SUPPORTED);
    }

    /** Filtering a report remaps every index and reopens any path whose witnesses were removed. */
    static List<RequirementDuty> select(String digest, List<RequirementDuty> duties, Map<Integer, Integer> indexMap,
                                        List<Witness> witnesses, int version) {
        var findings = modelFindings(digest, witnesses, version >= 3);
        var result = new LinkedHashMap<String, RequirementDuty>();
        for (var duty : duties) {
            if (duty.origin() == Origin.SOURCE_CANDIDATE) {
                result.putIfAbsent(duty.id(), duty);
                continue;
            }
            var claims = findings.getOrDefault(duty.id(), List.of());
            if (claims.isEmpty()) {
                // The user may see the original text, but the criterion proposed by a removed node belongs to that node.
                var span = duty.span();
                if (version >= 4 ? isOpenQuestion(span.exactText()) : span.exactText().startsWith("[OPEN]") && span.exactText().endsWith("?")) continue;
                var kind = sourceKind(span.exactText(), version);
                String id = RequirementDuty.identity(digest, span, kind, Origin.SOURCE_CANDIDATE, "", "", "");
                result.putIfAbsent(id, new RequirementDuty(id, span, kind, Origin.SOURCE_CANDIDATE, "", "", "", "",
                        State.OPEN, List.of()));
                continue;
            }
            var kept = duty.witnessIndices().stream().map(indexMap::get).filter(Objects::nonNull).toList();
            boolean path = duty.state() == State.DESIGN_SUPPORTED || duty.state() == State.CONDITIONAL;
            boolean retainPath = path && kept.size() == duty.witnessIndices().size();
            boolean conflict = claims.stream().anyMatch(i -> witnesses.get(i).state() == RequirementEvidenceRegister.State.CONFLICT);
            var state = conflict ? State.CONFLICT : retainPath ? duty.state() : State.OPEN;
            result.put(duty.id(), new RequirementDuty(duty.id(), duty.span(), duty.kind(), duty.origin(),
                    duty.actor(), duty.object(), duty.condition(), witnesses.get(claims.getFirst()).duty().requiredEvidence(),
                    state, retainPath && !conflict ? kept : claims));
        }
        return List.copyOf(result.values());
    }

    private static Kind sourceKind(String quote, int version) {
        if (version >= 4 && businessRule(quote) || version >= 5 && scopedPermission(quote)
                || version >= 10 && DECLARED_PREREQUISITE.matcher(quote).find()) {
            if (PROHIBITION.matcher(quote).find() && RESTRICTED_PERMISSION.matcher(quote).find()) return Kind.PROHIBITION;
            return Kind.CONSTRAINT;
        }
        if (LIMIT.matcher(quote).find()) return Kind.QUALITY;
        if (PROHIBITION.matcher(quote).find()) return Kind.PROHIBITION;
        if (PRESERVED_EFFECT.matcher(quote).find() || RESTRICTED_PERMISSION.matcher(quote).find() && ONLY.matcher(quote).find())
            return Kind.CONSTRAINT;
        return Kind.FUNCTION;
    }
}
