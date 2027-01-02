// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public final class FocusApiCompatibilityTest {
    private static final int FOCUSABLE_OFF = 0;
    private static final int FOCUSABLE_ON = 1;
    private static final int FOCUSABLE_AUTO_VALUE = 16;
    private static final int SIZE = 200;

    @Test
    @Config(sdk = 24)
    public void legacyApiOffClearsTouchFocusableAcrossAdapterInstallation() {
        final ListView<SingleRowAdapter> list = mountedList(true);

        list.setFocusableInTouchMode(true);
        list.setFocusable(FOCUSABLE_OFF);
        list.setAdapter(new SingleRowAdapter());

        assertThat(list.isFocusable()).isFalse();
        assertThat(list.isFocusableInTouchMode()).isFalse();
        assertThat(list.restoreDefaultFocus()).isFalse();
    }

    @Test
    @Config(sdk = 24)
    public void legacyApiOnPreservesTouchFocusableAndRestoresFocusAcrossAdapterInstallation() {
        final ListView<SingleRowAdapter> list = mountedList(true);

        list.setFocusableInTouchMode(true);
        list.setFocusable(FOCUSABLE_ON);
        list.setAdapter(new SingleRowAdapter());

        assertThat(list.isFocusable()).isTrue();
        assertThat(list.isFocusableInTouchMode()).isTrue();
        assertThat(list.restoreDefaultFocus()).isTrue();
        assertThat(list.isFocused()).isTrue();
    }

    @Test
    @Config(sdk = 24)
    public void legacyApiAutoValueEnablesFocusAndSurvivesAdapterInstallation() {
        final ListView<SingleRowAdapter> list = mountedList(true);

        list.setFocusable(FOCUSABLE_AUTO_VALUE);
        assertThat(list.isFocusable()).isTrue();

        list.setAdapter(new SingleRowAdapter());
        assertThat(list.isFocusable()).isTrue();
    }

    @Test
    @Config(sdk = 24)
    public void legacyApiOnWhileEmptyRestoresFocusabilityWhenNonEmptyAdapterArrives() {
        final ListView<SingleRowAdapter> list = mountedList(false);

        list.setFocusable(FOCUSABLE_ON);
        list.setAdapter(new SingleRowAdapter());

        assertThat(list.isFocusable()).isTrue();
    }

    @Test
    @Config(sdk = 36)
    public void modernApiNotFocusableClearsTouchFocusableAcrossAdapterInstallation() {
        final ListView<SingleRowAdapter> list = mountedList(true);

        list.setFocusableInTouchMode(true);
        list.setFocusable(View.NOT_FOCUSABLE);
        list.setAdapter(new SingleRowAdapter());

        assertThat(list.getFocusable()).isEqualTo(View.NOT_FOCUSABLE);
        assertThat(list.isFocusableInTouchMode()).isFalse();
        assertThat(list.restoreDefaultFocus()).isFalse();
    }

    @Test
    @Config(sdk = 36)
    public void modernApiFocusableAutoPreservesAutomaticFocusAcrossAdapterInstallation() {
        final ListView<SingleRowAdapter> list = mountedList(true);

        list.setFocusable(View.FOCUSABLE_AUTO);
        assertThat(list.getFocusable()).isEqualTo(View.FOCUSABLE_AUTO);

        list.setAdapter(new SingleRowAdapter());
        assertThat(list.getFocusable()).isEqualTo(View.FOCUSABLE_AUTO);
    }

    @Test
    @Config(sdk = 36)
    public void modernApiFocusableDelegatesRestoreDefaultFocus() {
        final ListView<SingleRowAdapter> list = mountedList(true);

        list.setFocusable(View.FOCUSABLE);
        list.setFocusableInTouchMode(true);

        assertThat(list.getFocusable()).isEqualTo(View.FOCUSABLE);
        assertThat(list.restoreDefaultFocus()).isTrue();
        assertThat(list.isFocused()).isTrue();
    }

    private static ListView<SingleRowAdapter> mountedList(final boolean withAdapter) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<SingleRowAdapter> list = new ListView<>(activity);
        if (withAdapter) list.setAdapter(new SingleRowAdapter());
        activity.setContentView(list, new FrameLayout.LayoutParams(SIZE, SIZE));
        return list;
    }

    private static final class SingleRowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return 1;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(new ViewGroup.LayoutParams(SIZE, SIZE));
            return view;
        }
    }
}
