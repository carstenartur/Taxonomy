package com.taxonomy;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Load the same ordered script groups as the product, even in a minimal browser fixture. */
final class AnalysisScriptFixture {
    private static final Pattern CORE_SCRIPT = Pattern.compile("/js/core/taxonomy-[a-z-]+\\.js");

    private AnalysisScriptFixture() {}

    static String scoring(String template) throws IOException {
        return scripts(template, "score-view", "scoring");
    }

    static String recovery() throws IOException {
        String loader = new ClassPathResource("static/js/core/taxonomy-analysis-session.js")
                .getContentAsString(StandardCharsets.UTF_8);
        return scripts(loader, "recovery-evidence", "analysis-recovery");
    }

    private static String scripts(String source, String first, String last) throws IOException {
        var paths = CORE_SCRIPT.matcher(source).results().map(MatchResult::group).toList();
        int start = paths.indexOf("/js/core/taxonomy-" + first + ".js");
        int end = paths.indexOf("/js/core/taxonomy-" + last + ".js");
        if (start < 0 || end < start) {
            throw new IOException("Missing or unordered analysis scripts from " + first + " to " + last);
        }
        return paths.subList(start, end + 1).stream()
                .map(path -> "<script src=\"" + path + "\"></script>")
                .collect(Collectors.joining("\n"));
    }
}
