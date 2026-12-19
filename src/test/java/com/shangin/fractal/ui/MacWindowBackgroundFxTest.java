package com.shangin.fractal.ui;

import com.shangin.fractal.app.LastSessionStore;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The native content background shows beside the last frame while a resized window is redrawn. */
@EnabledOnOs(OS.MAC)
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
class MacWindowBackgroundFxTest {
    private static final int BLACK = 0xff000000;

    @TempDir
    Path directory;

    @BeforeAll static void start() throws Exception {
        var ready = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); ready.countDown(); });
        assertTrue(ready.await(10, TimeUnit.SECONDS));
    }

    @AfterAll static void stop() { Platform.exit(); }

    private static <T> T fx(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }

    @Test void mainWindowKeepsABlackContentBackgroundWhenResizedAndShownAgain() throws Exception {
        assertTrue(MacContextMenu.isAvailable(), "The AppKit bridge must load in this environment");
        Stage stage = fx(Stage::new);
        MainView main = fx(() -> new MainView(stage, new LastSessionStore(directory.resolve("session.json"))));
        try {
            fx(() -> { stage.setScene(new Scene(main, 640, 440)); return null; });
            for (int showing = 0; showing < 2; showing++) {
                fx(() -> { stage.show(); return null; });
                assertEquals(BLACK, fx(() -> MacContextMenu.contentBackground(stage)), "after show");
                fx(() -> { stage.setWidth(760); stage.setHeight(520); return null; });
                assertEquals(BLACK, fx(() -> MacContextMenu.contentBackground(stage)), "after resize");
                fx(() -> { stage.hide(); return null; });
            }
        } finally {
            fx(() -> { main.close(); stage.close(); return null; });
        }
    }
}
