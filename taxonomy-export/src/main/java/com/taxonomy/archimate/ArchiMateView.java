package com.taxonomy.archimate;

import java.util.List;

/** A layered diagram of model concepts, or an independent page of native ArchiMate notes. */
public record ArchiMateView(
        String id,
        String name,
        List<ArchiMateViewNode> nodes,
        List<ArchiMateViewConnection> connections,
        List<Note> notes,
        String language) {
    public ArchiMateView {
        nodes = List.copyOf(nodes);
        connections = List.copyOf(connections);
        notes = List.copyOf(notes);
        if (!"en".equals(language) && !"de".equals(language))
            throw new IllegalArgumentException("Unsupported view language");
        if (!notes.isEmpty() && (!nodes.isEmpty() || !connections.isEmpty()))
            throw new IllegalArgumentException("Notes must be separate from catalogue diagrams");
    }

    public ArchiMateView(String id, String name, List<ArchiMateViewNode> nodes, List<ArchiMateViewConnection> connections) {
        this(id, name, nodes, connections, List.of(), "en");
    }

    /** A diagram-only Label, never an element, a catalogue match or a relationship endpoint. */
    public record Note(String id, String label, int x, int y, int w, int h, int r, int g, int b) {
        public Note {
            if (label == null || label.isBlank()) throw new IllegalArgumentException("Missing note text");
        }
    }
}
