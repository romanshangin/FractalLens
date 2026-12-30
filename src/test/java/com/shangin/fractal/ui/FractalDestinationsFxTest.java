package com.shangin.fractal.ui;

import com.shangin.fractal.app.BookmarkStore;
import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.*;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.FractalScene;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Menu;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
@Tag("parallel-desktop")
class FractalDestinationsFxTest {
    @org.junit.jupiter.api.io.TempDir
    java.nio.file.Path temporaryDirectory;

    @Test void menuChangesWithFormulaAndNavigatesEveryBookmark() throws Exception {
        var ready = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); ready.countDown(); });
        assertTrue(ready.await(10, TimeUnit.SECONDS));
        var initialized = new CountDownLatch(1);
        var stageRef = new AtomicReference<Stage>();
        var viewRef = new AtomicReference<FractalView>();
        var menuRef = new AtomicReference<MainMenuBar>();
        try {
            var setup = new FutureTask<Void>(() -> {
                var stage = new Stage();
                var palette = PalettePreset.values()[0];
                var view = new FractalView(FractalPreset.MANDELBROT, palette, false);
                stageRef.set(stage); viewRef.set(view);
                var menu = new MainMenuBar(stage, view, FractalScene.create(FractalPreset.MANDELBROT, palette),
                        () -> {}, new BookmarkStore(temporaryDirectory.resolve("bookmarks")));
                menuRef.set(menu);
                view.setOnRenderingChanged(active -> { if (!active) initialized.countDown(); });
                var root = new BorderPane(view); root.setTop(menu);
                stage.setScene(new Scene(root, 480, 320));
                stage.show();
                return null;
            });
            Platform.runLater(setup); setup.get(10, TimeUnit.SECONDS);
            assertTrue(initialized.await(20, TimeUnit.SECONDS));
            var task = new FutureTask<Void>(() -> {
                var stage = stageRef.get();
                var view = viewRef.get();
                var menu = menuRef.get();
                try {
                    var actual = new AtomicReference<Viewport>();
                    view.setOnViewportChanged(actual::set);
                    Menu go = menu.getMenus().stream().filter(m -> m.getText().equals("Go to")).findFirst().orElseThrow();
                    Menu fractal = menu.getMenus().stream().filter(m -> m.getText().equals("Fractal")).findFirst().orElseThrow();
                    for (var preset : FractalPreset.values()) {
                        assertEquals(preset.toString(), fractal.getItems().get(preset.ordinal()).getText());
                        fractal.getItems().get(preset.ordinal()).fire();
                        assertEquals(preset, view.sceneSnapshot().fractal());
                        var destinations = FractalDestination.forPreset(preset);
                        // The gallery command and its separator precede the fractal's destinations.
                        assertEquals(SceneGalleryWindow.MENU_TITLE, go.getItems().get(0).getText());
                        assertInstanceOf(javafx.scene.control.SeparatorMenuItem.class, go.getItems().get(1));
                        assertEquals(destinations.size() + 2, go.getItems().size());
                        for (int i = 0; i < destinations.size(); i++) {
                            assertEquals(destinations.get(i).name(), go.getItems().get(i + 2).getText());
                            go.getItems().get(i + 2).fire();
                            assertEquals(destinations.get(i).viewport(), actual.get());
                        }
                        view.resetView();
                        assertEquals(preset.defaultViewport().center(), actual.get().center());
                    }
                } finally { view.close(); stage.close(); }
                return null;
            });
            Platform.runLater(task);
            task.get(30, TimeUnit.SECONDS);
        } finally { Platform.exit(); }
    }
}
