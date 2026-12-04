package com.taxonomy.dto;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/** UTF-16 suffix automaton for unique occurrence lookup across many different retained quotations. */
final class SourceQuoteIndex {
    static final int ABSENT = -1;
    static final int REPEATED = -2;

    private static final class State {
        final int length;
        final int firstEnd;
        private char symbol;
        private int target = -1;
        private Map<Character, Integer> others;
        int suffix;
        int occurrences;

        State(int length, int firstEnd, int suffix, int occurrences) {
            this.length = length;
            this.firstEnd = firstEnd;
            this.suffix = suffix;
            this.occurrences = occurrences;
        }

        State split(int length) {
            var copy = new State(length, firstEnd, suffix, 0);
            copy.symbol = symbol;
            copy.target = target;
            if (others != null) copy.others = new HashMap<>(others);
            return copy;
        }

        // Most states have a single transition. Allocate a map only when another symbol branches.
        int next(char code) {
            if (code == symbol) return target;
            return others == null ? -1 : others.getOrDefault(code, -1);
        }

        void point(char code, int child) {
            if (target < 0 || code == symbol) {
                symbol = code;
                target = child;
            } else {
                if (others == null) others = new HashMap<>();
                others.put(code, child);
            }
        }
    }

    private final ArrayList<State> states = new ArrayList<>();

    SourceQuoteIndex(String source) {
        states.add(new State(0, -1, -1, 0));
        int last = 0;
        for (int end = 0; end < source.length(); end++) last = append(last, source.charAt(end), end);
        countOccurrences(source.length());
    }

    private int append(int previous, char symbol, int end) {
        int added = states.size();
        var current = new State(states.get(previous).length + 1, end, 0, 1);
        states.add(current);
        int parent = previous;
        while (parent >= 0 && states.get(parent).next(symbol) < 0) {
            states.get(parent).point(symbol, added);
            parent = states.get(parent).suffix;
        }
        if (parent < 0) return added;

        int matching = states.get(parent).next(symbol);
        var target = states.get(matching);
        int length = states.get(parent).length + 1;
        if (length == target.length) {
            current.suffix = matching;
            return added;
        }
        // Split the shared transitions so the shorter suffixes have their own end-position class.
        int clone = states.size();
        states.add(target.split(length));
        while (parent >= 0 && states.get(parent).next(symbol) == matching) {
            states.get(parent).point(symbol, clone);
            parent = states.get(parent).suffix;
        }
        target.suffix = clone;
        current.suffix = clone;
        return added;
    }

    private void countOccurrences(int sourceLength) {
        int[] lengths = new int[sourceLength + 1];
        for (var state : states) lengths[state.length]++;
        for (int i = 1; i < lengths.length; i++) lengths[i] += lengths[i - 1];
        int[] sorted = new int[states.size()];
        for (int i = 0; i < states.size(); i++) sorted[--lengths[states.get(i).length]] = i;
        // Every prefix end belongs to all its suffix classes, including overlapping occurrences.
        for (int i = sorted.length - 1; i > 0; i--) {
            var state = states.get(sorted[i]);
            var suffix = states.get(state.suffix);
            suffix.occurrences = Math.min(2, suffix.occurrences + state.occurrences);
        }
    }

    int occurrence(String quote) {
        var state = states.getFirst();
        for (int i = 0; i < quote.length(); i++) {
            int next = state.next(quote.charAt(i));
            if (next < 0) return ABSENT;
            state = states.get(next);
        }
        return state.occurrences > 1 ? REPEATED : state.firstEnd + 1 - quote.length();
    }
}
