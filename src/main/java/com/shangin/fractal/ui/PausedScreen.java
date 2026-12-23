package com.shangin.fractal.ui;

import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.input.InputEvent;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;

/** Covers a paused view and explains the pause. The main window handles the press that resumes it. */
final class PausedScreen extends VBox implements AutoCloseable {
    static final String TITLE = "View paused";
    static final String REASON = "There is not enough memory to render both views at this window size. "
            + "Make the window smaller to resume both, or click here to switch to this view.";
    private static final double MAX_TEXT_WIDTH = 340;

    PausedScreen() {
        super(6);
        setId("paused-view");
        setAlignment(Pos.CENTER);
        setPadding(new Insets(24));
        var title = new Label(TITLE);
        var reason = new Label(REASON);
        reason.setWrapText(true);
        reason.setTextAlignment(TextAlignment.CENTER);
        reason.setMaxWidth(MAX_TEXT_WIDTH);
        getChildren().addAll(title, reason);
        var scheme = Platform.getPreferences().colorSchemeProperty();
        styleProperty().bind(Bindings.createStringBinding(
                () -> "-fx-background-color: " + (scheme.get() == ColorScheme.DARK ? "#242424;" : "#f2f2f2;"), scheme));
        for (Label label : new Label[] {title, reason}) {
            String font = label == title ? "-fx-font-size: 15px; -fx-font-weight: bold;" : "-fx-font-size: 13px;";
            label.styleProperty().bind(Bindings.createStringBinding(() -> font + " -fx-font-family: System; -fx-text-fill: "
                    + (scheme.get() == ColorScheme.DARK ? "#f2f2f2;" : "#242424;"), scheme));
        }
        setAccessibleText(TITLE + ". " + REASON);
        addEventFilter(InputEvent.ANY, InputEvent::consume);
    }

    @Override public void close() {
        styleProperty().unbind();
        getChildren().forEach(label -> label.styleProperty().unbind());
    }
}
