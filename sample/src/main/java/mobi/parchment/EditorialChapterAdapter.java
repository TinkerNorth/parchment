// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import mobi.parchment.generated.EditorialArticleRowFactory;
import mobi.parchment.generated.EditorialChapterHeaderFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.StableIdLookup;
import mobi.parchment.widget.adapterview.TypedViewFactory;

public final class EditorialChapterAdapter extends IncrementalAdapter
        implements StableIdLookup, TypedViewFactory {
    public static final int VIEW_TYPE_HEADER = 0;
    public static final int VIEW_TYPE_ARTICLE = 1;
    public static final int VIEW_TYPE_COUNT = 2;
    public static final long HEADER_STABLE_ID = 0L;

    interface OnHeaderClickListener {
        void onChapterHeaderClicked(int chapterKey);
    }

    private final Resources mResources;
    private final EditorialIssueModels.Chapter mChapter;
    @Nullable private final TypedViewFactory mHeaderFactory;
    @Nullable private final TypedViewFactory mArticleFactory;
    private final OnHeaderClickListener mHeaderClickListener;
    private final View.OnClickListener mHeaderRowClickRelay;
    private boolean mExpanded = true;

    EditorialChapterAdapter(
            final Resources resources,
            final EditorialIssueModels.Chapter chapter,
            final OnHeaderClickListener headerClickListener) {
        this(
                resources,
                chapter,
                EditorialChapterHeaderFactory.INSTANCE,
                EditorialArticleRowFactory.INSTANCE,
                headerClickListener);
    }

    EditorialChapterAdapter(
            final Resources resources,
            final EditorialIssueModels.Chapter chapter,
            @Nullable final TypedViewFactory headerFactory,
            @Nullable final TypedViewFactory articleFactory,
            final OnHeaderClickListener headerClickListener) {
        mResources = resources;
        mChapter = chapter;
        mHeaderFactory = headerFactory;
        mArticleFactory = articleFactory;
        mHeaderClickListener = headerClickListener;
        mHeaderRowClickRelay = new HeaderClickRelay(this);
    }

    int getChapterKey() {
        return mChapter.mKey;
    }

    String getChapterTitle() {
        return mChapter.mTitle;
    }

    int getArticleCount() {
        return mChapter.mArticles.size();
    }

    boolean isExpanded() {
        return mExpanded;
    }

    void setExpanded(final boolean expanded) {
        if (mExpanded == expanded) {
            return;
        }
        mExpanded = expanded;
        notifyItemRangeChanged(0, 1, Boolean.valueOf(expanded));
    }

    void syncExpandedWithoutNotify(final boolean expanded) {
        mExpanded = expanded;
    }

    @Override
    public int getCount() {
        return 1 + mChapter.mArticles.size();
    }

    @Override
    public Object getItem(final int position) {
        if (position == 0) {
            return mChapter;
        }
        return mChapter.mArticles.get(position - 1);
    }

    @Override
    public long getItemId(final int position) {
        if (position == 0) {
            return HEADER_STABLE_ID;
        }
        return mChapter.mArticles.get(position - 1).mId;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public int positionForStableId(final long id) {
        if (id == HEADER_STABLE_ID) {
            return 0;
        }
        for (int index = 0; index < mChapter.mArticles.size(); index++) {
            if (mChapter.mArticles.get(index).mId == id) {
                return index + 1;
            }
        }
        return -1;
    }

    @Override
    public int getViewTypeCount() {
        return VIEW_TYPE_COUNT;
    }

    @Override
    public int getItemViewType(final int position) {
        return position == 0 ? VIEW_TYPE_HEADER : VIEW_TYPE_ARTICLE;
    }

    @Override
    @NonNull
    public View createView(
            @NonNull final Context context, final ViewGroup parent, final int viewType) {
        if (viewType == VIEW_TYPE_HEADER) {
            if (mHeaderFactory != null) {
                return mHeaderFactory.createView(context, parent, viewType);
            }
            return LayoutInflater.from(context)
                    .inflate(R.layout.editorial_chapter_header, parent, false);
        }
        if (viewType == VIEW_TYPE_ARTICLE) {
            if (mArticleFactory != null) {
                return mArticleFactory.createView(context, parent, viewType);
            }
            return LayoutInflater.from(context)
                    .inflate(R.layout.editorial_article_row, parent, false);
        }
        throw new IllegalArgumentException("Unsupported viewType: " + viewType);
    }

    @Override
    public View getView(final int position, final View convertView, final ViewGroup parent) {
        final int viewType = getItemViewType(position);
        final View row =
                convertView != null
                        ? convertView
                        : createView(parent.getContext(), parent, viewType);
        if (viewType == VIEW_TYPE_HEADER) {
            bindHeader(row, mExpanded);
        } else {
            bindArticle(row, mChapter.mArticles.get(position - 1));
        }
        return row;
    }

    @Override
    public View getView(
            final int position,
            final View convertView,
            final ViewGroup parent,
            final Object payload) {
        if (position == 0 && convertView != null && payload instanceof Boolean) {
            bindHeaderState(convertView, ((Boolean) payload).booleanValue());
            return convertView;
        }
        return getView(position, convertView, parent);
    }

    private void bindHeader(final View row, final boolean expanded) {
        row.<TextView>findViewById(R.id.editorial_chapter_header_title).setText(mChapter.mTitle);
        row.setOnClickListener(mHeaderRowClickRelay);
        bindHeaderState(row, expanded);
    }

    private void bindHeaderState(final View row, final boolean expanded) {
        final int articleCount = mChapter.mArticles.size();
        final TextView stateView = row.findViewById(R.id.editorial_chapter_header_state);
        stateView.setText(
                mResources.getString(
                        expanded
                                ? R.string.editorial_chapter_state_expanded
                                : R.string.editorial_chapter_state_collapsed,
                        articleCount));
        row.setContentDescription(
                mResources.getQuantityString(
                        expanded
                                ? R.plurals.editorial_chapter_a11y_expanded
                                : R.plurals.editorial_chapter_a11y_collapsed,
                        articleCount,
                        mChapter.mTitle,
                        articleCount));
    }

    private void bindArticle(final View row, final EditorialIssueModels.Article article) {
        row.<CoastImage>findViewById(R.id.editorial_article_art)
                .show(article.mArtworkRes, article.mCrop);
        row.<TextView>findViewById(R.id.editorial_article_title).setText(article.mTitle);
        row.<TextView>findViewById(R.id.editorial_article_meta).setText(article.mMeta);
        row.setContentDescription(
                mResources.getString(
                        R.string.editorial_article_a11y, article.mTitle, article.mMeta));
    }

    private static final class HeaderClickRelay implements View.OnClickListener {
        private final EditorialChapterAdapter mAdapter;

        private HeaderClickRelay(final EditorialChapterAdapter adapter) {
            mAdapter = adapter;
        }

        @Override
        public void onClick(final View view) {
            if (mAdapter.mHeaderClickListener != null) {
                mAdapter.mHeaderClickListener.onChapterHeaderClicked(mAdapter.mChapter.mKey);
            }
        }
    }
}
