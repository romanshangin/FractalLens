package com.shangin.fractal.ui;

import com.shangin.fractal.app.FractalFxApplication;
import com.shangin.fractal.app.FractalLauncher;
import com.shangin.fractal.app.LastSessionStore;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import javafx.animation.AnimationTimer;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Exercise implicit exit with the real application lifecycle and isolated session data. */
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
@Tag("parallel-desktop")
public class JuliaProjectRestartFxTest {
    @Test void closingTheLastWindowPublishesTheDraftBeforeRestart(@TempDir Path home) throws Exception {
        launch(JuliaProjectRestartFxTest.class, home, 30, "write");
        launch(JuliaProjectRestartFxTest.class, home, 30, "read");
    }

    /** Runs {@code main} in a new JVM whose session data lives in {@code home}. The first argument names the run. */
    static void launch(Class<?> main, Path home, int seconds, String... arguments) throws Exception {
        String mode = arguments[0];
        Path log = home.resolve(mode + ".log");
        String module = main.getModule().getName();
        var line = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.home=" + home, "-Djavafx.cachedir=" + home.resolve(mode + "-cache"),
                "-Dfractal.gpu.enabled=false", "--module-path", System.getProperty("jdk.module.path"),
                "--patch-module", module + "=target/test-classes", "-cp", System.getProperty("java.class.path"),
                "--add-reads", module + "=ALL-UNNAMED", "--enable-native-access=" + module + ",javafx.graphics"));
        // The native macOS integration needs the same JavaFX module exports as this process.
        ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(argument -> argument.startsWith("--add-exports=")).forEach(line::add);
        if (OS.MAC.isCurrentOs()) {
            // The build passes these only with the native bridge, but the application menu needs them without it too.
            line.addAll(List.of("--add-exports=javafx.graphics/com.sun.glass.ui=" + module,
                    "--add-opens=javafx.graphics/com.sun.glass.ui.mac=" + module));
        }
        line.addAll(List.of("-m", module + "/" + main.getName()));
        line.addAll(List.of(arguments));
        var command = new ProcessBuilder(line);
        for (String variable : List.of("LOCALAPPDATA", "XDG_STATE_HOME", "XDG_CACHE_HOME")) {
            command.environment().put(variable, home.toString());
        }
        Process child = command.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(child.waitFor(seconds, TimeUnit.SECONDS),
                    () -> "Application did not exit after closing its last window\n" + read(log));
            assertEquals(0, child.exitValue(), Files.readString(log));
            assertTrue(Files.readString(log).contains("Exercise completed: " + mode), Files.readString(log));
            assertFalse(Files.readString(log).contains("Exception in thread"), Files.readString(log));
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly();
                child.waitFor(10, TimeUnit.SECONDS);
            }
        }
    }

    private static String read(Path log) {
        try {
            return Files.readString(log);
        } catch (IOException unreadable) {
            return unreadable.toString();
        }
    }

    public static void main(String[] args) throws Exception {
        if (args[0].equals("write")) {
            LastSessionStore.systemDefault().save(FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE));
        }
        FractalLauncher.launch(RestartApplication.class, args);
        if (RestartApplication.failure != null) throw new AssertionError(RestartApplication.failure);
    }

    public static final class RestartApplication extends FractalFxApplication {
        private static volatile Throwable failure;

        @Override public void start(Stage stage) {
            super.start(stage);
            var root = (MainView) stage.getScene().getRoot();
            var view = (FractalView) ((StackPane) root.getCenter()).getChildren().getFirst();
            new AnimationTimer() {
                @Override public void handle(long now) {
                    if (!view.isLatencyIdle() || !view.hasExportableFrame()) return;
                    stop();
                    try {
                        exercise(root, view, stage);
                        System.out.println("Exercise completed: " + getParameters().getRaw().getFirst());
                    } catch (Throwable error) {
                        failure = error;
                    } finally {
                        stage.close();
                    }
                }
            }.start();
        }

        private void exercise(MainView root, FractalView view, Stage stage) throws IOException {
            var export = view.juliaVideoExport(stage);
            var path = view.juliaVideoPathDraft();
            var point = new JuliaParameters(-0.62, 0.38);
            if (getParameters().getRaw().getFirst().equals("write")) {
                ((MainMenuBar) root.getTop()).getMenus().stream().flatMap(menu -> menu.getItems().stream())
                        .filter(item -> JuliaExplorer.TITLE.equals(item.getText())).findFirst().orElseThrow().fire();
                var explorer = Window.getWindows().stream().filter(JuliaExplorer.class::isInstance)
                        .findFirst().orElseThrow();
                ((ToggleButton) explorer.getScene().lookup("#julia-mode-path")).fire();
                path.add(point);
                path.editCoordinates("1e-", "0.38");
                path.setDuration("7.25");
            } else {
                var file = LastSessionStore.systemDefault().path().resolveSibling("last-julia.fljp");
                export.restoreProject(JuliaVideoProject.read(file));
                assertEquals(List.of(point), path.points());
                assertEquals("1e-", path.edit().real());
                assertEquals("7.25", path.duration());
            }
        }
    }
}
