package org.nmcpye.datarun;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What an exception to an architecture rule records beside its rule and its pair: what authorised it, why, and what
 * retires it: one exception system. {@link ModuleBoundariesTest#EXCEPTIONS} are made of it, and so are
 * {@link NewCodeSeamsTest}'s {@code LEFTOVERS}, {@code BREACHES} and breaching uid uses. The authority and the exit are
 * typed values the build checks, never free text:
 * <ul>
 *   <li><b>The authority</b> is a tracked file under {@code docs/} that records the decision: a {@link DesignNote}, or
 *       a {@link Decision} record under {@code docs/features/<feature>/adr/}, optionally with {@code #a-heading}. The
 *       build checks that the file and the heading exist. The private review notes are outside the repository, so the
 *       build can't check them: a decision recorded only there authorises nothing until a tracked file records it.</li>
 *   <li><b>The exit</b> is one of a closed set: a {@link ReadinessStep}, a tracked note under {@code docs/} that
 *       exists, or an {@link Event} from the fixed list, each recorded in a tracked file. Never a date, never
 *       "never".</li>
 * </ul>
 * <p>The build checks that the authority exists, not what it says: that it records this decision is review's.</p>
 */
final class ArchitectureExceptions {

    private ArchitectureExceptions() {
    }

    /** What authorised an exception: a tracked file under {@code docs/} that records the decision. */
    sealed interface Authority permits DesignNote, Decision {

        /** The file, relative to the repository, optionally with {@code #a-heading}. */
        String reference();
    }

    /** A design note, or the context document that records the decision, under {@code docs/}. */
    record DesignNote(String reference) implements Authority {
    }

    /** A decision record, under {@code docs/features/<feature>/adr/}. */
    record Decision(String reference) implements Authority {
    }

    /** The readiness steps, numbered as module-map.md's "Which Step Retires It" numbers them. */
    enum ReadinessStep {
        JOURNAL_API(1, "the journal API"),
        ASSIGNMENTS(2, "assignments"),
        TEAMS(3, "teams"),
        ACCESS(4, "access"),
        FORMS(5, "forms");

        /** Where the steps are recorded. */
        static final String RECORD = "docs/agent-context/module-map.md#which-step-retires-it";

        final int number;
        final String label;

        ReadinessStep(int number, String label) {
            this.number = number;
            this.label = label;
        }
    }

    /**
     * The named events an exception may wait for, each recorded in a tracked file. The list is fixed: a new event is a
     * reviewed change to it, with its record.
     */
    enum Event {
        THE_FEEDS_FATE("the feed's fate: the owner's answer about DataRun's reports decides whether it returns or "
            + "retires", "docs/agent-context/legacy-seams.md#exit-register"),
        THE_OLD_APPS_VERSION_GATE("the old app's version gate: installed phones below the owner's minimum app version "
            + "are gone", "docs/agent-context/legacy-seams.md#exit-register"),
        THE_OLD_ANALYTICS_RETIRE("the old analytics retire, with canonical_element and the outbox",
            "docs/agent-context/legacy-seams.md#exit-register"),
        THE_CLAIM_LOOP_LEAVES_ETL("the outbox's claim loop leaves etl for outbox.processing",
            "docs/agent-context/legacy-seams.md#transitional-the-outbox");

        final String label;
        final String record;

        Event(String label, String record) {
            this.label = label;
            this.record = record;
        }
    }

    /** What retires an exception: one of a closed set, never free text. */
    sealed interface Exit permits AtStep, AtNote, AtEvent {
    }

    /** A readiness step retires it. */
    record AtStep(ReadinessStep step) implements Exit {
    }

    /** The change a tracked note under {@code docs/} designs retires it; the note exists. */
    record AtNote(String reference) implements Exit {
    }

    /** A named event retires it. */
    record AtEvent(Event event) implements Exit {
    }

    static Authority designNote(String reference) {
        return new DesignNote(reference);
    }

    static Authority decision(String reference) {
        return new Decision(reference);
    }

    static Exit step(ReadinessStep step) {
        return new AtStep(step);
    }

    static Exit note(String reference) {
        return new AtNote(reference);
    }

    static Exit event(Event event) {
        return new AtEvent(event);
    }

    /** The tracked tree an authority or a note must be in. */
    private static final String DOCS = "docs/";
    /** A decision record's place. */
    private static final Pattern DECISION = Pattern.compile("docs/features/[^/]+/adr/[^/]+\\.md");

    /** What is wrong with an exception's authority, reason and exit: nothing, for a complete one. */
    static List<String> problemsOf(Authority authority, String reason, Exit exit) {
        List<String> problems = new ArrayList<>();
        if (authority == null) {
            problems.add("authorised by: missing");
        } else {
            trackedFileProblem(authority.reference()).ifPresent(p -> problems.add("authorised by: " + p));
            if (authority instanceof Decision && authority.reference() != null
                && !DECISION.matcher(authority.reference().split("#", 2)[0]).matches()) {
                problems.add("authorised by: a decision is a record under docs/features/<feature>/adr/: "
                    + authority.reference());
            }
        }
        if (reason == null || reason.isBlank()) {
            problems.add("reason: blank");
        }
        if (exit == null) {
            problems.add("exit: missing");
        } else if (exit instanceof AtNote note) {
            trackedFileProblem(note.reference()).ifPresent(p -> problems.add("exit: " + p));
        } else if (exit instanceof AtStep step && step.step() == null) {
            problems.add("exit: a readiness step, missing");
        } else if (exit instanceof AtEvent event && event.event() == null) {
            problems.add("exit: an event, missing");
        }
        return problems;
    }

    /**
     * What is wrong with a reference to a tracked file, {@code docs/<path>.md} with an optional {@code #a-heading}:
     * nothing when the file and the heading exist. Paths are relative to the repository, where the build runs.
     */
    static Optional<String> trackedFileProblem(String reference) {
        if (reference == null || reference.isBlank()) {
            return Optional.of("blank");
        }
        String[] parts = reference.split("#", 2);
        String path = parts[0];
        if (!path.startsWith(DOCS) || !path.endsWith(".md") || !Path.of(path).normalize().equals(Path.of(path))) {
            return Optional.of("not a tracked file under docs/ (the private review notes are outside the "
                + "repository, so the build can't check them): " + reference);
        }
        Path file = Path.of(path);
        if (!Files.isRegularFile(file)) {
            return Optional.of("no such file: " + reference);
        }
        if (parts.length == 2 && !headingsOf(file).contains(parts[1])) {
            return Optional.of("no such heading in " + path + ": #" + parts[1]);
        }
        return Optional.empty();
    }

    /** A Markdown file's headings, as the anchors a link names them by. */
    private static List<String> headingsOf(Path file) {
        try {
            return Files.readAllLines(file).stream().filter(line -> line.startsWith("#"))
                .map(line -> line.replaceFirst("^#+\\s*", "").strip().toLowerCase(Locale.ROOT)
                    .replaceAll("[^\\p{L}\\p{N} _-]", "").replace(' ', '-'))
                .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
