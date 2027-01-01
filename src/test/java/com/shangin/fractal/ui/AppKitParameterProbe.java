package com.shangin.fractal.ui;

import java.lang.foreign.Arena;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.Linker;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.FunctionDescriptor;
import static java.lang.foreign.ValueLayout.*;

/** Test-only inspection of the native sheet and its real target/action handlers. */
final class AppKitParameterProbe {
    static void alertKey(MacParameterSheet<?> sheet, String characters, short keyCode) throws Exception {
        try (Arena arena = Arena.ofConfined()) {
            var panel = field(sheet, "panel");
            var string = (MemorySegment) AppKitMenuProbe.message(objcClass("NSString", arena),
                    "stringWithUTF8String:", ADDRESS,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, arena.allocateFrom(characters));
            var point = java.lang.foreign.MemoryLayout.structLayout(JAVA_DOUBLE, JAVA_DOUBLE);
            var event = (MemorySegment) AppKitMenuProbe.message(objcClass("NSEvent", arena),
                    "keyEventWithType:location:modifierFlags:timestamp:windowNumber:context:characters:charactersIgnoringModifiers:isARepeat:keyCode:",
                    ADDRESS, new java.lang.foreign.MemoryLayout[]{JAVA_LONG, point, JAVA_LONG, JAVA_DOUBLE,
                            JAVA_LONG, ADDRESS, ADDRESS, ADDRESS, JAVA_BYTE, JAVA_SHORT},
                    10L, arena.allocate(point), 0L, 0.0,
                    (long) AppKitMenuProbe.message(panel, "windowNumber", JAVA_LONG), MemorySegment.NULL,
                    string, string, (byte) 0, keyCode);
            var application = (MemorySegment) AppKitMenuProbe.message(objcClass("NSApplication", arena),
                    "sharedApplication", ADDRESS);
            AppKitMenuProbe.message(application, "sendEvent:", null,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, event);
        }
    }

    /** Sends a key equivalent such as Command+V to the sheet panel; true when the panel handled it. */
    static boolean keyEquivalent(MacParameterSheet<?> sheet, String characters, short keyCode, long modifiers)
            throws Exception {
        try (Arena arena = Arena.ofConfined()) {
            var panel = field(sheet, "panel");
            var string = (MemorySegment) AppKitMenuProbe.message(objcClass("NSString", arena),
                    "stringWithUTF8String:", ADDRESS,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, arena.allocateFrom(characters));
            var point = java.lang.foreign.MemoryLayout.structLayout(JAVA_DOUBLE, JAVA_DOUBLE);
            var event = (MemorySegment) AppKitMenuProbe.message(objcClass("NSEvent", arena),
                    "keyEventWithType:location:modifierFlags:timestamp:windowNumber:context:characters:charactersIgnoringModifiers:isARepeat:keyCode:",
                    ADDRESS, new java.lang.foreign.MemoryLayout[]{JAVA_LONG, point, JAVA_LONG, JAVA_DOUBLE,
                            JAVA_LONG, ADDRESS, ADDRESS, ADDRESS, JAVA_BYTE, JAVA_SHORT},
                    10L, arena.allocate(point), modifiers, 0.0,
                    (long) AppKitMenuProbe.message(panel, "windowNumber", JAVA_LONG), MemorySegment.NULL,
                    string, string, (byte) 0, keyCode);
            return (byte) AppKitMenuProbe.message(panel, "performKeyEquivalent:", JAVA_BYTE,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, event) != 0;
        }
    }

    static MacParameterSheet<?> activeSheet(javafx.stage.Window owner) throws Exception {
        var field = MacParameterSheet.class.getDeclaredField("ACTIVE");
        field.setAccessible(true);
        return ((java.util.Map<?, ?>) field.get(null)).get(owner) instanceof MacParameterSheet<?> sheet ? sheet : null;
    }

    static void clickAlert(MacParameterSheet<?> sheet, boolean accept) throws Exception {
        var buttons = (MemorySegment) AppKitMenuProbe.message(field(sheet, "alert"), "buttons", ADDRESS);
        var button = (MemorySegment) AppKitMenuProbe.message(buttons,
                accept ? "lastObject" : "firstObject", ADDRESS);
        AppKitMenuProbe.message(button, "performClick:", null,
                new java.lang.foreign.MemoryLayout[]{ADDRESS}, MemorySegment.NULL);
    }

    static String alertText(MacParameterSheet<?> sheet, String selector) throws Exception {
        return nativeString((MemorySegment) AppKitMenuProbe.message(field(sheet, "alert"), selector, ADDRESS));
    }

    static double[] previewRgba(MacParameterSheet<?> sheet, long x) throws Exception {
        var image = (MemorySegment) AppKitMenuProbe.message(field(sheet, "preview"), "image", ADDRESS);
        var representations = (MemorySegment) AppKitMenuProbe.message(image, "representations", ADDRESS);
        var bitmap = (MemorySegment) AppKitMenuProbe.message(representations, "firstObject", ADDRESS);
        var color = (MemorySegment) AppKitMenuProbe.message(bitmap, "colorAtX:y:", ADDRESS,
                new java.lang.foreign.MemoryLayout[]{JAVA_LONG, JAVA_LONG}, x, 0L);
        return new double[]{
                (double) AppKitMenuProbe.message(color, "redComponent", JAVA_DOUBLE),
                (double) AppKitMenuProbe.message(color, "greenComponent", JAVA_DOUBLE),
                (double) AppKitMenuProbe.message(color, "blueComponent", JAVA_DOUBLE),
                (double) AppKitMenuProbe.message(color, "alphaComponent", JAVA_DOUBLE)};
    }

    static MacBookmarkSheet bookmarkSheet(MainMenuBar menu) throws Exception {
        var actionsField = MainMenuBar.class.getDeclaredField("sceneActions");
        actionsField.setAccessible(true);
        var sheetField = SceneActions.class.getDeclaredField("bookmarkSheet");
        sheetField.setAccessible(true);
        return (MacBookmarkSheet) sheetField.get(actionsField.get(menu));
    }

    static MacJuliaSheet juliaSheet(MainMenuBar menu) throws Exception {
        var field = MainMenuBar.class.getDeclaredField("juliaSheet");
        field.setAccessible(true);
        return (MacJuliaSheet) field.get(menu);
    }

    static MacNovaSheet novaSheet(MainMenuBar menu) throws Exception {
        var field = MainMenuBar.class.getDeclaredField("novaSheet");
        field.setAccessible(true);
        return (MacNovaSheet) field.get(menu);
    }

    /** The sheet in the named field of the menu, such as {@code lyapunovSheet}. */
    static MacTextParameterSheet<?> textSheet(MainMenuBar menu, String name) throws Exception {
        var field = MainMenuBar.class.getDeclaredField(name);
        field.setAccessible(true);
        return (MacTextParameterSheet<?>) field.get(menu);
    }

    static MacSettingsSheet settingsSheet(MainMenuBar menu) throws Exception {
        var field = MainMenuBar.class.getDeclaredField("settingsSheet");
        field.setAccessible(true);
        return (MacSettingsSheet) field.get(menu);
    }

    /** Returns the pop-up button of the settings field at {@code index}. */
    static MemorySegment choice(MacParameterSheet<?> sheet, int index) throws Exception {
        return (MemorySegment) AppKitMenuProbe.message(field(sheet, "choices"), "objectAtIndex:", ADDRESS,
                new java.lang.foreign.MemoryLayout[]{JAVA_LONG}, (long) index);
    }

    /** Returns the text field of the settings sheet at {@code index} among its text fields. */
    static MemorySegment textField(MacParameterSheet<?> sheet, int index) throws Exception {
        return (MemorySegment) AppKitMenuProbe.message(field(sheet, "textFields"), "objectAtIndex:", ADDRESS,
                new java.lang.foreign.MemoryLayout[]{JAVA_LONG}, (long) index);
    }

    record ScreenFrame(double y, double height) {}

    /** Read the boxed NSRect so the probe works with both Intel and Apple Silicon calling conventions. */
    static ScreenFrame screenFrame(MemorySegment view) {
        try (Arena arena = Arena.ofConfined()) {
            var key = (MemorySegment) AppKitMenuProbe.message(objcClass("NSString", arena), "stringWithUTF8String:",
                    ADDRESS, new MemoryLayout[]{ADDRESS}, arena.allocateFrom("accessibilityFrame"));
            var value = (MemorySegment) AppKitMenuProbe.message(view, "valueForKey:", ADDRESS,
                    new MemoryLayout[]{ADDRESS}, key);
            var rect = arena.allocate(JAVA_DOUBLE, 4);
            AppKitMenuProbe.message(value, "getValue:size:", null, new MemoryLayout[]{ADDRESS, JAVA_LONG},
                    rect, rect.byteSize());
            return new ScreenFrame(rect.getAtIndex(JAVA_DOUBLE, 1), rect.getAtIndex(JAVA_DOUBLE, 3));
        }
    }

    static String stringValue(MemorySegment control) {
        return nativeString((MemorySegment) AppKitMenuProbe.message(control, "stringValue", ADDRESS));
    }

    /** Whether the text field is being edited, which is how AppKit gives a text field keyboard focus. */
    static boolean editing(MemorySegment textField) {
        return ((MemorySegment) AppKitMenuProbe.message(textField, "currentEditor", ADDRESS)).address() != 0;
    }

    static boolean hidden(MemorySegment view) {
        return (byte) AppKitMenuProbe.message(view, "isHidden", JAVA_BYTE) != 0;
    }

    static int selectedIndex(MemorySegment popup) {
        return (int) (long) AppKitMenuProbe.message(popup, "indexOfSelectedItem", JAVA_LONG);
    }

    static void select(MemorySegment popup, int index) {
        AppKitMenuProbe.message(popup, "selectItemAtIndex:", null,
                new java.lang.foreign.MemoryLayout[]{JAVA_LONG}, (long) index);
    }

    static boolean canBecomeKeyView(MemorySegment view) {
        return (byte) AppKitMenuProbe.message(view, "canBecomeKeyView", JAVA_BYTE) != 0;
    }

    static boolean isFirstResponder(MacParameterSheet<?> sheet, MemorySegment view) throws Exception {
        return ((MemorySegment) AppKitMenuProbe.message(field(sheet, "panel"), "firstResponder", ADDRESS)).address()
                == view.address();
    }

    static boolean enabled(MemorySegment control) {
        return (byte) AppKitMenuProbe.message(control, "isEnabled", JAVA_BYTE) != 0;
    }

    static MemorySegment session(MacParameterSheet<?> sheet) throws Exception {
        var field = MacParameterSheet.class.getDeclaredField("handle");
        field.setAccessible(true);
        long handle = field.getLong(sheet);
        if (handle == 0) throw new AssertionError("Native parameter sheet must be open");
        return MemorySegment.ofAddress(handle);
    }

    /** Sets a color well of the sheet as the color panel would and sends the well's action. */
    static void chooseColor(MacParameterSheet<?> sheet, String wellName, double red, double green, double blue,
                            double alpha) throws Exception {
        var well = field(sheet, wellName);
        var color = (MemorySegment) AppKitMenuProbe.message(AppKitMenuProbe.objcClass("NSColor"),
                "colorWithSRGBRed:green:blue:alpha:", ADDRESS,
                new java.lang.foreign.MemoryLayout[]{JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE},
                red, green, blue, alpha);
        AppKitMenuProbe.message(well, "setColor:", null, new java.lang.foreign.MemoryLayout[]{ADDRESS}, color);
        AppKitMenuProbe.message(session(sheet), "colorChanged:", null,
                new java.lang.foreign.MemoryLayout[]{ADDRESS}, well);
    }

    static MemorySegment field(MacParameterSheet<?> sheet, String name) throws Exception {
        return (MemorySegment) AppKitMenuProbe.message(session(sheet), name, ADDRESS);
    }

    static String text(MacParameterSheet<?> sheet, String name) throws Exception {
        var string = (MemorySegment) AppKitMenuProbe.message(field(sheet, name), "stringValue", ADDRESS);
        var bytes = (MemorySegment) AppKitMenuProbe.message(string, "UTF8String", ADDRESS);
        return bytes.reinterpret(Long.MAX_VALUE).getString(0);
    }

    static void text(MacParameterSheet<?> sheet, String name, String value) throws Exception {
        setText(field(sheet, name), value);
    }

    static void setText(MemorySegment field, String value) {
        try (Arena arena = Arena.ofConfined()) {
            var type = objcClass("NSString", arena);
            var replacement = (MemorySegment) AppKitMenuProbe.message(type, "stringWithUTF8String:", ADDRESS,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, arena.allocateFrom(value));
            AppKitMenuProbe.message(field, "setStringValue:", null,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, replacement);
        }
    }

    /** Types into the field's active editor, replacing its selection as a keyboard user would. */
    static void typeIntoEditor(MemorySegment textField, String value) {
        var editor = (MemorySegment) AppKitMenuProbe.message(textField, "currentEditor", ADDRESS);
        if (editor.address() == 0) throw new AssertionError("Text field must be edited before typing");
        try (Arena arena = Arena.ofConfined()) {
            var typed = (MemorySegment) AppKitMenuProbe.message(objcClass("NSString", arena),
                    "stringWithUTF8String:", ADDRESS,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, arena.allocateFrom(value));
            AppKitMenuProbe.message(editor, "insertText:", null,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, typed);
        }
    }

    static MemorySegment objcClass(String name, Arena arena) {
        var objc = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global());
        var method = Linker.nativeLinker().downcallHandle(objc.find("objc_getClass").orElseThrow(),
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        try { return (MemorySegment) method.invokeExact(arena.allocateFrom(name)); }
        catch (Throwable failure) { throw new AssertionError(failure); }
    }

    static void action(MacParameterSheet<?> sheet, String action) throws Exception {
        AppKitMenuProbe.message(session(sheet), action + ":", null,
                new java.lang.foreign.MemoryLayout[]{ADDRESS}, MemorySegment.NULL);
    }

    /**
     * Text of every selectable, non-editable text field in the sheet; a click focuses such a
     * label and Tab then stops on it. Editable fields are controls and are expected tab stops.
     */
    static java.util.List<String> selectableTexts(MacParameterSheet<?> sheet) throws Exception {
        return labelTexts(sheet, true);
    }

    /** Returns every label of the sheet, or only those whose text can be selected. */
    static java.util.List<String> labelTexts(MacParameterSheet<?> sheet, boolean selectableOnly) throws Exception {
        try (Arena arena = Arena.ofConfined()) {
            var found = new java.util.ArrayList<String>();
            collectLabelTexts((MemorySegment) AppKitMenuProbe.message(field(sheet, "panel"), "contentView", ADDRESS),
                    objcClass("NSTextField", arena), selectableOnly, found);
            return found;
        }
    }

    private static void collectLabelTexts(MemorySegment view, MemorySegment textField, boolean selectableOnly,
                                          java.util.List<String> found) {
        if ((byte) AppKitMenuProbe.message(view, "isKindOfClass:", JAVA_BYTE,
                new java.lang.foreign.MemoryLayout[]{ADDRESS}, textField) != 0
                && (!selectableOnly || (byte) AppKitMenuProbe.message(view, "isSelectable", JAVA_BYTE) != 0)
                && (byte) AppKitMenuProbe.message(view, "isEditable", JAVA_BYTE) == 0) {
            found.add(nativeString((MemorySegment) AppKitMenuProbe.message(view, "stringValue", ADDRESS)));
        }
        var subviews = (MemorySegment) AppKitMenuProbe.message(view, "subviews", ADDRESS);
        long count = (long) AppKitMenuProbe.message(subviews, "count", JAVA_LONG);
        for (long index = 0; index < count; index++) {
            collectLabelTexts((MemorySegment) AppKitMenuProbe.message(subviews, "objectAtIndex:", ADDRESS,
                    new java.lang.foreign.MemoryLayout[]{JAVA_LONG}, index), textField, selectableOnly, found);
        }
    }

    static boolean showing(MacParameterSheet<?> sheet) throws Exception {
        return (byte) AppKitMenuProbe.message(field(sheet, "panel"), "isVisible", JAVA_BYTE) != 0;
    }

    static void appearance(MacParameterSheet<?> sheet, String name) throws Exception {
        try (Arena arena = Arena.ofConfined()) {
            var appKit = SymbolLookup.libraryLookup("/System/Library/Frameworks/AppKit.framework/AppKit", Arena.global());
            var string = appKit.find(name).orElseThrow().reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0);
            var appearance = (MemorySegment) AppKitMenuProbe.message(objcClass("NSAppearance", arena), "appearanceNamed:", ADDRESS,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, string);
            assertNotNullAppearance(appearance);
            AppKitMenuProbe.message(field(sheet, "owner"), "setAppearance:", null,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, appearance);
            var effective = (MemorySegment) AppKitMenuProbe.message(field(sheet, "panel"), "effectiveAppearance", ADDRESS);
            var actualName = (MemorySegment) AppKitMenuProbe.message(effective, "name", ADDRESS);
            if ((byte) AppKitMenuProbe.message(actualName, "isEqualToString:", JAVA_BYTE,
                    new java.lang.foreign.MemoryLayout[]{ADDRESS}, string) == 0)
                throw new AssertionError("Sheet appearance: " + nativeString(actualName)
                        + ", requested: " + nativeString(string));
        }
    }

    private static String nativeString(MemorySegment string) {
        var bytes = (MemorySegment) AppKitMenuProbe.message(string, "UTF8String", ADDRESS);
        return bytes.reinterpret(Long.MAX_VALUE).getString(0);
    }

    private static void assertNotNullAppearance(MemorySegment appearance) {
        if (appearance.address() == 0) throw new AssertionError("Appearance must exist");
    }
}
