package com.shangin.fractal.ui;

import com.shangin.fractal.formula.FractalPreset;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.FractalSceneJson;
import com.shangin.fractal.scene.JuliaParameters;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Draft;
import com.shangin.fractal.ui.JuliaVideoExportSettings.Form;
import com.shangin.fractal.ui.JuliaVideoPathDraft.CoordinateEdit;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

/** An editable snapshot, including incomplete paths and unapplied text. Never an export job. */
record JuliaVideoProject(FractalScene scene, List<JuliaParameters> points, int selected,
                         CoordinateEdit edit, JuliaVideoPath.Playback playback, boolean slowdown, Form form) {
    private static final int MAGIC = 0x464c4a50; // FLJP
    private static final int VERSION = 1;
    private static final int LIMIT = 2 * 1024 * 1024;

    JuliaVideoProject {
        points = List.copyOf(points);
        if (scene.fractal() != FractalPreset.JULIA || points.size() > JuliaVideoPath.MAX_POINTS
                || selected < -1 || selected >= points.size() || selected < 0 && edit != null) {
            throw new IllegalArgumentException("Invalid Julia project scene or selection.");
        }
        form.gif().validateProjectSettings(0);
        form.mp4().validateProjectSettings(1);
    }

    static JuliaVideoProject capture(FractalScene scene, JuliaVideoPathDraft path, Form form) {
        return new JuliaVideoProject(scene, path.points(), path.selected(), path.edit(), path.playback(),
                path.boundarySlowdown(), form.withTiming(path.duration(), path.frameRate()));
    }

    void save(Path destination) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            byte[] json = FractalSceneJson.write(scene).getBytes(StandardCharsets.UTF_8);
            out.writeInt(json.length);
            out.write(json);
            out.writeInt(points.size());
            for (var point : points) {
                out.writeDouble(point.real());
                out.writeDouble(point.imaginary());
            }
            out.writeInt(selected);
            out.writeBoolean(edit != null);
            if (edit != null) {
                out.writeUTF(edit.real());
                out.writeUTF(edit.imaginary());
            }
            out.writeUTF(playback.name());
            out.writeBoolean(slowdown);
            out.writeBoolean(form.selected().mp4());
            writeDraft(out, form.gif());
            writeDraft(out, form.mp4());
            out.writeInt(checksum(bytes.toByteArray()));
        }
        byte[] data = bytes.toByteArray();
        if (data.length > LIMIT) throw new IOException("Julia project exceeds 2 MiB.");
        // Refuse to replace a good file with a scene the reader cannot restore.
        if (!equals(decode(data))) throw new IOException("Cannot preserve Julia project values.");
        Path target = destination.toAbsolutePath();
        Path temporary = Files.createTempFile(target.getParent(), ".julia-", ".tmp");
        try {
            Files.write(temporary, data);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void writeDraft(DataOutputStream out, Draft draft) throws IOException {
        out.writeInt(draft.size());
        out.writeInt(draft.quality());
        out.writeInt(draft.codec());
        out.writeInt(draft.brightPoints());
        out.writeUTF(draft.width());
        out.writeUTF(draft.height());
        out.writeUTF(draft.duration());
        out.writeUTF(draft.frameRate());
        out.writeUTF(draft.bitrate());
    }

    static JuliaVideoProject read(Path file) throws IOException {
        if (Files.notExists(file)) throw new java.nio.file.NoSuchFileException(file.toString());
        if (!Files.isRegularFile(file)) throw new IOException("Choose a Julia project file.");
        try (var input = Files.newInputStream(file)) {
            byte[] data = input.readNBytes(LIMIT + 1);
            if (data.length > LIMIT) throw new IOException("Julia project exceeds 2 MiB.");
            return decode(data);
        }
    }

    private static int checksum(byte[] data) {
        var crc = new CRC32();
        crc.update(data);
        return (int) crc.getValue();
    }

    private static JuliaVideoProject decode(byte[] data) throws IOException {
        int end = data.length - Integer.BYTES;
        if (end < 8 || checksum(java.util.Arrays.copyOf(data, end)) != ByteBuffer.wrap(data).getInt(end)) {
            throw new IOException("Invalid or damaged Julia project.");
        }
        try (var in = new DataInputStream(new ByteArrayInputStream(data, 0, end))) {
            if (in.readInt() != MAGIC || in.readInt() != VERSION) {
                throw new IOException("Unsupported Julia project format or version.");
            }
            int length = in.readInt();
            if (length < 1 || length > in.available()) throw new IOException("Invalid scene size.");
            var json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(in.readNBytes(length)));
            var scene = FractalSceneJson.read(json.toString());
            int count = in.readInt();
            if (count < 0 || count > JuliaVideoPath.MAX_POINTS) throw new IOException("Invalid point count.");
            var points = new ArrayList<JuliaParameters>(count);
            for (int i = 0; i < count; i++) points.add(new JuliaParameters(in.readDouble(), in.readDouble()));
            int selected = in.readInt();
            var edit = flag(in) ? new CoordinateEdit(in.readUTF(), in.readUTF()) : null;
            var playback = JuliaVideoPath.Playback.valueOf(in.readUTF());
            boolean slowdown = flag(in);
            boolean selectMp4 = flag(in);
            Draft gif = readDraft(in, 0);
            Draft mp4 = readDraft(in, 1);
            if (in.available() != 0) throw new IOException("Unexpected Julia project data.");
            return new JuliaVideoProject(scene, points, selected, edit, playback, slowdown,
                    new Form(gif, mp4, selectMp4 ? mp4 : gif));
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid Julia project settings.", invalid);
        }
    }

    private static boolean flag(DataInputStream in) throws IOException {
        int value = in.readUnsignedByte();
        if (value > 1) throw new IOException("Invalid Julia project flag.");
        return value == 1;
    }

    private static Draft readDraft(DataInputStream in, int format) throws IOException {
        int size = in.readInt();
        int quality = in.readInt();
        int codec = in.readInt();
        int bright = in.readInt();
        return new Draft(size, quality, format, codec, in.readUTF(), in.readUTF(), in.readUTF(),
                in.readUTF(), in.readUTF(), bright);
    }
}
