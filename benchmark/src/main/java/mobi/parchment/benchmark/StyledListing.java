// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.text.LineBreaker;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.SpannedString;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.LruCache;
import android.view.View;
import java.util.Locale;

final class StyledListing extends View {
    private static final String[] VENUES = {
        "Harbour market", "Museum courtyard", "North gallery", "Riverside pavilion"
    };

    private static final String[] DESCRIPTIONS = {
        "Printmakers demonstrate colour and registration at the community workshop.",
        "Join a guided walk through the exhibition with the resident photographer.",
        "Browse a selection of local ceramics and hand-bound editions at the craft fair.",
        "Meet the illustrators working on the newest collection of neighbourhood maps."
    };

    static String listingText(final int position, final int revision) {
        final int venue = position % VENUES.length;
        final int description = (position / VENUES.length) % DESCRIPTIONS.length;
        return VENUES[venue]
                + " "
                + position
                + "\n"
                + DESCRIPTIONS[description]
                + "\n"
                + "المعرض مفتوح للجميع"
                + " · Edition "
                + revision;
    }

    record Style(int sizePx, int color, Locale textLocale) {
        TextPaint paint() {
            final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(color);
            paint.setTextSize(sizePx);
            paint.setTextLocale(textLocale);
            return paint;
        }
    }

    static final Style DEFAULT_STYLE = new Style(10, Color.WHITE, Locale.ENGLISH);

    private record Key(int position, int revision, int width, Style style) {}

    private record Content(String label, StaticLayout layout) {}

    static final class Cache {
        private final LruCache<Key, Content> mEntries;
        private Configuration mConfig;
        int mHits;
        int mBuilds;

        Cache(final int capacity) {
            if (capacity < 0) throw new IllegalArgumentException("Negative layout capacity");
            mEntries = capacity == 0 ? null : new LruCache<>(capacity);
        }

        int size() {
            return mEntries == null ? 0 : mEntries.size();
        }

        Content obtain(
                final int position,
                final int revision,
                final int width,
                final Style style,
                final Configuration configuration) {
            final Key key = new Key(position, revision, width, style);
            if (mEntries != null) {
                if (!configuration.equals(mConfig)) {
                    mEntries.evictAll();
                    mConfig = new Configuration(configuration);
                }
                final Content hit = mEntries.get(key);
                if (hit != null) {
                    mHits++;
                    return hit;
                }
            }
            final String text = listingText(position, revision);
            // No View, Context or mutable source spans are retained. Each stored layout owns its
            // paint.
            final Content content = new Content(text, build(text, width, style.paint(), true));
            if (mEntries != null) mEntries.put(key, content);
            mBuilds++;
            return content;
        }
    }

    private static final int INSET = 3;
    private final TextPaint mPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private StaticLayout mLayout;

    StyledListing(final Context context) {
        super(context);
        mPaint.setColor(Color.WHITE);
        mPaint.setTextSize(10);
        mPaint.setTextLocale(java.util.Locale.ENGLISH);
    }

    String bind(final int position, final int revision, final int width, final Cache cache) {
        final String label;
        if (cache == null) {
            label = listingText(position, revision);
            mLayout = build(label, width, mPaint, false);
        } else {
            final Content content =
                    cache.obtain(
                            position,
                            revision,
                            width,
                            DEFAULT_STYLE,
                            getResources().getConfiguration());
            mLayout = content.layout();
            label = content.label();
        }
        invalidate();
        return label;
    }

    private static StaticLayout build(
            final String text, final int width, final TextPaint paint, final boolean freeze) {
        final int titleEnd = text.indexOf('\n');
        final int footerStart = text.lastIndexOf('\n') + 1;
        final int flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        final SpannableString styled = new SpannableString(text);
        styled.setSpan(new StyleSpan(Typeface.BOLD), 0, titleEnd, flags);
        styled.setSpan(new RelativeSizeSpan(1.12f), 0, titleEnd, flags);
        styled.setSpan(new ForegroundColorSpan(0xffe8dfad), footerStart, text.length(), flags);
        styled.setSpan(new StyleSpan(Typeface.ITALIC), footerStart, text.length(), flags);
        final CharSequence snapshot = freeze ? new SpannedString(styled) : styled;
        return StaticLayout.Builder.obtain(snapshot, 0, snapshot.length(), paint, width - 2 * INSET)
                .setIncludePad(false)
                .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
                .build();
    }

    @Override
    protected void onDraw(final Canvas canvas) {
        super.onDraw(canvas);
        if (mLayout == null) return;
        final int save = canvas.save();
        canvas.clipRect(INSET, INSET, getWidth() - INSET, getHeight() - INSET);
        canvas.translate(INSET, INSET);
        mLayout.draw(canvas);
        canvas.restoreToCount(save);
    }
}
