package com.taxonomy.browser;

import com.taxonomy.dsl.merge.TaxDslSemanticMerger;
import com.taxonomy.dsl.parser.TaxDslParser;
import com.taxonomy.dsl.serializer.TaxDslSerializer;
import org.teavm.jso.JSExport;

/** Browser surface over the same DSL classes used by the workspace server. */
public final class TaxDsl {
    private TaxDsl() {}
    /** Ordered editor projection. A list retains repeated properties and their source lines. */
    @JSExport
    public static String parseDsl(String source) {
        var document = new TaxDslParser().parse(source);
        var meta = document.getMeta();
        var out = new StringBuilder("{\"meta\":");
        if (meta == null) {
            out.append("null");
        } else {
            out.append("{\"language\":").append(quote(meta.language()))
               .append(",\"version\":").append(quote(meta.version()))
               .append(",\"namespace\":").append(quote(meta.namespace()))
               .append(",\"catalogueRevision\":").append(quote(meta.catalogueRevision()))
               .append(",\"comparisonCatalogueRevision\":").append(quote(meta.comparisonCatalogueRevision()))
               .append('}');
        }
        out.append(",\"blocks\":[");
        for (var block : document.getBlocks()) {
            if (out.charAt(out.length()-1) != '[') out.append(',');
            out.append("{\"kind\":").append(quote(block.getKind()))
               .append(",\"line\":").append(block.getSourceLocation().line())
               .append(",\"header\":[");
            for (var token : block.getHeaderTokens()) {
                if (out.charAt(out.length()-1) != '[') out.append(',');
                out.append(quote(token));
            }
            out.append("],\"properties\":[");
            for (var property : block.getProperties()) {
                if (out.charAt(out.length()-1) != '[') out.append(',');
                out.append("{\"key\":").append(quote(property.key()))
                   .append(",\"value\":").append(quote(property.value()))
                   .append(",\"line\":").append(property.sourceLocation().line()).append('}');
            }
            out.append("]}");
        }
        return out.append("]}").toString();
    }


    public static void main(String[] args) {}

    @JSExport
    public static String canonicalize(String source) {
        return new TaxDslSerializer().serialize(new TaxDslParser().parse(source));
    }

    @JSExport
    public static int blockCount(String source) {
        return new TaxDslParser().parse(source).getBlocks().size();
    }

    @JSExport
    public static String mergeDsl(String base, String ours, String theirs) {
        var result = new TaxDslSemanticMerger().merge(base, ours, theirs);
        var json = new StringBuilder("{\"mergedText\":").append(quote(result.mergedText()))
                .append(",\"conflicts\":[");
        for (var c : result.conflicts()) {
            if (json.charAt(json.length() - 1) != '[') json.append(',');
            json.append("{\"id\":").append(quote(c.identifier()))
                    .append(",\"block\":").append(quote(c.blockIdentity()))
                    .append(",\"property\":").append(quote(c.propertyKey()))
                    .append(",\"reason\":").append(quote(c.reason()))
                    .append(",\"base\":").append(quote(c.baseValue()))
                    .append(",\"ours\":").append(quote(c.oursValue()))
                    .append(",\"theirs\":").append(quote(c.theirsValue())).append('}');
        }
        return json.append("]}").toString();
    }

    private static String quote(String s) {
        if (s == null) return "null";
        var out = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') out.append('\\');
            if (c < 32 || Character.isSurrogate(c)) {
                out.append("\\u");
                for (int shift = 12; shift >= 0; shift -= 4)
                    out.append(Character.forDigit((c >> shift) & 15, 16));
            } else out.append(c);
        }
        return out.append('"').toString();
    }
}
