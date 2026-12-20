package com.shangin.fractal.ui;

import java.util.List;

enum JuliaStrokeFixture {
    REVERSALS(List.of(new Vertex(10, 80), new Vertex(210, 80), new Vertex(30, 80), new Vertex(310, 80))),
    RETURN(List.of(new Vertex(20, 30), new Vertex(200, 30), new Vertex(200, 180), new Vertex(20, 30))),
    APPENDED(List.of(new Vertex(60, 50), new Vertex(230, 50), new Vertex(230, 200)));

    record Vertex(int x, int y) {}

    final List<Vertex> vertices;

    JuliaStrokeFixture(List<Vertex> vertices) {
        this.vertices = vertices;
    }

    JuliaVideoPathDraft seed() {
        var draft = new JuliaVideoPathDraft();
        if (this == APPENDED) draft.add(JuliaExplorer.point(20, 160));
        draft.setTiming("2", "16");
        return draft;
    }

    JuliaVideoPathDraft recorded() {
        var draft = seed();
        var recording = new JuliaDragRecording();
        for (var vertex : vertices) recording.sample(vertex.x(), vertex.y());
        draft.appendRecording(recording);
        return draft;
    }
}
