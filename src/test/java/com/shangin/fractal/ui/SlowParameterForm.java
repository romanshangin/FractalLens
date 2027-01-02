package com.shangin.fractal.ui;

import javafx.application.Platform;

import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** A form with one field whose parser waits for the test. It rejects the text "bad". */
final class SlowParameterForm {
    static final String ERROR = "Rejected";
    final AtomicInteger parses = new AtomicInteger();
    private final AtomicInteger parsesOnFxThread = new AtomicInteger();
    private final Semaphore started = new Semaphore(0), allowed = new Semaphore(0);
    final TextParameterForm<String> form = new TextParameterForm<>("Slow", "Hint", List.of("Text"),
            List.of("slow-text"), ERROR, "default", List::of,
            drafts -> drafts.getFirst().isEmpty() ? 1 : 0, this::parse, 1);

    private String parse(List<String> drafts) {
        parses.incrementAndGet();
        if (Platform.isFxApplicationThread()) {
            parsesOnFxThread.incrementAndGet();
            return drafts.getFirst();
        }
        started.release();
        allowed.acquireUninterruptibly();
        if (drafts.getFirst().equals("bad")) throw new IllegalArgumentException("bad");
        return drafts.getFirst();
    }

    void awaitParse() throws Exception {
        assertTrue(started.tryAcquire(10, TimeUnit.SECONDS), "The parser did not start");
    }

    void finishParse() {
        allowed.release();
    }

    void assertParsedInBackground(int expected) {
        assertEquals(0, parsesOnFxThread.get(), "Parses on the JavaFX thread");
        assertEquals(expected, parses.get(), "Parses");
    }
}
