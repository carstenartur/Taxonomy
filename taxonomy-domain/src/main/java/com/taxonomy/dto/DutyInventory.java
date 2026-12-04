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
    private static final Pattern ONLY = Pattern.compile("\\b(?:nur|ausschließlich|erst)\\b", FLAGS);
    private static final Pattern PROHIBITION = Pattern.compile(
            "\\b(?:nicht|kein(?:e|er|en|em|es)?|niemals|nie|not|never|prohibited|forbidden|unzulässig)\\b", FLAGS);
    private static final Pattern LIMIT = Pattern.compile("[≤≥]|\\b(?:höchstens|mindestens|maximal|minimal|at least|at most|"
            + "no more than|no less than|within|innerhalb)\\b", FLAGS);

    private record Key(String quote, String actor, String object) {}
    private record StepKey(Key scope, String source, String target, String type, String from, String to,
                           String input, String output, Handoff.Position position) {}

    static List<RequirementDuty> extract(String original, String digest, List<Witness> witnesses, RelationSearchReport report) {
        var result = new LinkedHashMap<String, RequirementDuty>();
        var modelFindings = new LinkedHashMap<String, List<Integer>>();
        var stepIndices = new HashMap<StepKey, List<Integer>>();
        var positionCache = new HashMap<String, Integer>();
        for (int i = 0; i < witnesses.size(); i++) {
            var witness = witnesses.get(i);
            var claim = witness.duty();
            if (claim != null) {
                claim.requireSource(original);
                int start = positionCache.computeIfAbsent(claim.quote(), quote -> uniqueOffset(original, quote));
                if (start < 0 && witness.location().start() != null) {
                    int withinAnchor = uniqueOffset(witness.quote(), claim.quote());
                    if (withinAnchor >= 0) start = witness.location().start() + withinAnchor;
                }
                if (start >= 0) {
                    var span = new SourceSpan(start, start + claim.quote().length(), claim.quote());
                    String id = RequirementDuty.identity(digest, span, claim.kind(), Origin.MODEL, claim.actor(),
                            claim.object(), claim.condition());
                    result.computeIfAbsent(id, key -> new RequirementDuty(id, span, claim.kind(), Origin.MODEL,
                            claim.actor(), claim.object(), claim.condition(), claim.requiredEvidence(), State.OPEN, List.of()));
                    modelFindings.computeIfAbsent(id, key -> new ArrayList<>()).add(i);
                }
            }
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
            if (duty.kind() == Kind.FUNCTION) {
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
                    if (indices.size() == path.size() && provesPath(candidate, indices, witnesses)) return candidate;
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
        boolean prohibited = PROHIBITION.matcher(quote).find();
        boolean limited = LIMIT.matcher(quote).find();
        boolean restrictedPermission = RESTRICTED_PERMISSION.matcher(quote).find() && (prohibited || ONLY.matcher(quote).find());
        if (!MANDATORY.matcher(quote).find() && !limited && !restrictedPermission) return;
        var span = new SourceSpan(start, end, quote);
        if (extracted.contains(span)) return;
        Kind kind = limited ? Kind.QUALITY : prohibited ? Kind.PROHIBITION : restrictedPermission ? Kind.CONSTRAINT : Kind.FUNCTION;
        String id = RequirementDuty.identity(digest, span, kind, Origin.SOURCE_CANDIDATE, "", "", "");
        duties.put(id, new RequirementDuty(id, span, kind, Origin.SOURCE_CANDIDATE, "", "", "", "", State.OPEN, List.of()));
    }

    private static int uniqueOffset(String original, String quote) {
        int at = original.indexOf(quote);
        return at < 0 || original.indexOf(quote, at + 1) >= 0 ? -1 : at;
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

    static boolean provesPath(RequirementDuty duty, List<Integer> indices, List<Witness> witnesses) {
        // A positive workflow alone cannot discharge a prohibition or establish a numeric operating bound,
        // even when an extracting model called it a FUNCTION.
        if (PROHIBITION.matcher(duty.span().exactText()).find() || LIMIT.matcher(duty.span().exactText()).find()) return false;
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
    static List<RequirementDuty> select(List<RequirementDuty> duties, Map<Integer, Integer> indexMap, List<Witness> witnesses) {
        return duties.stream().map(duty -> {
            var kept = duty.witnessIndices().stream().map(indexMap::get).filter(Objects::nonNull).toList();
            if (kept.size() == duty.witnessIndices().size()) return duty.with(duty.state(), kept);
            if (duty.state() == State.DESIGN_SUPPORTED || duty.state() == State.CONDITIONAL)
                return duty.with(State.OPEN, List.of());
            boolean conflict = kept.stream().anyMatch(i -> witnesses.get(i).state() == RequirementEvidenceRegister.State.CONFLICT);
            return duty.with(conflict ? State.CONFLICT : State.OPEN, kept);
        }).toList();
    }
}
