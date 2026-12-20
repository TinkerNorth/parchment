// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

/**
 * Raised when an Android XML layout cannot be parsed or compiled into a {@code TypedViewFactory}.
 */
public final class LayoutCompilationException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** Layout file or logical source name where the compilation failure occurred. */
    private final String sourceName;

    /** 1-based line number of the failure, or {@code -1} when unavailable. */
    private final int lineNumber;

    /** Whether fallback to {@code LayoutInflater} is permitted for this failure. */
    private final boolean fallbackEligible;

    /**
     * Creates a fallback-eligible layout compilation exception with source location metadata.
     *
     * @param sourceName layout file or logical source name
     * @param lineNumber 1-based line number, or {@code -1} when unavailable
     * @param detail diagnostic description of the failure
     */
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

    /**
     * Creates a non-fallback-eligible exception representing malformed XML, I/O errors, or rejected
     * XXE/DTD constructs.
     *
     * @param sourceName layout file or logical source name
     * @param lineNumber 1-based line number, or {@code -1} when unavailable
     * @param detail diagnostic description of the XML failure
     * @param cause underlying parser or I/O cause, or {@code null}
     * @return a new {@link LayoutCompilationException} with {@link #isFallbackEligible()} set to
     *     {@code false}
     */
    public static LayoutCompilationException xmlError(
            final String sourceName,
            final int lineNumber,
            final String detail,
            final Throwable cause) {
        return new LayoutCompilationException(sourceName, lineNumber, detail, false, cause);
    }

    /**
     * Creates a fallback-eligible exception representing an unsupported tag, attribute, value, or
     * layout structure.
     *
     * @param sourceName layout file or logical source name
     * @param lineNumber 1-based line number, or {@code -1} when unavailable
     * @param detail diagnostic description of the unsupported construct
     * @return a new {@link LayoutCompilationException} with {@link #isFallbackEligible()} set to
     *     {@code true}
     */
    public static LayoutCompilationException unsupported(
            final String sourceName, final int lineNumber, final String detail) {
        return new LayoutCompilationException(sourceName, lineNumber, detail, true, null);
    }

    /**
     * Returns the layout file or logical source name associated with this error.
     *
     * @return the source name, or {@code null} if none was supplied
     */
    public String getSourceName() {
        return sourceName;
    }

    /**
     * Returns the 1-based line number where the error occurred, or {@code -1} if unavailable.
     *
     * @return the 1-based source line number, or {@code -1}
     */
    public int getLineNumber() {
        return lineNumber;
    }

    /**
     * Returns whether this failure may fall back to {@code LayoutInflater} when fallback mode is
     * enabled. Malformed XML and XXE errors always return {@code false}.
     *
     * @return {@code true} if fallback is permitted, {@code false} otherwise
     */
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
