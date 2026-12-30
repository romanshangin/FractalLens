package com.shangin.fractal.app;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Check results stay valid after edits to Markdown alone (docs/development/TASK_ORCHESTRATOR.md). That
 * holds only while neither the build nor a test reads a Markdown file.
 */
class BuildInputsTest {
    private static final Pattern MARKDOWN_NAME = Pattern.compile("\"[^\"\\n]*\\.md\\b[^\"\\n]*\"", Pattern.CASE_INSENSITIVE);

    @Test
    void buildAndTestsReadNoMarkdown() throws Exception {
        var offenders = new ArrayList<String>();
        int scanned = 0;
        for (Path root : List.of(Path.of("src"), Path.of("pom.xml"), Path.of(".mvn"))) {
            try (var files = Files.walk(root)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String name = file.getFileName().toString();
                    if (name.endsWith(".md")) offenders.add(file + " is Markdown in the build input");
                    if (!name.matches(".*\\.(java|m|c|h|xml|properties|config)")) continue;
                    scanned++;
                    boolean self = name.equals("BuildInputsTest.java");
                    String text = Files.readString(file);
                    boolean named = name.equals("pom.xml") ? text.contains(".md<") : MARKDOWN_NAME.matcher(text).find();
                    if (named && !self) offenders.add(file + " names a Markdown file");
                }
            }
        }
        assertTrue(scanned > 100, "The scan must cover the sources");
        assertEquals(List.of(), offenders);
    }
}
