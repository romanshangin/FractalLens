package com.shangin.fractal.ui;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Both editors must stay responsive while a form parses its drafts, and apply that result. */
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
class TextParameterCheckFxTest {
    private final SlowParameterForm slow = new SlowParameterForm();
    private final List<String> applied = new ArrayList<>();
    private Stage owner;

    @BeforeAll static void start() throws Exception {
        var ready = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); ready.countDown(); });
        assertTrue(ready.await(10, TimeUnit.SECONDS));
    }

    @AfterAll static void stop() { Platform.exit(); }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!fx(condition)) {
            assertTrue(System.nanoTime() < deadline, "Expected state did not appear");
            Thread.sleep(5);
        }
    }

    @BeforeEach void showOwner() throws Exception {
        owner = fx(() -> {
            var stage = new Stage();
            stage.setScene(new Scene(new StackPane(), 640, 440));
            stage.show();
            return stage;
        });
    }

    @AfterEach void closeOwner() throws Exception {
        for (int i = 0; i < 10; i++) slow.finishParse();
        fx(() -> { FractalDialogs.close(owner); owner.close(); return null; });
    }

    /** What a user does in either presentation. */
    private interface Editor {
        /** Replaces the text and reports the edit, as typing does. */
        void type(String text) throws Exception;
        void apply() throws Exception;
        void reset() throws Exception;
        void cancel() throws Exception;
        boolean open() throws Exception;
        boolean errorVisible() throws Exception;
    }

    private Editor editor(boolean nativeSheet) throws Exception {
        if (nativeSheet) {
            boolean available = fx(MacTextParameterSheet::isAvailable);
            Assumptions.assumeTrue(available, "AppKit bridge");
            var sheet = fx(() -> MacTextParameterSheet.show(owner, slow.form, "start", applied::add));
            return new Editor() {
                @Override public void type(String text) throws Exception {
                    AppKitParameterProbe.setText(AppKitParameterProbe.textField(sheet, 0), text);
                    AppKitParameterProbe.action(sheet, "controlTextDidChange");
                }
                @Override public void apply() throws Exception { AppKitParameterProbe.action(sheet, "apply"); }
                @Override public void reset() throws Exception { AppKitParameterProbe.action(sheet, "resetChoices"); }
                @Override public void cancel() throws Exception { AppKitParameterProbe.action(sheet, "cancel"); }
                @Override public boolean open() { return sheet.isOpen(); }
                @Override public boolean errorVisible() throws Exception {
                    return !AppKitParameterProbe.hidden(AppKitParameterProbe.field(sheet, "error"));
                }
            };
        }
        Dialog<String> dialog = fx(() -> FractalDialogs.textParametersDialog(owner, slow.form, "start"));
        fx(() -> {
            dialog.setOnHidden(event -> { if (dialog.getResult() != null) applied.add(dialog.getResult()); });
            dialog.show();
            return null;
        });
        var input = (TextField) dialog.getDialogPane().lookup("#slow-text");
        return new Editor() {
            private void press(String title) {
                var pane = dialog.getDialogPane();
                for (ButtonType type : pane.getButtonTypes()) {
                    if (type.getText().equals(title)) ((Button) pane.lookupButton(type)).fire();
                }
            }
            @Override public void type(String text) { input.setText(text); }
            @Override public void apply() { press("Apply"); }
            @Override public void reset() { press("Reset to Defaults"); }
            @Override public void cancel() { press(ButtonType.CANCEL.getText()); }
            @Override public boolean open() { return dialog.isShowing(); }
            @Override public boolean errorVisible() { return SlowParameterForm.ERROR.equals(input.getAccessibleHelp()); }
        };
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void appliesTheParsedResultWithoutBlockingOrParsingAgain(boolean nativeSheet) throws Exception {
        Editor editor = editor(nativeSheet);
        fx(() -> { editor.type("good"); editor.apply(); editor.apply(); return null; });
        slow.awaitParse();
        // This runs on the JavaFX thread although the parser has not finished.
        assertTrue(fx(editor::open));
        assertFalse(fx(editor::errorVisible));
        assertEquals(List.of(), fx(() -> List.copyOf(applied)));
        slow.finishParse();
        await(() -> !editor.open() && !applied.isEmpty());
        assertEquals(List.of("good"), fx(() -> List.copyOf(applied)));
        slow.assertParsedInBackground(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void showsARejectionAndAcceptsTheCorrection(boolean nativeSheet) throws Exception {
        Editor editor = editor(nativeSheet);
        fx(() -> { editor.type("bad"); editor.apply(); return null; });
        slow.finishParse();
        await(editor::errorVisible);
        fx(() -> { editor.apply(); return null; });
        assertTrue(fx(editor::open));
        slow.assertParsedInBackground(1);
        fx(() -> { editor.type("good"); return null; });
        assertFalse(fx(editor::errorVisible), "An edit that passes the quick rules hides the error");
        slow.assertParsedInBackground(1);
        fx(() -> { editor.apply(); return null; });
        slow.finishParse();
        await(() -> !editor.open() && !applied.isEmpty());
        assertEquals(List.of("good"), fx(() -> List.copyOf(applied)));
        slow.assertParsedInBackground(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void editsResetAndCancelDiscardARunningParse(boolean nativeSheet) throws Exception {
        Editor editor = editor(nativeSheet);
        fx(() -> { editor.type("first"); editor.apply(); editor.type("second"); return null; });
        slow.awaitParse();
        fx(() -> { editor.apply(); editor.reset(); return null; });
        slow.awaitParse();
        slow.finishParse();
        slow.finishParse();
        awaitParsersToReport();
        assertTrue(fx(editor::open), "Only the drafts that Apply saw may be applied");
        assertFalse(fx(editor::errorVisible));

        // The drafts are the defaults already, so Reset to Defaults changes no text.
        fx(() -> { editor.apply(); return null; });
        slow.awaitParse();
        fx(() -> { editor.reset(); return null; });
        slow.finishParse();
        awaitParsersToReport();
        assertTrue(fx(editor::open), "Reset withdraws an Apply of the defaults");

        fx(() -> { editor.type("bad"); editor.apply(); return null; });
        slow.awaitParse();
        fx(() -> { editor.cancel(); return null; });
        slow.finishParse();
        await(() -> !editor.open());
        awaitParsersToReport();
        assertEquals(List.of(), fx(() -> List.copyOf(applied)));
        slow.assertParsedInBackground(4);
    }

    /** Waits until the parser threads have queued their results and the JavaFX thread has handled them. */
    private static void awaitParsersToReport() throws Exception {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().equals("parameter-check")) thread.join(10_000);
        }
        fx(() -> null);
    }
}
