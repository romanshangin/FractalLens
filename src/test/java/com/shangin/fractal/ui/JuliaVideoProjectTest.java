package com.shangin.fractal.ui;

import com.shangin.fractal.coloring.PalettePreset;
import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.math.Viewport;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Draft;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Form;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoProjectTest {
    private static final FractalScene SCENE = FractalScene.create(FractalPreset.JULIA, PalettePreset.ICE)
            .withViewport(new Viewport("0.100000000000000000001", "-0.21", "0.002"));
    private static final Form FORM = new Form(new Draft(5, 1, 0, 0, "601", "300", "3", "25", "12"))
            .accepted(new Draft(4, 2, 1, 1, "2000", "800", "2", "60", "32", 1));

    @Test void onlyTheMacSavePanelSuppliesTheProjectExtension() {
        var mac = JuliaProjectFiles.saveChooser("Mac OS X");
        assertEquals("Julia", mac.getInitialFileName());
        assertEquals(List.of("*.fljp"), mac.getExtensionFilters().getFirst().getExtensions());
        assertEquals("Julia.fljp", JuliaProjectFiles.saveChooser("Windows 11").getInitialFileName());
        assertEquals("Julia.fljp", JuliaProjectFiles.saveChooser("Linux").getInitialFileName());
    }

    @Test void onlySaveTheExactProjectNameConfirmedInTheChooser(@TempDir Path directory) {
        for (String name : List.of("orbit", "orbit.txt", "orbit.FLJP")) {
            var events = new ArrayList<String>();
            File confirmed = directory.resolve("another.fljp").toFile();
            File result = JuliaProjectFiles.chooseSaveFile("Linux", chooser -> {
                if (!events.isEmpty()) assertEquals(directory.toFile(), chooser.getInitialDirectory());
                events.add(chooser.getInitialFileName());
                return events.size() == 1 ? directory.resolve(name).toFile() : confirmed;
            }, () -> events.add("error"));
            String corrected = name.equals("orbit.FLJP") ? "orbit.fljp" : name + ".fljp";
            assertEquals(List.of("Julia.fljp", "error", corrected), events);
            assertSame(confirmed, result);
        }
    }

    @Test void cancellingTheRetryLeavesNoSaveDestination() {
        var names = new ArrayList<String>();
        assertNull(JuliaProjectFiles.chooseSaveFile("Mac OS X", chooser -> {
            names.add(chooser.getInitialFileName());
            return names.size() == 1 ? new File("orbit") : null;
        }, () -> {}));
        assertEquals(List.of("Julia", "orbit"), names);
    }

    @Test void projectWritesKeepTheJvmAliveEvenWhenStartedByADaemon() throws Exception {
        var daemonFlag = new FutureTask<>(() -> JuliaProjectFiles.WRITERS.newThread(() -> {}).isDaemon());
        Thread.ofPlatform().daemon(true).start(daemonFlag);
        assertFalse(daemonFlag.get());
    }

    @Test void versionOneProjectsUseOriginalTiming(@TempDir Path directory) throws IOException {
        var draft = new JuliaVideoPathDraft();
        draft.add(new JuliaParameters(0, 0));
        draft.add(new JuliaParameters(1, 1));
        var file = directory.resolve("legacy.fljp");
        JuliaVideoProject.capture(SCENE, draft, FORM).save(file);
        byte[] bytes = Files.readAllBytes(file);
        // Drop the two default motion records (flag, UTF length, AUTO, hold) before the CRC.
        bytes[7] = 1;
        writeWithChecksum(file, java.util.Arrays.copyOf(bytes, bytes.length - 16));
        draft.restore(JuliaVideoProject.read(file));
        assertFalse(draft.path().customized());
    }

    @Test void restartPreservesTheEditableStateAndBothExportFormats(@TempDir Path directory) throws IOException {
        var path = new JuliaVideoPathDraft();
        path.add(new JuliaParameters(-0.0, Double.MIN_VALUE));
        path.add(new JuliaParameters(0.1, Math.nextUp(0.1)));
        path.select(0);
        path.setMotion(new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.CONSTANT, 25));
        path.editCoordinates("1e-", "0.0");
        path.setPlayback(JuliaVideoPath.Playback.CLOSED_PATH);
        path.setBoundarySlowdown(true);
        path.setTiming("unfinished", "60");
        var project = JuliaVideoProject.capture(SCENE, path, FORM);
        Path file = directory.resolve("edited project.fljp");
        project.save(file);
        path.clearPoints();
        var reopened = JuliaVideoProject.read(file);
        var fresh = new JuliaVideoPathDraft();
        fresh.add(new JuliaParameters(1, 2));
        fresh.add(new JuliaParameters(3, 4));
        fresh.undo();
        fresh.restore(reopened);
        assertEquals(project, JuliaVideoProject.capture(reopened.scene(), fresh, reopened.form()));
        assertEquals(FORM.gif(), reopened.form().gif());
        assertEquals(FORM.mp4().withTiming("unfinished", "60"), reopened.form().selected());
        assertEquals("1e-", fresh.edit().real());
        assertEquals(0, fresh.selected());
        fresh.revertEdit();
        assertFalse(fresh.canUndo());
        assertFalse(fresh.canRedo());
    }

    @Test void incompletePathsAndFailedReplacement(@TempDir Path directory) throws IOException {
        var path = new JuliaVideoPathDraft();
        Path target = directory.resolve("draft.fljp");
        for (int points = 0; points <= 1; points++) {
            var project = JuliaVideoProject.capture(SCENE, path, FORM);
            project.save(target);
            assertEquals(project, JuliaVideoProject.read(target));
            path.add(new JuliaParameters());
        }
        byte[] original = Files.readAllBytes(target);
        path.setDuration("1".repeat(65536));
        assertThrows(IOException.class, () -> JuliaVideoProject.capture(SCENE, path, FORM).save(target));
        assertArrayEquals(original, Files.readAllBytes(target));
    }

    @Test void damagedOrUnsupportedFilesAreRejectedBeforeRestore(@TempDir Path directory) throws IOException {
        var path = new JuliaVideoPathDraft();
        path.add(new JuliaParameters());
        Path file = directory.resolve("test.fljp");
        JuliaVideoProject.capture(SCENE, path, FORM).save(file);
        byte[] bytes = Files.readAllBytes(file);
        Files.write(file, new byte[0]);
        assertThrows(IOException.class, () -> JuliaVideoProject.read(file));
        bytes[7]++;
        Files.write(file, bytes);
        assertThrows(IOException.class, () -> JuliaVideoProject.read(file));
        writeWithChecksum(file, bytes);
        assertThrows(IOException.class, () -> JuliaVideoProject.read(file));
        bytes[7]--;
        int firstPoint = 16 + ByteBuffer.wrap(bytes).getInt(8);
        ByteBuffer.wrap(bytes).putInt(firstPoint + 16, 1);
        writeWithChecksum(file, bytes);
        assertThrows(IOException.class, () -> JuliaVideoProject.read(file));
        ByteBuffer.wrap(bytes).putInt(firstPoint + 16, 0).putDouble(firstPoint, Double.NaN);
        writeWithChecksum(file, bytes);
        assertThrows(IOException.class, () -> JuliaVideoProject.read(file));
        Files.write(file, new byte[2 * 1024 * 1024 + 1]);
        assertThrows(IOException.class, () -> JuliaVideoProject.read(file));
    }

    private static void writeWithChecksum(Path file, byte[] bytes) throws IOException {
        var checksum = new CRC32();
        checksum.update(bytes, 0, bytes.length - 4);
        ByteBuffer.wrap(bytes).putInt(bytes.length - 4, (int) checksum.getValue());
        Files.write(file, bytes);
    }
}
