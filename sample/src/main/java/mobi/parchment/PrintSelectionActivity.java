// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.TextView;
import mobi.parchment.generated.PrintSelectionTileFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.gridview.GridView;

public final class PrintSelectionActivity extends Activity
        implements View.OnClickListener, AbstractAdapterView.OnCheckedItemsChangedListener {
    private static final String HELP_OPEN = "helpOpen";
    private Dialog mHelp;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_print_selection);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        final GridView<CoastAdapter> prints = findViewById(R.id.parchment_view);
        prints.setAdapter(
                new CoastAdapter(
                        getResources(),
                        R.layout.print_selection_tile,
                        PrintSelectionTileFactory.INSTANCE));
        prints.setMultiSelectEnabled(true);
        prints.setOnCheckedItemsChangedListener(this);
        prints.setOnItemLongClickListener(new AddRange(prints));
        findViewById(R.id.print_selection_clear).setOnClickListener(this);
        findViewById(R.id.print_selection_help).setOnClickListener(this);
        mHelp =
                new AlertDialog.Builder(this)
                        .setTitle(R.string.print_selection_guide_title)
                        .setMessage(R.string.print_selection_guide)
                        .setPositiveButton(R.string.demo_close, null)
                        .create();
        if (state != null && state.getBoolean(HELP_OPEN)) mHelp.show();
        onCheckedItemsChanged(prints);
    }

    @Override
    protected void onRestoreInstanceState(final Bundle state) {
        super.onRestoreInstanceState(state);
        onCheckedItemsChanged(findViewById(R.id.parchment_view));
    }

    @Override
    protected void onSaveInstanceState(final Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(HELP_OPEN, mHelp.isShowing());
    }

    @Override
    protected void onDestroy() {
        mHelp.dismiss();
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    public void onClick(final View control) {
        if (control.getId() == R.id.print_selection_help) mHelp.show();
        else this.<GridView<?>>findViewById(R.id.parchment_view).clearChoices();
    }

    @Override
    public void onCheckedItemsChanged(final AbstractAdapterView<?, ?> prints) {
        final int count = prints.getCheckedItemIds().length;
        final TextView status = findViewById(R.id.print_selection_status);
        status.setText(getString(R.string.print_selection_count, count, prints.getCount()));
        findViewById(R.id.print_selection_clear).setEnabled(count > 0);
    }

    private static final class AddRange implements AdapterView.OnItemLongClickListener {
        private final GridView<?> mPrints;

        private AddRange(final GridView<?> prints) {
            mPrints = prints;
        }

        @Override
        public boolean onItemLongClick(
                final AdapterView<?> parent, final View view, final int end, final long id) {
            final int start = lastCheckOr(end);
            final int step = start <= end ? 1 : -1;
            for (int position = start; position != end + step; position += step) {
                mPrints.setItemChecked(position, true);
            }
            return true;
        }

        private int lastCheckOr(final int fallback) {
            final long[] ids = mPrints.getCheckedItemIds();
            if (ids.length == 0) return fallback;
            final long last = ids[ids.length - 1];
            for (int position = 0; position < mPrints.getCount(); position++) {
                if (mPrints.getItemIdAtPosition(position) == last) return position;
            }
            return fallback;
        }
    }
}
