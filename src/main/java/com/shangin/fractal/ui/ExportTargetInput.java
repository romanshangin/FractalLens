package com.shangin.fractal.ui;

import com.shangin.fractal.export.AdaptivePngExportService;
import com.shangin.fractal.render.RenderTarget;

import java.util.Locale;

/** Shared input rules for the AppKit and JavaFX PNG export dimension editors. */
final class ExportTargetInput {
    static final String ERROR = "Enter whole dimensions of at least 2 within the export size limit.";
    static final String ESTIMATE_UNAVAILABLE = "Enter valid dimensions to estimate the PNG size.";

    private ExportTargetInput() {}

    /** Parses whole-pixel dimensions and applies the export memory budget. */
    static RenderTarget parse(String width, String height) {
        var target = new RenderTarget(Integer.parseInt(width.trim()), Integer.parseInt(height.trim()));
        AdaptivePngExportService.validateTarget(target);
        return target;
    }

    /** Returns 0 for valid drafts, 1 when width is invalid, otherwise 2 for height or the combined size. */
    static int invalidField(String width, String height) {
        if (!isDimension(width)) return 1;
        if (!isDimension(height)) return 2;
        try {
            parse(width, height);
            return 0;
        } catch (IllegalArgumentException oversized) {
            return 2;
        }
    }

    /** Uncompressed PNG upper bound for valid drafts, otherwise a prompt for valid dimensions. */
    static String estimate(String width, String height) {
        try {
            var target = parse(width, height);
            double mib = ((long) target.width() * target.height() * 4.0 + target.height()) / (1024 * 1024);
            return String.format(Locale.ROOT,
                    "PNG size: up to about %.1f MiB before compression. The saved file depends on image detail.", mib);
        } catch (IllegalArgumentException invalid) {
            return ESTIMATE_UNAVAILABLE;
        }
    }

    private static boolean isDimension(String draft) {
        try {
            return Integer.parseInt(draft.trim()) >= 2;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }
}
