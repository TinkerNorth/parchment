// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

/**
 * Raised when an Android XML layout cannot be parsed or compiled into a {@code TypedViewFactory}.
 */
public final class LayoutCompilationException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final String sourceName;
    private final int lineNumber;
    private final boolean fallbackEligible;

    public LayoutCompilationException(
            final String sourceName, final int lineNumber, final String detail) {
        this(sourceName, lineNumber, detail, true, null);
    }

    private LayoutCompilationException(
            final String sourceName,
            final int lineNumber,
            final String detail,
            final boolean fallbackEligible,
            final Throwable cause) {
        super(formatMessage(sourceName, lineNumber, detail), cause);
        this.sourceName = sourceName;
        this.lineNumber = lineNumber;
        this.fallbackEligible = fallbackEligible;
    }

    public static LayoutCompilationException xmlError(
            final String sourceName,
            final int lineNumber,
            final String detail,
            final Throwable cause) {
        return new LayoutCompilationException(sourceName, lineNumber, detail, false, cause);
    }

    public static LayoutCompilationException unsupported(
            final String sourceName, final int lineNumber, final String detail) {
        return new LayoutCompilationException(sourceName, lineNumber, detail, true, null);
    }

    public String getSourceName() {
        return sourceName;
    }

    public int getLineNumber() {
        return lineNumber;
    }

    public boolean isFallbackEligible() {
        return fallbackEligible;
    }

    private static String formatMessage(
            final String sourceName, final int lineNumber, final String detail) {
        final String file = sourceName == null || sourceName.isEmpty() ? "<layout>" : sourceName;
        final String message = detail == null ? "Layout compilation failed" : detail;
        if (lineNumber > 0) {
            return file + ":" + lineNumber + ": " + message;
        }
        return file + ": " + message;
    }
}
