package com.event.tickets;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * docs/test-table.csv says, for every test the design asks for, which test covers it. P05-007 is the
 * 7th test listed for Part 5 (5 to 8) of the design, in the order listed. A rule not yet covered says
 * "planned, phase N"; otherwise it names a Java test (Class#method) or a browser test
 * (file.spec.ts: title), which must exist. A rule covered by several tests has one row for each.
 */
@DisplayName("Every designed test is in the test table")
class TestTableTest {

    private static final Path TABLE = Path.of("../../docs/test-table.csv");

    /** Rules per design part. A change to a part's list of tests changes its number here. */
    private static final Map<String, Integer> RULES = Map.of("01", 44, "02", 10, "03", 58, "05", 111,
            "09", 46, "10", 18, "11", 12, "14", 5, "15", 29, "16", 13);

    private static final Pattern ROW = Pattern.compile("P(\\d\\d)-(\\d{3}),(\"planned, phase (?:[3-9]|10)\"|[^\",].*)");

    @Test
    @DisplayName("no rule is missing and every named test exists")
    void tableIsComplete() throws IOException {
        assertThat(problems(Files.readAllLines(TABLE))).isEmpty();
    }

    @Test
    @DisplayName("a missing rule and a test that does not exist are both found")
    void problemsAreFound() throws IOException {
        List<String> rows = new ArrayList<>(Files.readAllLines(TABLE));
        rows.removeIf(row -> row.startsWith("P03-002,"));
        rows.add("P02-001,TestTableTest#noSuchTest");
        rows.add("P02-002,09-look.spec.ts: no such title");
        rows.add("P02-003,\"planned, phase 2\"");

        assertThat(problems(rows)).hasSize(4);
    }

    private static List<String> problems(List<String> lines) throws IOException {
        assertThat(lines).first().isEqualTo("rule,test");
        List<String> problems = new ArrayList<>();
        Map<String, TreeSet<Integer>> found = new HashMap<>();
        for (String line : lines.subList(1, lines.size())) {
            var row = ROW.matcher(line);
            if (!row.matches()) {
                problems.add("not a valid row: " + line);
                continue;
            }
            found.computeIfAbsent(row.group(1), part -> new TreeSet<>()).add(Integer.parseInt(row.group(2)));
            if (!row.group(3).startsWith("\"") && !exists(row.group(3))) {
                problems.add("no such test: " + line);
            }
        }
        var parts = new TreeSet<>(RULES.keySet());
        parts.addAll(found.keySet());
        for (String part : parts) {
            var numbers = found.getOrDefault(part, new TreeSet<>());
            int expected = RULES.getOrDefault(part, 0);
            if (numbers.size() != expected || (expected > 0 && (numbers.first() != 1 || numbers.last() != expected))) {
                problems.add("part " + part + " must have rules 001 to " + expected + ", found " + numbers.size());
            }
        }
        return problems;
    }

    private static boolean exists(String test) throws IOException {
        String[] browser = test.split(": ", 2);
        if (browser.length == 2) {
            Path spec = Path.of("../../e2e/tests", browser[0]);
            return Files.isRegularFile(spec) && Files.readString(spec).contains(browser[1]);
        }
        String[] java = test.split("#", 2);
        if (java.length != 2) {
            return false;
        }
        try (Stream<Path> files = Files.walk(Path.of("src/test/java"))) {
            Path file = files.filter(p -> p.endsWith(java[0] + ".java")).findFirst().orElse(null);
            // a declaration, so a method name inside a string or a call does not count
            return file != null && Pattern.compile("\\bvoid\\s+" + Pattern.quote(java[1]) + "\\s*\\(")
                    .matcher(Files.readString(file)).find();
        }
    }
}
