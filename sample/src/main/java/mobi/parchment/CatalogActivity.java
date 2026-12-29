// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import mobi.parchment.sample.R;

public final class CatalogActivity extends Activity {
    private static final String TOPIC = "topic";

    static Intent intentFor(final Context context, final Topic topic) {
        return new Intent(context, CatalogActivity.class).putExtra(TOPIC, topic.name());
    }

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_catalog);
        if (getActionBar() != null) {
            getActionBar().setDisplayHomeAsUpEnabled(true);
        }
        final Intent intent = getIntent();
        final Topic topic = parseTopic(intent == null ? null : intent.getStringExtra(TOPIC));
        final List<Catalog.Entry> entries = new Catalog(this).entries();
        if (topic == null) search(entries);
        else browse(topic, entries);
        if (TvMode.isTelevision(this)) {
            TvMode.applyOverscanPadding(findViewById(R.id.menu_items));
        }
    }

    private static Topic parseTopic(final String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return Topic.valueOf(raw);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    private void browse(final Topic topic, final List<Catalog.Entry> entries) {
        setTitle(topic.mTitle);
        for (final Catalog.Entry entry : entries) {
            if (entry.mTopic == topic) show(entry);
        }
    }

    private View show(final Catalog.Entry entry) {
        return MenuCard.add(
                findViewById(R.id.menu_items),
                entry.mTitle,
                entry.mDetail,
                entry.mArt,
                entry.mIntent);
    }

    private void search(final List<Catalog.Entry> entries) {
        setTitle(R.string.gallery_search);
        final ViewGroup items = findViewById(R.id.menu_items);
        final List<Result> results = new ArrayList<>();
        for (final Topic topic : Topic.values()) {
            final TextView heading =
                    (TextView) getLayoutInflater().inflate(R.layout.menu_heading, items, false);
            MenuCard.heading(heading);
            heading.setText(topic.mTitle);
            items.addView(heading);
            for (final Catalog.Entry entry : entries) {
                if (entry.mTopic == topic)
                    results.add(new Result(heading, show(entry), entry.mTerms));
            }
        }
        final EditText query = findViewById(R.id.catalog_query);
        query.setVisibility(View.VISIBLE);
        query.addTextChangedListener(
                new Filter(
                        results, findViewById(R.id.catalog_empty), findViewById(R.id.menu_scroll)));
        if (TvMode.isTelevision(this)) {
            TvMode.applyOverscanPadding(items);
            if (!results.isEmpty()) {
                final View firstRow = results.get(0).mRow;
                firstRow.setFocusableInTouchMode(true);
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    firstRow.setFocusedByDefault(true);
                }
                firstRow.requestFocus();
            } else {
                items.setFocusable(true);
                items.setFocusableInTouchMode(true);
                items.requestFocus();
            }
        } else {
            query.requestFocus();
        }
    }

    private static final class Result {
        final View mHeading;
        final View mRow;
        final String mIndex;

        Result(final TextView heading, final View row, final String terms) {
            mHeading = heading;
            mRow = row;
            mIndex =
                    (heading.getText() + " " + row.getContentDescription() + " " + terms)
                            .toLowerCase(Locale.ROOT);
        }

        boolean matches(final String[] words) {
            for (final String word : words) if (!mIndex.contains(word)) return false;
            return true;
        }
    }

    private static final class Filter implements TextWatcher {
        private final List<Result> mResults;
        private final View mEmpty;
        private final View mScroll;

        Filter(final List<Result> results, final View empty, final View scroll) {
            mResults = results;
            mEmpty = empty;
            mScroll = scroll;
        }

        @Override
        public void beforeTextChanged(
                final CharSequence s, final int start, final int count, final int after) {}

        @Override
        public void onTextChanged(
                final CharSequence s, final int start, final int before, final int count) {}

        @Override
        public void afterTextChanged(final Editable query) {
            final String[] words =
                    query.toString()
                            .toLowerCase(Locale.ROOT)
                            .replace('-', ' ')
                            .trim()
                            .split("\\s+");
            for (final Result result : mResults) result.mHeading.setVisibility(View.GONE);
            boolean any = false;
            for (final Result result : mResults) {
                final boolean matches = result.matches(words);
                result.mRow.setVisibility(matches ? View.VISIBLE : View.GONE);
                if (matches) {
                    result.mHeading.setVisibility(View.VISIBLE);
                    any = true;
                }
            }
            mEmpty.setVisibility(any ? View.GONE : View.VISIBLE);
            mScroll.scrollTo(0, 0);
        }
    }
}
