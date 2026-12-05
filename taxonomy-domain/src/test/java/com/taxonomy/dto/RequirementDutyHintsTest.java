package com.taxonomy.dto;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class RequirementDutyHintsTest {
    @Test void separatesActionsWhileKeepingTheLocalTriggerAndSharedModalInTheOriginal() {
        String source = "📁 Die Behörde muss weiterhin recherchieren und bei Bedarf auf die ausgelagerten Unterlagen zugreifen können.";
        var hints = RequirementDutyHints.analyze(source);
        assertTrue(hints.isComplete());
        assertEquals(List.of("recherchieren", "zugreifen"), hints.fragments().stream().map(f -> f.action().exactText()).toList());
        assertTrue(hints.fragments().getFirst().conditionCues().isEmpty());
        assertEquals(List.of("bei Bedarf"), hints.fragments().getLast().conditionCues().stream().map(c -> c.exactText()).toList());
        hints.fragments().forEach(f -> {
            assertEquals(source.substring(f.start(), f.end()), f.text());
            assertEquals(source, f.sentence().exactText());
        });
    }

    @Test void separatesSubmittingJobsFromRetrievingTheirStatusAndRetainsTheSharedObjectContext() {
        String source = "Eine Organisation benötigt eine Webanwendung, mit der angemeldete Benutzer umfangreiche "
                + "Datenverarbeitungsaufträge einreichen und deren Bearbeitungsstand abrufen können.";
        var fragments = RequirementDutyHints.analyze(source).fragments();
        assertEquals(List.of("einreichen", "abrufen"), fragments.stream().map(f -> f.action().exactText()).toList());
        assertEquals("deren Bearbeitungsstand abrufen können.", fragments.getLast().text());
        assertTrue(fragments.getLast().sentence().exactText().contains("Datenverarbeitungsaufträge einreichen"));
    }

    @Test void doesNotSplitNounListsOrPresupposeTheScopeOfARestriction() {
        for (String source : new String[]{"Die Behörde muss Akten und Verträge aufbewahren.",
                "Die Behörde muss die blauen und roten Dokumente ausgeben.",
                "Bei Bedarf muss die Behörde recherchieren und Unterlagen anfordern.",
                "Users must not read and export records.",
                "If approved, users may read records and export copies.",
                "Users may read or export records."}) {
            var fragments = RequirementDutyHints.analyze(source).fragments();
            assertEquals(1, fragments.size(), source);
            assertEquals(source, fragments.getFirst().text());
            assertTrue(fragments.getFirst().ambiguous());
        }
    }

    @Test void englishPredicatesNegationAndAnaphoraRemainBoundToTheirOwnSpans() {
        String source = "Users must submit jobs and retrieve their status. These results must never be deleted.";
        var fragments = RequirementDutyHints.analyze(source).fragments();
        assertEquals(List.of("submit", "retrieve", "deleted"), fragments.stream().map(f -> f.action().exactText()).toList());
        var prohibition = fragments.getLast();
        assertEquals(List.of("never"), prohibition.negationCues().stream().map(c -> c.exactText()).toList());
        assertEquals("Users must submit jobs and retrieve their status.", prohibition.previousContext().exactText());
        assertTrue(prohibition.ambiguous());
    }

    @Test void germanParticiplesAndInfinitivesKeepTheirExactOffsetsBeforeAuxiliaries() {
        for (String verb : List.of("gespeichert", "weitergeleitet", "gegengeprüft", "abrufen", "sammeln", "speichern")) {
            String source = "📁 Die Akten müssen " + verb + " werden können!";
            var action = RequirementDutyHints.analyze(source).fragments().getFirst().action();
            assertNotNull(action, source);
            assertEquals(verb, action.exactText());
            assertEquals(source.indexOf(verb), action.start());
            assertEquals(action.start() + verb.length(), action.end());
        }
    }

    @Test void germanSuffixRequiresAnActionAndContiguousAuxiliaries() {
        for (String source : List.of("Die Akten müssen bereit sein.", "Die offenen.",
                "Die Akten bleiben ungeprüft, können.", "Die Akten müssen gespeichert verfügbar sein.",
                "Die Behörde muss die speichern.", "Die Akten müssen Gespeichert werden.",
                "Die Akten müssen gespeichert: werden.", "Die Codes heißen geat.")) {
            assertNull(RequirementDutyHints.analyze(source).fragments().getFirst().action(), source);
        }
        assertEquals("gespeichert", RequirementDutyHints.analyze("Die Akten müssen gespeichert   werden!?")
                .fragments().getFirst().action().exactText());
    }

    @Test void boundsAreAllOrNothingIncludingManyShortClauses() {
        for (String source : new String[]{"  ", "X".repeat(8193), "N;".repeat(49)}) {
            var hints = RequirementDutyHints.analyze(source);
            assertFalse(hints.isComplete());
            assertTrue(hints.fragments().isEmpty());
        }
        assertEquals(48, RequirementDutyHints.analyze("N;".repeat(48)).fragments().size());
        var pathological = RequirementDutyHints.analyze("users must log and ".repeat(200) + "save.");
        assertEquals(1, pathological.fragments().size());
        assertTrue(pathological.fragments().getFirst().ambiguous());
    }

    @Test void oneImmutableInputIsReusedWithinItsTraversalOnly() {
        String source = "Archivists must retain files.";
        RequirementDutyHints.scope(source).run(() -> {
            var a = RequirementDutyHints.analyze(source);
            assertSame(a, RequirementDutyHints.analyze(new String(source)));
            RequirementDutyHints.scope(source).run(() -> assertNotSame(a, RequirementDutyHints.analyze(source)));
            assertNotSame(a, RequirementDutyHints.analyze("Users must export results."));
        });
    }
}
