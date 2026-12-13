package com.taxonomy.workspace.service;

/** Safe public diagnostics: never retain an upstream body, request, URL or exception cause. */
public final class ExternalDocumentProblem extends RuntimeException {
    private final int status;
    private final String code;

    public ExternalDocumentProblem(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() { return status; }
    public String code() { return code; }
}
