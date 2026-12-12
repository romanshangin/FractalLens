package com.shangin.fractal.ui;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.ArrayList;
import java.util.List;
import static java.lang.foreign.ValueLayout.*;

/** Test-only Objective-C inspection; no production testing selectors or input synthesis. */
final class AppKitMenuProbe {
    private static final Linker LINKER = Linker.nativeLinker();
    private static final SymbolLookup OBJC = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global());
    private static final MethodHandle SELECTOR = LINKER.downcallHandle(OBJC.find("sel_registerName").orElseThrow(),
            FunctionDescriptor.of(ADDRESS, ADDRESS));

    static MemorySegment mainMenu() throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            var getClass = LINKER.downcallHandle(OBJC.find("objc_getClass").orElseThrow(),
                    FunctionDescriptor.of(ADDRESS, ADDRESS));
            var applicationType = (MemorySegment) getClass.invokeExact(arena.allocateFrom("NSApplication"));
            var application = (MemorySegment) message(applicationType, "sharedApplication", ADDRESS);
            return (MemorySegment) message(application, "mainMenu", ADDRESS);
        }
    }

    /** Inspect actual stacking even when the production AppKit bridge is absent. */
    static boolean visibleAboveOwner(String title, String ownerTitle) {
        var type = objcClass("NSWindow");
        // NSApplication.orderedWindows excludes utility panels.
        var numbers = (MemorySegment) message(type, "windowNumbersWithOptions:", ADDRESS,
                new MemoryLayout[]{JAVA_LONG}, 0L);
        var app = (MemorySegment) message(objcClass("NSApplication"), "sharedApplication", ADDRESS);
        long count = (long) message(numbers, "count", JAVA_LONG);
        boolean found = false;
        for (long i = 0; i < count; i++) {
            var number = (MemorySegment) message(numbers, "objectAtIndex:", ADDRESS, new MemoryLayout[]{JAVA_LONG}, i);
            var window = (MemorySegment) message(app, "windowWithWindowNumber:", ADDRESS,
                    new MemoryLayout[]{JAVA_LONG}, message(number, "longValue", JAVA_LONG));
            if (window.equals(MemorySegment.NULL)) continue;
            String name = string(window, "title");
            if (ownerTitle.equals(name)) return found;
            if (title.equals(name)) {
                long state = (long) message(window, "occlusionState", JAVA_LONG);
                found = (state & 2) != 0; // NSWindowOcclusionStateVisible
            }
        }
        return false;
    }

    /** Walk the floating toolbar through AppKit in both directions, including ignored layout parents. */
    static List<String> toolbarChildRoles(String title) {
        var app = (MemorySegment) message(objcClass("NSApplication"), "sharedApplication", ADDRESS);
        var windows = (MemorySegment) message(app, "windows", ADDRESS);
        long count = (long) message(windows, "count", JAVA_LONG);
        for (long i = 0; i < count; i++) {
            var window = (MemorySegment) message(windows, "objectAtIndex:", ADDRESS, new MemoryLayout[]{JAVA_LONG}, i);
            if (!title.equals(string(window, "title"))) continue;
            var view = (MemorySegment) message(window, "contentView", ADDRESS);
            var roots = attribute(view, "AXChildren");
            if ((long) message(roots, "count", JAVA_LONG) != 1L) {
                throw new AssertionError("Expected one accessible toolbar in " + title);
            }
            var toolbar = (MemorySegment) message(roots, "firstObject", ADDRESS);
            if (!"AXToolbar".equals(accessibleRole(toolbar))) {
                throw new AssertionError("Missing accessible toolbar in " + title);
            }
            var children = attribute(toolbar, "AXChildren");
            long size = (long) message(children, "count", JAVA_LONG);
            var roles = new ArrayList<String>();
            for (long j = 0; j < size; j++) {
                var child = (MemorySegment) message(children, "objectAtIndex:", ADDRESS, new MemoryLayout[]{JAVA_LONG}, j);
                String role = accessibleRole(child);
                if ("AXTextField".equals(role) && !toolbar.equals(attribute(child, "AXParent"))) {
                    throw new AssertionError("Text field did not resolve to its containing toolbar");
                }
                roles.add(role);
            }
            return roles;
        }
        throw new AssertionError("Missing window: " + title);
    }

    private static String accessibleRole(MemorySegment element) {
        var role = attribute(element, "AXRole");
        // Some Glass peers (including toggle buttons) implement only the modern role selector.
        if (role.equals(MemorySegment.NULL)) role = (MemorySegment) message(element, "accessibilityRole", ADDRESS);
        if (role.equals(MemorySegment.NULL)) throw new AssertionError("Missing AXRole");
        return string(role, "description");
    }

    private static MemorySegment attribute(MemorySegment element, String key) {
        try (Arena arena = Arena.ofConfined()) {
            var name = (MemorySegment) message(objcClass("NSString"), "stringWithUTF8String:", ADDRESS,
                    new MemoryLayout[]{ADDRESS}, arena.allocateFrom(key));
            return (MemorySegment) message(element, "accessibilityAttributeValue:", ADDRESS,
                    new MemoryLayout[]{ADDRESS}, name);
        }
    }

    static List<String> mainMenuTitles() throws Throwable {
        var menu = mainMenu();
        long count = (long) message(menu, "numberOfItems", JAVA_LONG);
        var titles = new ArrayList<String>();
        for (long index = 0; index < count; index++) {
            var item = (MemorySegment) message(menu, "itemAtIndex:", ADDRESS,
                    new MemoryLayout[]{JAVA_LONG}, index);
            var title = (MemorySegment) message(item, "title", ADDRESS);
            var bytes = (MemorySegment) message(title, "UTF8String", ADDRESS);
            titles.add(bytes.reinterpret(Long.MAX_VALUE).getString(0));
        }
        return titles;
    }

    /** The macOS application menu: the submenu of the main menu's first item. */
    static MemorySegment applicationMenu() {
        try {
            var item = (MemorySegment) message(mainMenu(), "itemAtIndex:", ADDRESS, new MemoryLayout[]{JAVA_LONG}, 0L);
            return (MemorySegment) message(item, "submenu", ADDRESS);
        } catch (Throwable failure) { throw new AssertionError("Cannot inspect the application menu", failure); }
    }

    /** Titles of the application menu; separators are {@code "-"}. */
    static List<String> applicationMenuTitles() {
        var menu = applicationMenu();
        long count = (long) message(menu, "numberOfItems", JAVA_LONG);
        var titles = new ArrayList<String>();
        for (long index = 0; index < count; index++) {
            var item = (MemorySegment) message(menu, "itemAtIndex:", ADDRESS, new MemoryLayout[]{JAVA_LONG}, index);
            titles.add((byte) message(item, "isSeparatorItem", JAVA_BYTE) != 0 ? "-" : string(item, "title"));
        }
        return titles;
    }

    /** Key equivalent and modifier flags of the application menu item at {@code index}. */
    static String applicationMenuShortcut(int index) {
        var item = (MemorySegment) message(applicationMenu(), "itemAtIndex:", ADDRESS,
                new MemoryLayout[]{JAVA_LONG}, (long) index);
        long flags = (long) message(item, "keyEquivalentModifierMask", JAVA_LONG);
        return string(item, "keyEquivalent") + ((flags & (1L << 20)) != 0 ? "+command" : "");
    }

    /** Performs the application menu item at {@code index} as a menu selection would. */
    static void performApplicationMenuItem(int index) {
        message(applicationMenu(), "performActionForItemAtIndex:", null, new MemoryLayout[]{JAVA_LONG}, (long) index);
    }

    private static String string(MemorySegment object, String selector) {
        var text = (MemorySegment) message(object, selector, ADDRESS);
        var bytes = (MemorySegment) message(text, "UTF8String", ADDRESS);
        return bytes.reinterpret(Long.MAX_VALUE).getString(0);
    }

    static void updateSubmenu(String title) {
        try (Arena arena = Arena.ofConfined()) {
            var text = (MemorySegment) message(objcClass("NSString", arena), "stringWithUTF8String:", ADDRESS,
                    new MemoryLayout[]{ADDRESS}, arena.allocateFrom(title));
            var item = (MemorySegment) message(mainMenu(), "itemWithTitle:", ADDRESS,
                    new MemoryLayout[]{ADDRESS}, text);
            var submenu = (MemorySegment) message(item, "submenu", ADDRESS);
            message(submenu, "update", null);
        } catch (Throwable failure) { throw new AssertionError("Cannot update " + title, failure); }
    }

    static boolean enabled(String path) {
        try {
            MemorySegment menu = mainMenu();
            MemorySegment item = MemorySegment.NULL;
            for (String title : path.split("/")) {
                try (Arena arena = Arena.ofConfined()) {
                    var text = (MemorySegment) message(
                            objcClass("NSString", arena), "stringWithUTF8String:", ADDRESS,
                            new MemoryLayout[]{ADDRESS}, arena.allocateFrom(title));
                    item = (MemorySegment) message(menu, "itemWithTitle:", ADDRESS,
                            new MemoryLayout[]{ADDRESS}, text);
                }
                if (item.equals(MemorySegment.NULL)) throw new AssertionError("Missing native item: " + path);
                menu = (MemorySegment) message(item, "submenu", ADDRESS);
            }
            return (byte) message(item, "isEnabled", JAVA_BYTE) != 0;
        } catch (Throwable failure) { throw new AssertionError("Cannot inspect " + path, failure); }
    }

    private static MemorySegment objcClass(String name, Arena arena) throws Throwable {
        var getClass = LINKER.downcallHandle(OBJC.find("objc_getClass").orElseThrow(),
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        return (MemorySegment) getClass.invokeExact(arena.allocateFrom(name));
    }

    static MemorySegment objcClass(String name) {
        try { return objcClass(name, Arena.global()); }
        catch (Throwable error) { throw new AssertionError("AppKit probe: class " + name, error); }
    }

    static MemorySegment session(FractalContextMenu owner) throws Exception {
        var field = FractalContextMenu.class.getDeclaredField("nativeMenu");
        field.setAccessible(true);
        Object session = field.get(owner);
        if (session == null) throw new IllegalStateException("No native session");
        var handle = MacContextMenu.class.getDeclaredField("handle");
        handle.setAccessible(true);
        return MemorySegment.ofAddress(handle.getLong(session));
    }

    static MemorySegment menu(FractalContextMenu owner) throws Exception {
        return (MemorySegment) message(session(owner), "menu", ADDRESS);
    }

    static Object message(MemorySegment object, String selector, MemoryLayout result,
                          MemoryLayout[] layouts, Object... arguments) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment name = (MemorySegment) SELECTOR.invokeExact(arena.allocateFrom(selector));
            var types = new MemoryLayout[layouts.length + 2];
            types[0] = ADDRESS; types[1] = ADDRESS;
            System.arraycopy(layouts, 0, types, 2, layouts.length);
            var values = new Object[arguments.length + 2];
            values[0] = object; values[1] = name;
            System.arraycopy(arguments, 0, values, 2, arguments.length);
            var descriptor = result == null ? FunctionDescriptor.ofVoid(types) : FunctionDescriptor.of(result, types);
            return LINKER.downcallHandle(OBJC.find("objc_msgSend").orElseThrow(), descriptor).invokeWithArguments(values);
        } catch (Throwable error) { throw new AssertionError("AppKit probe: " + selector, error); }
    }

    static Object message(MemorySegment object, String selector, MemoryLayout result) {
        return message(object, selector, result, new MemoryLayout[0]);
    }

    static void select(FractalContextMenu owner) throws Exception {
        select(owner, 0);
    }

    static void select(FractalContextMenu owner, int index) throws Exception {
        var menu = menu(owner);
        message(menu, "performActionForItemAtIndex:", null, new MemoryLayout[]{JAVA_LONG}, (long) index);
    }

    /** Titles of the open native canvas menu, in order. */
    static List<String> titles(FractalContextMenu owner) throws Exception {
        var menu = menu(owner);
        long count = (long) message(menu, "numberOfItems", JAVA_LONG);
        var titles = new ArrayList<String>();
        for (long index = 0; index < count; index++) {
            var item = (MemorySegment) message(menu, "itemAtIndex:", ADDRESS, new MemoryLayout[]{JAVA_LONG}, index);
            titles.add(string(item, "title"));
        }
        return titles;
    }

    static void cancel(FractalContextMenu owner) throws Exception {
        message(menu(owner), "cancelTrackingWithoutAnimation", null);
    }

    static boolean tracking(FractalContextMenu owner) throws Exception {
        return (byte) message(session(owner), "tracking", JAVA_BYTE) != 0;
    }
}
