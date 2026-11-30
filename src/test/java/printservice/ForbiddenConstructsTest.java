package printservice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Enforces the project rule: src/main may synchronize only with
 * java.util.concurrent.Semaphore. Comments (line, block and Javadoc) are
 * stripped first, so prose that mentions a banned word does not fail the
 * check. The contents of string, char and text-block literals are blanked
 * too (they are data, such as the usage text, not code); the quotes stay.
 */
class ForbiddenConstructsTest {

    private static final Path MAIN_SOURCES = Path.of("src", "main", "java");

    /** Banned pattern -> reason shown on failure. */
    private static final Map<Pattern, String> BANNED = Map.ofEntries(
            Map.entry(Pattern.compile("\\bsynchronized\\b|\\.\\s*synchronized[A-Z]"), "synchronized"),
            Map.entry(Pattern.compile("\\bvolatile\\b"), "volatile"),
            Map.entry(Pattern.compile("\\bwait\\s*\\("), "wait()"),
            Map.entry(Pattern.compile("\\bnotify(All)?\\s*\\("), "notify()/notifyAll()"),
            Map.entry(Pattern.compile("Lock"), "Lock / LockSupport"),
            Map.entry(Pattern.compile("\\bCondition\\b"), "Condition"),
            Map.entry(Pattern.compile("Atomic"), "atomics"),
            Map.entry(Pattern.compile("BlockingQueue"), "BlockingQueue"),
            Map.entry(Pattern.compile("\\bConcurrent[A-Z]"), "concurrent collections"),
            Map.entry(Pattern.compile("onSpinWait|Thread\\s*\\.\\s*yield"), "spinning"),
            Map.entry(Pattern.compile("java\\.util\\.concurrent\\.(?!Semaphore\\b)\\w"),
                    "java.util.concurrent type other than Semaphore"),
            Map.entry(Pattern.compile("\\b(tryAcquire|availablePermits|drainPermits|reducePermits"
                    + "|hasQueuedThreads|getQueueLength)\\b"), "Semaphore method outside the allowed set"));

    @Test
    void mainSourcesUseOnlySemaphores() throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(MAIN_SOURCES)) {
            files = walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
        assertTrue(files.size() >= 5, "expected to find the main sources, found " + files);

        List<String> violations = new ArrayList<>();
        for (Path file : files) {
            String code = stripComments(Files.readString(file, StandardCharsets.UTF_8));
            violations.addAll(findViolations(file.toString(), code));
        }
        assertTrue(violations.isEmpty(), "forbidden constructs in src/main:\n" + String.join("\n", violations));
    }

    @Test
    void bannedWordsInCommentsAreIgnored() {
        String sample = """
                package x;
                // synchronized, volatile, wait(), notify(), ReentrantLock
                /* AtomicInteger and a BlockingQueue
                   and a Condition */
                /**
                 * Javadoc: ConcurrentHashMap, Thread.onSpinWait()
                 */
                class A { int n = 1; } // trailing: synchronized
                """;
        assertEquals(List.of(), findViolations("sample", stripComments(sample)));
    }

    @Test
    void bannedWordsInCodeAreCaught() {
        String sample = """
                class A {
                    private volatile int n; // the comment is fine, the code is not
                    void f() { synchronized (this) { } }
                    String s = "// not a comment"; Object o = new java.util.concurrent.atomic.AtomicInteger();
                }
                """;
        List<String> v = findViolations("sample", stripComments(sample));
        assertTrue(v.stream().anyMatch(s -> s.startsWith("sample:2") && s.contains("volatile")), v.toString());
        assertTrue(v.stream().anyMatch(s -> s.startsWith("sample:3") && s.contains("synchronized")), v.toString());
        assertTrue(v.stream().anyMatch(s -> s.startsWith("sample:4") && s.contains("atomics")), v.toString());
    }

    @Test
    void stripperBlanksLiteralsAndKeepsLineNumbers() {
        String src = "a /* x\ny */ b\n\"// s\" c // d\n'\\'' /* e */ f\n\"\"\"\n/* t */\n\"\"\" g";
        String stripped = stripComments(src);
        assertEquals(src.split("\n", -1).length, stripped.split("\n", -1).length);
        assertTrue(stripped.contains("\"    \" c"), "string kept as blanked literal: " + stripped);
        assertTrue(stripped.contains(" g"), "code after a text block is kept: " + stripped);
        assertTrue(stripped.contains(" b") && stripped.contains(" f"), stripped);
        for (String gone : new String[] {"x", "y", "s", " d", "e", "t"}) {
            assertTrue(!stripped.contains(gone), "'" + gone + "' should be stripped: " + stripped);
        }
    }

    private static List<String> findViolations(String fileName, String code) {
        List<String> violations = new ArrayList<>();
        String[] lines = code.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            for (Map.Entry<Pattern, String> rule : BANNED.entrySet()) {
                if (rule.getKey().matcher(lines[i]).find()) {
                    violations.add(fileName + ":" + (i + 1) + " " + rule.getValue() + ": " + lines[i].trim());
                }
            }
        }
        return violations;
    }

    /**
     * Removes // and /* *&#47; comments (Javadoc included) and blanks the contents
     * of string, char and text-block literals, keeping every newline so line
     * numbers stay correct. Comment markers inside literals are not treated as
     * comments.
     */
    static String stripComments(String src) {
        StringBuilder out = new StringBuilder(src.length());
        int i = 0;
        int n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            char next = i + 1 < n ? src.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {                       // line comment
                i += 2;
                while (i < n && src.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && next == '*') {                // block or Javadoc comment
                i += 2;
                while (i < n && !(src.charAt(i) == '*' && i + 1 < n && src.charAt(i + 1) == '/')) {
                    if (src.charAt(i) == '\n') {
                        out.append('\n');
                    }
                    i++;
                }
                i = Math.min(n, i + 2);
                out.append(' ');
            } else if (src.startsWith("\"\"\"", i)) {            // text block
                out.append("\"\"\"");
                i += 3;
                while (i < n && !src.startsWith("\"\"\"", i)) {
                    if (src.charAt(i) == '\\' && i + 1 < n) {
                        out.append(blank(src.charAt(i))).append(blank(src.charAt(i + 1)));
                        i += 2;
                    } else {
                        out.append(blank(src.charAt(i++)));
                    }
                }
                if (i < n) {
                    out.append("\"\"\"");
                    i += 3;
                }
            } else if (c == '"' || c == '\'') {                  // string or char literal
                char quote = c;
                out.append(c);
                i++;
                while (i < n && src.charAt(i) != quote && src.charAt(i) != '\n') {
                    if (src.charAt(i) == '\\' && i + 1 < n) {
                        out.append(blank(src.charAt(i))).append(blank(src.charAt(i + 1)));
                        i += 2;
                    } else {
                        out.append(blank(src.charAt(i++)));
                    }
                }
                if (i < n && src.charAt(i) == quote) {
                    out.append(quote);
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** A literal's character replaced by a space; newlines are kept for line numbers. */
    private static char blank(char c) {
        return c == '\n' ? '\n' : ' ';
    }
}
