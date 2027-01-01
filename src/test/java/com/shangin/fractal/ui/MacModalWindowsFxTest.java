package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.ColorStop;
import com.shangin.fractal.export.JuliaVideoMp4Export;
import com.shangin.fractal.gpu.FakeJuliaPreviewRuntime;
import com.shangin.fractal.render.RenderTarget;
import com.shangin.fractal.scene.AntialiasSettings;
import com.shangin.fractal.scene.InteractiveRenderMode;
import com.shangin.fractal.scene.IterationSettings;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.LyapunovParameters;
import com.shangin.fractal.scene.WidePreviewSettings;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Modality;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.MAC)
@EnabledIfSystemProperty(named = "fractal.fx.tests", matches = "true")
class MacModalWindowsFxTest {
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
    @BeforeEach void showOwner() throws Exception {
        owner = fx(() -> {
            assertTrue(MacParameterSheet.isAvailable());
            var stage = new Stage();
            stage.setScene(new Scene(new StackPane(), 640, 440));
            stage.show();
            return stage;
        });
    }
    @AfterEach void close() throws Exception {
        fx(() -> { FractalDialogs.close(owner); owner.close(); return null; });
    }

    private record VideoLayout(double height, double rowDistance) {}

    private static VideoLayout videoLayout(MacJuliaVideoSheet sheet) throws Exception {
        return fx(() -> {
            var panel = AppKitParameterProbe.field(sheet, "panel");
            // New rows grow the content at once, but AppKit resizes the window in its next display cycle.
            // Run that pending window layout here: this action can come before the display cycle.
            AppKitMenuProbe.message(panel, "layoutIfNeeded", null);
            var format = AppKitParameterProbe.screenFrame(AppKitParameterProbe.choice(sheet, 0));
            var duration = AppKitParameterProbe.screenFrame(AppKitParameterProbe.textField(sheet, 0));
            return new VideoLayout(AppKitParameterProbe.screenFrame(panel).height(),
                    Math.abs(format.y() - duration.y()));
        });
    }

    @ParameterizedTest
    @CsvSource({"NSAppearanceNameAqua, false", "NSAppearanceNameAqua, true",
            "NSAppearanceNameDarkAqua, false", "NSAppearanceNameDarkAqua, true"})
    void videoSheetShrinksAfterHidingCompression(String appearance, boolean switchToGif) throws Exception {
        var sheet = fx(() -> MacJuliaVideoSheet.show(owner, JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform()),
                new JuliaVideoExportSettings.Form(JuliaVideoExportSettings.Draft.MP4),
                JuliaVideoExportSettings.HINT, null, ignored -> {}));
        try {
            fx(() -> { AppKitParameterProbe.appearance(sheet, appearance); return null; });
            var initial = videoLayout(sheet);
            assertTrue(initial.rowDistance() > 0, initial::toString);
            var advanced = fx(() -> AppKitParameterProbe.field(sheet, "videoAdvanced"));
            fx(() -> AppKitMenuProbe.message(advanced, "performClick:", null,
                    new MemoryLayout[]{ADDRESS}, MemorySegment.NULL));
            var expanded = videoLayout(sheet);
            assertTrue(expanded.height() > initial.height(), initial + " -> " + expanded);
            fx(() -> {
                if (switchToGif) {
                    AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 0), 0);
                    AppKitParameterProbe.action(sheet, "choiceChanged");
                } else {
                    AppKitMenuProbe.message(advanced, "performClick:", null,
                            new MemoryLayout[]{ADDRESS}, MemorySegment.NULL);
                }
                return null;
            });
            var compact = videoLayout(sheet);
            String trace = initial + " -> " + expanded + " -> " + compact;
            if (!switchToGif) assertEquals(initial.height(), compact.height(), 1.0, trace);
            assertAll(() -> assertTrue(compact.height() < expanded.height(), trace),
                    () -> assertEquals(initial.rowDistance(), compact.rowDistance(), 1.0, trace));
        } finally {
            fx(() -> { sheet.close(); return null; });
        }
    }

    private record RowLayout(double height, double firstGap, double secondGap) {
        void assertEvenRows() { assertEquals(secondGap, firstGap, 1.0, toString()); }
    }

    private static RowLayout lyapunovLayout(MacTextParameterSheet<?> sheet) throws Exception {
        return fx(() -> {
            var panel = AppKitParameterProbe.field(sheet, "panel");
            AppKitMenuProbe.message(panel, "layoutIfNeeded", null);
            var sequence = AppKitParameterProbe.screenFrame(AppKitParameterProbe.textField(sheet, 0));
            var warmup = AppKitParameterProbe.screenFrame(AppKitParameterProbe.textField(sheet, 1));
            var measured = AppKitParameterProbe.screenFrame(AppKitParameterProbe.textField(sheet, 2));
            return new RowLayout(AppKitParameterProbe.screenFrame(panel).height(),
                    Math.abs(sequence.y() - warmup.y()), Math.abs(warmup.y() - measured.y()));
        });
    }

    @Test void lyapunovSheetKeepsEvenRowsAroundTheError() throws Exception {
        var sheet = fx(() -> MacTextParameterSheet.show(owner, LyapunovParameterInput.FORM,
                LyapunovParameters.DEFAULT, ignored -> {}));
        try {
            var initial = lyapunovLayout(sheet);
            initial.assertEvenRows();
            for (String recovery : List.of("resetChoices", "choiceChanged")) {
                fx(() -> {
                    AppKitParameterProbe.setText(AppKitParameterProbe.textField(sheet, 0), "ABC");
                    AppKitParameterProbe.action(sheet, "apply");
                    return null;
                });
                var invalid = lyapunovLayout(sheet);
                invalid.assertEvenRows();
                assertTrue(invalid.height() > initial.height(), initial + " -> " + invalid);
                fx(() -> {
                    AppKitParameterProbe.setText(AppKitParameterProbe.textField(sheet, 0), "AB");
                    AppKitParameterProbe.action(sheet, recovery);
                    return null;
                });
                var recovered = lyapunovLayout(sheet);
                recovered.assertEvenRows();
                assertEquals(initial.height(), recovered.height(), 1.0, recovery);
            }
        } finally {
            fx(() -> { sheet.close(); return null; });
        }
    }

    @Test void juliaVideoSheetEnablesCompressionAndKeepsInvalidBitrate() throws Exception {
        assertEquals("", JuliaVideoMp4Export.unavailableReason());
        var result = new CompletableFuture<JuliaVideoExportSettings.Draft>();
        var sheet = fx(() -> MacJuliaVideoSheet.show(owner, JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform()),
                new JuliaVideoExportSettings.Form(JuliaVideoExportSettings.Draft.DEFAULT), JuliaVideoExportSettings.HINT, null, result::complete));
        try {
            fx(() -> {
                var format = AppKitParameterProbe.choice(sheet, 0);
                var codec = AppKitParameterProbe.choice(sheet, 9);
                var bitrate = AppKitParameterProbe.textField(sheet, 7);
                assertFalse(AppKitParameterProbe.enabled(codec));
                assertFalse(AppKitParameterProbe.enabled(bitrate));
                assertEquals(1, AppKitParameterProbe.selectedIndex(format));
                var advanced = AppKitParameterProbe.field(sheet, "videoAdvanced");
                AppKitMenuProbe.message(advanced, "performClick:", null, new MemoryLayout[]{ADDRESS}, MemorySegment.NULL);
                AppKitParameterProbe.action(sheet, "choiceChanged");
                assertTrue(AppKitParameterProbe.enabled(codec));
                assertTrue(AppKitParameterProbe.enabled(bitrate));
                AppKitParameterProbe.select(codec, 1);
                AppKitParameterProbe.text(sheet, "videoBitrate", "241");
                AppKitParameterProbe.select(format, 0);
                AppKitParameterProbe.action(sheet, "choiceChanged");
                assertTrue(AppKitParameterProbe.hidden(advanced));
                assertTrue(AppKitParameterProbe.text(sheet, "estimate").contains("100 frames"));
                AppKitParameterProbe.select(format, 1);
                AppKitParameterProbe.action(sheet, "choiceChanged");
                AppKitMenuProbe.message(advanced, "performClick:", null, new MemoryLayout[]{ADDRESS}, MemorySegment.NULL);
                AppKitParameterProbe.action(sheet, "apply");
                assertTrue(sheet.isOpen());
                assertTrue(AppKitParameterProbe.editing(bitrate));
                assertEquals("Enter an average bitrate from 1 to 240 Mbps.",
                        AppKitParameterProbe.text(sheet, "error"));
                AppKitParameterProbe.text(sheet, "videoBitrate", "12");
                AppKitParameterProbe.action(sheet, "apply");
                return null;
            });
            var draft = result.get(10, TimeUnit.SECONDS);
            assertTrue(draft.mp4());
            assertEquals(1, draft.codec());
            assertEquals(12_000_000, draft.averageBitrate());
        } finally {
            fx(() -> { sheet.close(); return null; });
        }
    }

    @Test void coordinatesApplySynchronouslyOnceAndKeepFailedDrafts() throws Exception {
        var editor = new RecordingCoordinateEditor(
                target -> target.zoom() == null || target.zoom().compareTo(new BigDecimal("1E40")) <= 0);
        var closed = new CompletableFuture<Void>();
        var sheet = fx(() -> {
            var opened = MacFormSheet.coordinates(owner, new CoordinateText("0", "0", "1E+30"),
                    FractalDialogs.coordinateHint(true), editor);
            opened.onClosed(() -> closed.complete(null));
            return opened;
        });
        String real = "-0.743643887037151000000000000000001";
        String imaginary = "0.131825904205330000000000000000002";
        fx(() -> {
            assertEquals("1E+30", AppKitParameterProbe.text(sheet, "third"));
            AppKitParameterProbe.text(sheet, "first", "NaN");
            AppKitParameterProbe.action(sheet, "apply");
            assertEquals("NaN", AppKitParameterProbe.text(sheet, "first"));
            assertTrue(AppKitParameterProbe.showing(sheet));
            AppKitParameterProbe.text(sheet, "first", real);
            AppKitParameterProbe.text(sheet, "second", imaginary);
            for (String invalid : List.of("0.5", "zoom", "1e41")) {
                AppKitParameterProbe.text(sheet, "third", invalid);
                AppKitParameterProbe.action(sheet, "apply");
                assertTrue(AppKitParameterProbe.showing(sheet), invalid);
                assertEquals(invalid, AppKitParameterProbe.text(sheet, "third"));
                assertEquals(FractalDialogs.COORDINATE_ERROR, AppKitParameterProbe.text(sheet, "error"));
            }
            assertTrue(editor.applied.isEmpty(), "A failed Go must not apply");
            AppKitParameterProbe.text(sheet, "third", "2.5e35");
            AppKitParameterProbe.action(sheet, "apply");
            // Native Apply returns only after Java applied the change on this thread.
            assertEquals(List.of(new CoordinateTarget(new BigDecimal(real), new BigDecimal(imaginary),
                    new BigDecimal("2.5e35"))), editor.applied);
            return null;
        });
        closed.get(10, TimeUnit.SECONDS);
        fx(() -> {
            assertFalse(sheet.isOpen());
            assertEquals(1, editor.applied.size(), "Completion must not apply again");
            assertFalse(editor.submittedOffFxThread);
            return null;
        });
    }

    @Test void unchangedCoordinatesCloseWithoutApplying() throws Exception {
        var editor = new RecordingCoordinateEditor(target -> false);
        var closed = new CompletableFuture<Void>();
        fx(() -> {
            var sheet = MacFormSheet.coordinates(owner, new CoordinateText("-0.75", "0", "0.965043839409"),
                    FractalDialogs.coordinateHint(false), editor);
            sheet.onClosed(() -> closed.complete(null));
            AppKitParameterProbe.action(sheet, "apply");
            return null;
        });
        closed.get(10, TimeUnit.SECONDS);
        fx(() -> {
            assertEquals(1, editor.submits);
            assertTrue(editor.applied.isEmpty());
            return null;
        });
    }

    @Test void nativeFieldsOwnStandardEditingShortcutsOnAnyLayout() throws Exception {
        long command = 1L << 20;
        long shift = 1L << 17;
        var editor = new RecordingCoordinateEditor(target -> true);
        fx(() -> {
            var sheet = MacFormSheet.coordinates(owner, new CoordinateText("-0.75", "0", "1"),
                    FractalDialogs.coordinateHint(false), editor);
            var copied = new javafx.scene.input.ClipboardContent();
            copied.putString("-0.743643887037151");
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(copied);
            AppKitMenuProbe.message(AppKitParameterProbe.field(sheet, "first"), "selectText:", null,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, java.lang.foreign.MemorySegment.NULL);
            // The JavaFX Edit menu must not receive these: it cannot edit AppKit fields.
            assertTrue(AppKitParameterProbe.keyEquivalent(sheet, "v", (short) 9, command));
            assertEquals("-0.743643887037151", AppKitParameterProbe.text(sheet, "first"));
            assertTrue(AppKitParameterProbe.keyEquivalent(sheet, "z", (short) 6, command));
            assertEquals("-0.75", AppKitParameterProbe.text(sheet, "first"));
            assertTrue(AppKitParameterProbe.keyEquivalent(sheet, "z", (short) 6, command | shift));
            assertEquals("-0.743643887037151", AppKitParameterProbe.text(sheet, "first"));
            // Russian layout: Command+Ф selects all and Command+М pastes, by key position.
            copied.putString("0.25");
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(copied);
            assertTrue(AppKitParameterProbe.keyEquivalent(sheet, "ф", (short) 0, command));
            assertTrue(AppKitParameterProbe.keyEquivalent(sheet, "м", (short) 9, command));
            assertEquals("0.25", AppKitParameterProbe.text(sheet, "first"));
            // Other shortcuts keep their normal route.
            assertFalse(AppKitParameterProbe.keyEquivalent(sheet, "q", (short) 12, command | shift));
            assertTrue(AppKitParameterProbe.showing(sheet));
            assertTrue(editor.applied.isEmpty());
            sheet.close();
            return null;
        });
    }

    @Test void exportValidatesDraftsAndDiscardsResultAfterOwnerClosure() throws Exception {
        var applied = new AtomicInteger();
        fx(() -> {
            var sheet = MacFormSheet.export(owner, new RenderTarget(640, 440), ignored -> applied.incrementAndGet());
            for (String appearance : List.of("NSAppearanceNameAqua", "NSAppearanceNameDarkAqua")) {
                AppKitParameterProbe.appearance(sheet, appearance);
                for (String invalid : List.of("1", "2.5", "2147483648", "1000000000")) {
                    AppKitParameterProbe.text(sheet, "first", invalid);
                    AppKitParameterProbe.action(sheet, "apply");
                    assertTrue(AppKitParameterProbe.showing(sheet));
                    assertEquals(invalid, AppKitParameterProbe.text(sheet, "first"));
                }
            }
            AppKitParameterProbe.text(sheet, "first", "800");
            AppKitParameterProbe.action(sheet, "apply");
            owner.close();
            sheet.close();
            sheet.close();
            return null;
        });
        fx(() -> { assertEquals(0, applied.get()); return null; });
    }

    @Test void exportSelectsTheInvalidFieldAndExportsTheCorrectedTarget() throws Exception {
        var result = new CompletableFuture<RenderTarget>();
        var sheet = fx(() -> MacFormSheet.export(owner, new RenderTarget(640, 440), result::complete));
        fx(() -> {
            var width = AppKitParameterProbe.field(sheet, "first");
            var height = AppKitParameterProbe.field(sheet, "second");
            var error = AppKitParameterProbe.field(sheet, "error");
            assertEquals("PNG size: up to about 1.1 MiB before compression. The saved file depends on image detail.",
                    AppKitParameterProbe.text(sheet, "estimate"));
            AppKitParameterProbe.text(sheet, "first", "1");
            AppKitParameterProbe.action(sheet, "apply");
            assertTrue(AppKitParameterProbe.showing(sheet));
            assertFalse(AppKitParameterProbe.hidden(error));
            assertEquals(ExportTargetInput.ERROR, AppKitParameterProbe.stringValue(error));
            assertTrue(AppKitParameterProbe.editing(width), "Focus moves to the invalid width");
            assertFalse(AppKitParameterProbe.editing(height));
            // Typing replaces the whole draft only when the invalid draft is selected.
            AppKitParameterProbe.typeIntoEditor(width, "2147483647");
            assertEquals("2147483647", AppKitParameterProbe.stringValue(width));
            AppKitParameterProbe.text(sheet, "second", "2147483647");
            AppKitParameterProbe.action(sheet, "apply");
            assertTrue(AppKitParameterProbe.showing(sheet), "A target above the memory budget keeps the sheet open");
            assertEquals(ExportTargetInput.ERROR, AppKitParameterProbe.stringValue(error));
            assertTrue(AppKitParameterProbe.editing(height), "The combined size selects the height");
            assertEquals("2147483647", AppKitParameterProbe.stringValue(width));
            assertEquals(ExportTargetInput.ESTIMATE_UNAVAILABLE, AppKitParameterProbe.text(sheet, "estimate"));
            AppKitParameterProbe.typeIntoEditor(height, "41");
            assertEquals("41", AppKitParameterProbe.stringValue(height));
            AppKitParameterProbe.text(sheet, "first", "67");
            AppKitParameterProbe.action(sheet, "apply");
            return null;
        });
        assertEquals(new RenderTarget(67, 41), result.get(10, TimeUnit.SECONDS));
        fx(() -> { assertFalse(sheet.isOpen()); return null; });
    }

    @Test void exportCancelAfterAnErrorDiscardsTheDraft() throws Exception {
        var applied = new AtomicInteger();
        var closed = new CompletableFuture<Void>();
        fx(() -> {
            var sheet = MacFormSheet.export(owner, new RenderTarget(640, 440), ignored -> applied.incrementAndGet());
            sheet.onClosed(() -> closed.complete(null));
            AppKitParameterProbe.text(sheet, "second", "abc");
            AppKitParameterProbe.action(sheet, "apply");
            assertTrue(AppKitParameterProbe.showing(sheet));
            assertTrue(AppKitParameterProbe.editing(AppKitParameterProbe.field(sheet, "second")));
            AppKitParameterProbe.action(sheet, "cancel");
            return null;
        });
        closed.get(10, TimeUnit.SECONDS);
        fx(() -> {
            assertFalse(MacParameterSheet.hasOpenSheet(owner));
            assertEquals(0, applied.get());
            return null;
        });
    }

    @Test void paletteAddsRemovesValidatesAndPreservesArgb() throws Exception {
        var result = new CompletableFuture<PaletteEdit>();
        var initial = List.of(new ColorStop(0, 0x20804020), new ColorStop(1, 0xff123456));
        var sheet = fx(() -> MacPaletteSheet.show(owner, initial, 0xFF336699, result::complete));
        fx(() -> {
            assertArrayEquals(new double[]{128 / 255.0, 64 / 255.0, 32 / 255.0, 32 / 255.0},
                    AppKitParameterProbe.previewRgba(sheet, 0), 1 / 255.0,
                    "Native preview must preserve straight RGB and alpha for translucent stops");
            AppKitParameterProbe.action(sheet, "addStop");
            var positions = AppKitParameterProbe.field(sheet, "positions");
            assertEquals(3L, AppKitMenuProbe.message(positions, "count", JAVA_LONG));
            var first = (java.lang.foreign.MemorySegment) AppKitMenuProbe.message(positions, "firstObject", ADDRESS);
            AppKitParameterProbe.setText(first, "-0.1");
            AppKitParameterProbe.action(sheet, "apply");
            assertTrue(AppKitParameterProbe.showing(sheet));
            AppKitParameterProbe.setText(first, "0\n1");
            AppKitParameterProbe.action(sheet, "apply");
            assertTrue(AppKitParameterProbe.showing(sheet));
            AppKitParameterProbe.setText(first, "0.25");
            var remove = (java.lang.foreign.MemorySegment) AppKitMenuProbe.message(
                    AppKitParameterProbe.field(sheet, "removeButtons"), "lastObject", ADDRESS);
            AppKitMenuProbe.message(AppKitParameterProbe.session(sheet), "removeStop:", null,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, remove);
            assertEquals(2L, AppKitMenuProbe.message(positions, "count", JAVA_LONG));
            // The interior well drops alpha chosen in the shared color panel.
            AppKitParameterProbe.chooseColor(sheet, "interior", 32 / 255.0, 192 / 255.0, 64 / 255.0, 0.25);
            AppKitParameterProbe.action(sheet, "apply");
            return null;
        });
        assertEquals(new PaletteEdit(List.of(new ColorStop(0.25, initial.getFirst().color()), initial.getLast()),
                0xFF20C040), result.get(10, TimeUnit.SECONDS), "Apply returns the opaque interior color");
    }

    @Test void queuedErrorsAndCloseConfirmationUseNativeAlerts() throws Exception {
        var editor = fx(() -> MacFormSheet.export(owner, new RenderTarget(640, 440), ignored -> {}));
        fx(() -> {
            FractalDialogs.message(owner, "Render failed", "Try another view.");
            assertSame(editor, AppKitParameterProbe.activeSheet(owner));
            editor.close();
            return null;
        });
        fx(() -> null);
        fx(() -> {
            var alert = AppKitParameterProbe.activeSheet(owner);
            assertInstanceOf(MacNoticeSheet.class, alert);
            AppKitParameterProbe.clickAlert(alert, false);
            return null;
        });
        fx(() -> null);
        var result = new CompletableFuture<Boolean>();
        fx(() -> { FractalDialogs.confirmExportClose(owner, result::complete); return null; });
        fx(() -> {
            AppKitParameterProbe.clickAlert(AppKitParameterProbe.activeSheet(owner), true);
            return null;
        });
        assertTrue(result.get(10, TimeUnit.SECONDS));
    }

    @Test void settingsSelectStandardAndDeepZoomModesFromPopUpButtons() throws Exception {
        var result = new CompletableFuture<SettingsWindow.Values>();
        var current = new SettingsWindow.Values(new IterationSettings(420, 70),
                new AntialiasSettings(InteractiveRenderMode.REFINED, InteractiveRenderMode.BASE_ONLY), false);
        var sheet = fx(() -> MacSettingsSheet.show(owner, current,
                value -> { assertTrue(Platform.isFxApplicationThread()); result.complete(value); }));
        fx(() -> {
            assertTrue(MacParameterSheet.hasOpenSheet(owner));
            var standard = AppKitParameterProbe.choice(sheet, 0);
            var deep = AppKitParameterProbe.choice(sheet, 1);
            var wide = AppKitParameterProbe.choice(sheet, 2);
            assertEquals(SettingsWindow.index(InteractiveRenderMode.REFINED), AppKitParameterProbe.selectedIndex(standard));
            assertEquals(SettingsWindow.index(InteractiveRenderMode.BASE_ONLY), AppKitParameterProbe.selectedIndex(deep));
            assertEquals(0, AppKitParameterProbe.selectedIndex(wide));
            assertTrue(AppKitParameterProbe.enabled(deep), "The deep zoom mode is editable at any zoom");
            for (String appearance : List.of("NSAppearanceNameAqua", "NSAppearanceNameDarkAqua")) {
                AppKitParameterProbe.appearance(sheet, appearance);
            }
            AppKitParameterProbe.select(standard, SettingsWindow.index(InteractiveRenderMode.BASE_ONLY));
            AppKitParameterProbe.select(deep, SettingsWindow.index(InteractiveRenderMode.REFINED));
            AppKitParameterProbe.select(wide, 1);
            assertEquals(1, AppKitParameterProbe.selectedIndex(AppKitParameterProbe.choice(sheet, 3)));
            assertEquals(1, AppKitParameterProbe.selectedIndex(AppKitParameterProbe.choice(sheet, 4)));
            AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 3), 2);
            AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 4), 2);
            assertEquals("420", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 0)));
            assertEquals("70", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 1)));
            AppKitParameterProbe.setText(AppKitParameterProbe.textField(sheet, 1), "0");
            AppKitParameterProbe.alertKey(sheet, "\r", (short) 36);
            return null;
        });
        assertEquals(new SettingsWindow.Values(new IterationSettings(420, 0),
                new AntialiasSettings(InteractiveRenderMode.BASE_ONLY, InteractiveRenderMode.REFINED), true, 3.0, 4),
                result.get(10, TimeUnit.SECONDS));
        fx(() -> { assertFalse(sheet.isOpen()); return null; });
    }

    @Test void videoSheetValidatesTextAndDisablesFastGpuDraft() throws Exception {
        var result = new CompletableFuture<JuliaVideoExportSettings.Draft>();
        var job = JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform());
        var framing = fx(() -> new JuliaVideoFraming(() -> 601, () -> 401));
        var sheet = fx(() -> MacJuliaVideoSheet.show(owner, job, new JuliaVideoExportSettings.Form(JuliaVideoExportSettings.Draft.GIF),
                JuliaVideoExportSettings.HINT, framing, result::complete));
        fx(() -> {
            assertTrue(framing.isVisible());
            var quality = AppKitParameterProbe.choice(sheet, 3);
            var fastGpuDraft = (MemorySegment) AppKitMenuProbe.message(quality, "itemAtIndex:",
                    ADDRESS, new MemoryLayout[]{JAVA_LONG}, 2L);
            assertFalse(AppKitParameterProbe.enabled(fastGpuDraft));
            assertFalse(AppKitParameterProbe.enabled(AppKitParameterProbe.choice(sheet, 4)));
            var duration = AppKitParameterProbe.textField(sheet, 0);
            AppKitParameterProbe.setText(duration, "0");
            for (String appearance : List.of("NSAppearanceNameAqua", "NSAppearanceNameDarkAqua")) {
                AppKitParameterProbe.appearance(sheet, appearance);
                AppKitParameterProbe.action(sheet, "apply");
                assertTrue(AppKitParameterProbe.showing(sheet));
                assertTrue(AppKitParameterProbe.editing(duration));
                assertEquals("0", AppKitParameterProbe.stringValue(duration));
                assertTrue(AppKitParameterProbe.text(sheet, "error").contains("duration"));
            }
            AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 2), 5);
            AppKitParameterProbe.action(sheet, "choiceChanged");
            AppKitParameterProbe.typeIntoEditor(duration, "1.05");
            assertTrue(AppKitParameterProbe.text(sheet, "estimate").contains("32 frames · 1.07 seconds"));
            AppKitParameterProbe.alertKey(sheet, "\r", (short) 36);
            return null;
        });
        assertEquals("1.05", result.get(10, TimeUnit.SECONDS).duration());
        assertFalse(fx(framing::isVisible));
    }

    @Test void videoSheetOffersFastGpuDraftWithAGpuAndEnablesItsBrightPointChoice() throws Exception {
        var result = new CompletableFuture<JuliaVideoExportSettings.Draft>();
        var job = JuliaVideoExportFxTest.job(JuliaVideoTiming.uniform(),
                JuliaVideoExportFxTest.fakeGpu(new FakeJuliaPreviewRuntime()));
        var sheet = fx(() -> MacJuliaVideoSheet.show(owner, job, new JuliaVideoExportSettings.Form(JuliaVideoExportSettings.Draft.GIF),
                JuliaVideoExportSettings.HINT, null, result::complete));
        fx(() -> {
            var quality = AppKitParameterProbe.choice(sheet, 3);
            var brightPoints = AppKitParameterProbe.choice(sheet, 4);
            var fastGpuDraft = (MemorySegment) AppKitMenuProbe.message(quality, "itemAtIndex:",
                    ADDRESS, new MemoryLayout[]{JAVA_LONG}, 2L);
            assertTrue(AppKitParameterProbe.enabled(fastGpuDraft));
            assertFalse(AppKitParameterProbe.enabled(brightPoints));
            AppKitParameterProbe.select(quality, 2);
            AppKitParameterProbe.action(sheet, "choiceChanged");
            assertTrue(AppKitParameterProbe.enabled(brightPoints));
            assertTrue(AppKitParameterProbe.text(sheet, "estimate").contains("Approximate GPU draft"));
            AppKitParameterProbe.select(brightPoints, 1);
            AppKitParameterProbe.action(sheet, "apply");
            return null;
        });
        var draft = result.get(10, TimeUnit.SECONDS);
        assertTrue(draft.fastGpuDraft());
        assertEquals(1, draft.brightPoints());
    }

    @Test void settingsTabStopsAreOnlyControls() throws Exception {
        var sheet = fx(() -> MacSettingsSheet.show(owner, SettingsWindow.Values.defaults(), ignored -> {}));
        fx(() -> {
            // A clicked selectable label keeps keyboard focus, so Tab would select its text instead of moving
            // between the pop-up buttons and buttons.
            assertEquals(List.of(), AppKitParameterProbe.selectableTexts(sheet));
            AppKitParameterProbe.action(sheet, "cancel");
            return null;
        });
    }

    @Test void settingsFocusTheBaseIterationsFieldAfterOpeningAndReset() throws Exception {
        var sheet = fx(() -> MacSettingsSheet.show(owner, SettingsWindow.Values.defaults(), ignored -> {}));
        fx(() -> {
            // Text fields are key views regardless of the macOS Keyboard navigation setting.
            var base = AppKitParameterProbe.textField(sheet, 0);
            assertTrue(AppKitParameterProbe.editing(base));
            AppKitParameterProbe.action(sheet, "resetChoices");
            assertTrue(AppKitParameterProbe.editing(base));
            AppKitParameterProbe.action(sheet, "cancel");
            return null;
        });
    }

    @Test void settingsKeepInvalidIterationDraftsOpenUntilCorrected() throws Exception {
        var result = new CompletableFuture<SettingsWindow.Values>();
        var current = new SettingsWindow.Values(new IterationSettings(420, 70),
                new AntialiasSettings(InteractiveRenderMode.FAST, InteractiveRenderMode.BASE_ONLY), false);
        var sheet = fx(() -> MacSettingsSheet.show(owner, current, result::complete));
        fx(() -> {
            var base = AppKitParameterProbe.textField(sheet, 0);
            var zoom = AppKitParameterProbe.textField(sheet, 1);
            var error = AppKitParameterProbe.field(sheet, "error");
            assertTrue(AppKitParameterProbe.hidden(error));
            AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 0), SettingsWindow.index(InteractiveRenderMode.REFINED));
            AppKitParameterProbe.setText(zoom, "-1");
            for (String appearance : List.of("NSAppearanceNameAqua", "NSAppearanceNameDarkAqua")) {
                AppKitParameterProbe.appearance(sheet, appearance);
                AppKitParameterProbe.action(sheet, "apply");
                assertTrue(sheet.isOpen(), "An invalid draft keeps the sheet open");
                assertTrue(AppKitParameterProbe.showing(sheet));
                assertFalse(AppKitParameterProbe.hidden(error));
                assertEquals(SettingsWindow.ITERATION_ERROR, AppKitParameterProbe.stringValue(error));
                assertTrue(AppKitParameterProbe.editing(zoom), "Focus moves to the invalid field");
                assertEquals("-1", AppKitParameterProbe.stringValue(zoom));
                assertEquals(SettingsWindow.index(InteractiveRenderMode.REFINED),
                        AppKitParameterProbe.selectedIndex(AppKitParameterProbe.choice(sheet, 0)));
            }
            AppKitParameterProbe.setText(zoom, "70");
            AppKitParameterProbe.setText(base, "abc");
            AppKitParameterProbe.action(sheet, "apply");
            assertTrue(sheet.isOpen());
            assertTrue(AppKitParameterProbe.editing(base));
            AppKitParameterProbe.action(sheet, "resetChoices");
            assertTrue(AppKitParameterProbe.hidden(error), "Reset clears the error with the drafts");
            assertEquals("300", AppKitParameterProbe.stringValue(base));
            assertEquals("50", AppKitParameterProbe.stringValue(zoom));
            AppKitParameterProbe.setText(base, "640");
            AppKitParameterProbe.action(sheet, "apply");
            return null;
        });
        // Reset restored every draft to its default before the base iterations were edited.
        assertEquals(new SettingsWindow.Values(new IterationSettings(640, 50), new AntialiasSettings(),
                WidePreviewSettings.DEFAULT.enabled()), result.get(10, TimeUnit.SECONDS));
        fx(() -> { assertFalse(sheet.isOpen()); return null; });
    }

    @Test void settingsResetToDefaultsChangesOnlyTheDraft() throws Exception {
        var result = new CompletableFuture<SettingsWindow.Values>();
        var sheet = fx(() -> MacSettingsSheet.show(owner, new SettingsWindow.Values(new IterationSettings(420, 70),
                new AntialiasSettings(InteractiveRenderMode.FAST, InteractiveRenderMode.REFINED),
                !WidePreviewSettings.DEFAULT.enabled(), 4.0, 2), result::complete));
        fx(() -> {
            AppKitParameterProbe.action(sheet, "resetChoices");
            assertTrue(sheet.isOpen(), "Reset must not close the sheet");
            assertFalse(result.isDone());
            assertEquals(SettingsWindow.index(InteractiveRenderMode.REFINED),
                    AppKitParameterProbe.selectedIndex(AppKitParameterProbe.choice(sheet, 0)));
            assertEquals(SettingsWindow.index(InteractiveRenderMode.BASE_ONLY),
                    AppKitParameterProbe.selectedIndex(AppKitParameterProbe.choice(sheet, 1)));
            assertEquals(WidePreviewSettings.DEFAULT.enabled() ? 1 : 0,
                    AppKitParameterProbe.selectedIndex(AppKitParameterProbe.choice(sheet, 2)));
            assertEquals("300", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 0)));
            assertEquals("50", AppKitParameterProbe.stringValue(AppKitParameterProbe.textField(sheet, 1)));
            AppKitParameterProbe.action(sheet, "apply");
            return null;
        });
        assertEquals(SettingsWindow.Values.defaults(), result.get(10, TimeUnit.SECONDS));
    }

    @Test void settingsEscapeAndCancelDiscardDraft() throws Exception {
        var applied = new AtomicInteger();
        var current = new SettingsWindow.Values(
                new AntialiasSettings(InteractiveRenderMode.FAST, InteractiveRenderMode.BASE_ONLY), false);
        for (boolean escape : List.of(true, false)) {
            var sheet = fx(() -> MacSettingsSheet.show(owner, current, ignored -> applied.incrementAndGet()));
            fx(() -> {
                AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 0), SettingsWindow.index(InteractiveRenderMode.REFINED));
                AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 1), SettingsWindow.index(InteractiveRenderMode.FAST));
                AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 3), 3);
                AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 4), 0);
                if (escape) AppKitParameterProbe.alertKey(sheet, "\u001b", (short) 53);
                else AppKitParameterProbe.action(sheet, "cancel");
                return null;
            });
            fx(() -> null);
            fx(() -> {
                assertFalse(sheet.isOpen());
                assertFalse(MacParameterSheet.hasOpenSheet(owner));
                assertEquals(0, applied.get());
                return null;
            });
        }
        var result = new CompletableFuture<SettingsWindow.Values>();
        var sheet = fx(() -> MacSettingsSheet.show(owner, current, result::complete));
        fx(() -> {
            AppKitParameterProbe.select(AppKitParameterProbe.choice(sheet, 1), SettingsWindow.index(InteractiveRenderMode.FAST));
            AppKitParameterProbe.action(sheet, "apply");
            return null;
        });
        assertEquals(new SettingsWindow.Values(
                new AntialiasSettings(InteractiveRenderMode.FAST, InteractiveRenderMode.FAST), false),
                result.get(10, TimeUnit.SECONDS));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"\u001b", "\r"})
    void closeConfirmationKeyboardReturnsSafely(String key) throws Exception {
        var result = new CompletableFuture<Boolean>();
        var sheet = fx(() -> MacNoticeSheet.show(owner, "Close FractalLens?",
                "A PNG export is still in progress. Closing will cancel it.", true, false, result::complete));
        try {
            fx(() -> {
                AppKitParameterProbe.alertKey(sheet, key, (short) (key.equals("\u001b") ? 53 : 36));
                return null;
            });
            assertFalse(result.get(10, TimeUnit.SECONDS), "Keyboard dismissal must preserve the open application");
            fx(() -> {
                assertFalse(sheet.isOpen());
                assertFalse(MacParameterSheet.hasOpenSheet(owner));
                assertTrue(owner.isShowing());
                return null;
            });
        } finally {
            fx(() -> { sheet.close(); return null; });
        }
    }

    @Test void alertsWaitForEditorsAndHelpDoesNotBlockThem() throws Exception {
        var ran = new AtomicInteger();
        var sheet = fx(() -> MacFormSheet.export(owner, new RenderTarget(640, 440), ignored -> {}));
        fx(() -> {
            MacParameterSheet.whenAvailable(owner, ran::incrementAndGet);
            assertEquals(0, ran.get());
            FractalDialogs.exportSize(owner, new RenderTarget(800, 600), ignored -> fail("Overlapping editor"));
            assertTrue(sheet.isOpen());
            AppKitParameterProbe.action(sheet, "cancel");
            return null;
        });
        fx(() -> null);
        fx(() -> { assertEquals(1, ran.get()); return null; });
        var result = new CompletableFuture<Boolean>();
        var alert = fx(() -> MacNoticeSheet.show(owner, "Close?", "Export in progress", true, false, result::complete));
        fx(() -> {
            var buttons = (java.lang.foreign.MemorySegment) AppKitMenuProbe.message(
                    AppKitParameterProbe.field(alert, "alert"), "buttons", ADDRESS);
            var cancel = (java.lang.foreign.MemorySegment) AppKitMenuProbe.message(buttons, "firstObject", ADDRESS);
            AppKitMenuProbe.message(cancel, "performClick:", null,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, java.lang.foreign.MemorySegment.NULL);
            return null;
        });
        assertFalse(result.get(10, TimeUnit.SECONDS));
        fx(() -> {
            var help = MacNoticeSheet.show(owner, "Help", "Explore", false, true, ignored -> {});
            assertFalse(MacParameterSheet.hasOpenSheet(owner));
            assertEquals(Modality.NONE, FractalDialogs.helpDialog(owner).getModality());
            var editor = MacFormSheet.export(owner, new RenderTarget(640, 440), ignored -> {});
            assertTrue(editor.isOpen());
            help.close();
            editor.close();
            return null;
        });
    }
}
