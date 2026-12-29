// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.atlas;

import android.os.Looper;
import android.os.MessageQueue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayDeque;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;

final class AtlasCaption extends AtlasSheet {
    private final Note[] mNotes;

    AtlasCaption(final ViewGroup parent, final AtlasAdapter atlas) {
        super(parent, atlas);
        final LayoutInflater inflater = LayoutInflater.from(getContext());
        final boolean descent = atlas.mPage == AtlasWalk.Page.DEPTH_NOTES;
        mNotes = new Note[descent ? DEPTH_GRAVITIES.length : 1];
        for (int index = 0; index < mNotes.length; index++) {
            final View card = inflater.inflate(R.layout.atlas_note, this, false);
            if (descent) {
                final LayoutParams params = (LayoutParams) card.getLayoutParams();
                params.gravity = Gravity.START | DEPTH_GRAVITIES[index];
            }
            mNotes[index] = new Note(card);
            addView(card);
        }
    }

    @Override
    void bind(final int scene, final int member) {
        if (mAtlas.mPage == AtlasWalk.Page.DEPTH_NOTES) {
            bindDescent();
        } else if (member == 0) {
            bindPlace(scene);
        } else {
            bindDetail(scene, member);
        }
    }

    private void bindPlace(final int scene) {
        final String name = mAtlas.mPlaces[scene];
        final String observation = mAtlas.mNotes[scene];
        final String station = getResources().getString(R.string.atlas_station, scene + 1);
        mNotes[0].show(station, name, observation);
        setContentDescription(
                getResources().getString(R.string.atlas_card_label, name, observation));
    }

    private void bindDetail(final int scene, final int member) {
        final String detail = mAtlas.detailAt(scene, member);
        mNotes[0].show(mAtlas.mPlaces[scene], detail, null);
        setContentDescription(
                getResources().getString(R.string.atlas_card_label, mAtlas.mPlaces[scene], detail));
    }

    private void bindDescent() {
        for (int index = 0; index < mNotes.length; index++) {
            final String station = getResources().getString(R.string.atlas_station, index + 1);
            mNotes[index].show(station, mAtlas.mDepths[index], mAtlas.mDepthNotes[index]);
        }
        setContentDescription(getResources().getString(R.string.atlas_descent_label));
    }

    /** Passage can show the short caption between two neighboring captions in one viewport. */
    static final class Reserve
            implements View.OnLayoutChangeListener,
                    View.OnAttachStateChangeListener,
                    MessageQueue.IdleHandler,
                    Runnable {
        private static final int VISIBLE_CAPTIONS = 3;
        private final AtlasAdapter mAtlas;
        private final ArrayDeque<AtlasCaption> mReady = new ArrayDeque<>(VISIBLE_CAPTIONS - 1);
        private AbstractAdapterView<?, ?> mForeground;
        private int mCreated;

        Reserve(final AbstractAdapterView<?, ?> foreground, final AtlasAdapter atlas) {
            mForeground = foreground;
            mAtlas = atlas;
            foreground.addOnLayoutChangeListener(this);
            foreground.addOnAttachStateChangeListener(this);
        }

        AtlasCaption take(final ViewGroup parent) {
            final AtlasCaption ready = mReady.pollFirst();
            if (ready != null) return ready;
            return create(parent);
        }

        private AtlasCaption create(final ViewGroup parent) {
            mCreated++;
            return new AtlasCaption(parent, mAtlas);
        }

        @Override
        public void onLayoutChange(
                final View view,
                final int left,
                final int top,
                final int right,
                final int bottom,
                final int oldLeft,
                final int oldTop,
                final int oldRight,
                final int oldBottom) {
            view.removeOnLayoutChangeListener(this);
            view.postOnAnimation(this);
        }

        @Override
        public void run() {
            if (needsCaption()) Looper.myQueue().addIdleHandler(this);
        }

        @Override
        public boolean queueIdle() {
            if (needsCaption()) {
                mReady.addLast(create(mForeground));
                if (needsCaption()) mForeground.postOnAnimation(this);
            }
            return false;
        }

        private boolean needsCaption() {
            return mForeground != null
                    && mForeground.getAdapter() == mAtlas
                    && mCreated < VISIBLE_CAPTIONS
                    && mReady.size() < VISIBLE_CAPTIONS - 1;
        }

        @Override
        public void onViewAttachedToWindow(final View view) {}

        @Override
        public void onViewDetachedFromWindow(final View view) {
            view.removeCallbacks(this);
            Looper.myQueue().removeIdleHandler(this);
            view.removeOnAttachStateChangeListener(this);
            view.removeOnLayoutChangeListener(this);
            mReady.clear();
            mForeground = null;
        }
    }

    private static final class Note {
        private final TextView mStation;
        private final TextView mPlace;
        private final TextView mObservation;

        Note(final View card) {
            mStation = card.findViewById(R.id.atlas_station);
            mPlace = card.findViewById(R.id.atlas_place);
            mObservation = card.findViewById(R.id.atlas_observation);
        }

        void show(final String station, final String place, final String observation) {
            mStation.setText(station);
            mPlace.setText(place);
            mObservation.setText(observation);
            mObservation.setVisibility(observation == null ? View.GONE : View.VISIBLE);
        }
    }
}
