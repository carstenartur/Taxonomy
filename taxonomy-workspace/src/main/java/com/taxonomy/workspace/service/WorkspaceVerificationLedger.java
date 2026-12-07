package com.taxonomy.workspace.service;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

/** Durable external evidence attached to an exact model commit in an authorized workspace. */
public interface WorkspaceVerificationLedger {
    int MAX_PAYLOAD_BYTES = 16 * 1024;

    /** Rechecks the active web principal and the permissions needed to attach an external result. */
    @FunctionalInterface
    interface Actor {
        String requireVerificationActor(String username);
    }

    record Entry(String id, String checkpoint, String actor, Instant recordedAt, String payload) {}

    /**
     * Appends to the selected workspace and branch without publishing a model revision.
     * The exact subject, checkpoint, payload and authenticated actor identify an idempotent retry.
     * The caller resolves the authorized context and owns validation of the evidence payload.
     */
    Entry append(RepositoryContext context, String subject, String checkpoint, String payload) throws IOException;

    /** Reads retained entries for the exact subject. The caller evaluates their applicability to a selected stand. */
    List<Entry> list(RepositoryContext context, String subject) throws IOException;
}
