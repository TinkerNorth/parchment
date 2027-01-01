// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.editorial;

import android.content.res.Resources;
import android.os.Bundle;
import android.util.SparseArray;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.data.EditorialIssueModels;
import mobi.parchment.domain.editorial.EditorialSectionIndex;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.SectionScrubber;

final class EditorialChapterStore {
    private final Resources mResources;
    private final EditorialChapterAdapter.OnHeaderClickListener mHeaderListener;
    private final SparseArray<EditorialChapterAdapter> mChapterAdapters = new SparseArray<>();
    private final SectionAdapter mIssueAdapter =
            new SectionAdapter(
                    EditorialChapterAdapter.VIEW_TYPE_COUNT,
                    SectionAdapter.StableIdMode.ISOLATED,
                    SectionAdapter.ViewTypeMode.SHARED);

    private boolean mHasPreface;

    EditorialChapterStore(
            final Resources resources,
            final EditorialChapterAdapter.OnHeaderClickListener headerListener) {
        mResources = resources;
        mHeaderListener = headerListener;
        final List<EditorialIssueModels.Chapter> chapters =
                EditorialIssueModels.defaultChapters(resources);
        for (int index = 0; index < chapters.size(); index++) {
            installChapter(index, chapters.get(index));
        }
    }

    SectionAdapter adapter() {
        return mIssueAdapter;
    }

    boolean hasPreface() {
        return mHasPreface;
    }

    void restoreState(final boolean hasPreface, @Nullable final Bundle expandedState) {
        if (hasPreface) {
            insertPreface();
        }
        if (expandedState != null) {
            mIssueAdapter.restoreExpandedState(expandedState);
            syncChapterExpandedFlags();
        }
    }

    Bundle saveExpandedState() {
        return mIssueAdapter.saveExpandedState();
    }

    boolean isChapterExpanded(final int chapterKey) {
        return mIssueAdapter.isSectionExpanded(chapterKey);
    }

    void setChapterExpanded(final int chapterKey, final boolean expanded) {
        mIssueAdapter.setSectionExpanded(chapterKey, expanded);
        final EditorialChapterAdapter adapter = mChapterAdapters.get(chapterKey);
        if (adapter != null) {
            adapter.setExpanded(expanded);
        }
    }

    boolean toggleAllChapters() {
        final boolean targetExpanded = !hasAnyExpandedChapter();
        for (int index = 0; index < mIssueAdapter.getSectionCount(); index++) {
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            setChapterExpanded(adapter.getChapterKey(), targetExpanded);
        }
        return targetExpanded;
    }

    boolean hasAnyExpandedChapter() {
        for (int index = 0; index < mIssueAdapter.getSectionCount(); index++) {
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            if (mIssueAdapter.isSectionExpanded(adapter.getChapterKey())) {
                return true;
            }
        }
        return false;
    }

    boolean insertPreface() {
        if (mHasPreface) {
            return false;
        }
        installChapter(0, EditorialIssueModels.prefaceChapter(mResources));
        mHasPreface = true;
        return true;
    }

    void removePreface() {
        if (!mHasPreface) {
            return;
        }
        if (mIssueAdapter.getSectionCount() > 0) {
            final EditorialChapterAdapter first =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(0);
            if (first.getChapterKey() == EditorialIssueModels.CH_PREFACE) {
                mIssueAdapter.removeSection(0);
                mChapterAdapters.remove(EditorialIssueModels.CH_PREFACE);
            }
        }
        mHasPreface = false;
    }

    EditorialSectionIndex buildScrubberSections(final List<SectionScrubber.Section> outSections) {
        final int count = mIssueAdapter.getSectionCount();
        final int[] keys = new int[count];
        final int[] rows = new int[count];
        final String[] titles = new String[count];
        for (int index = 0; index < count; index++) {
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            final int key = adapter.getChapterKey();
            keys[index] = key;
            titles[index] = adapter.getChapterTitle();
            rows[index] = mIssueAdapter.isSectionExpanded(key) ? adapter.getCount() : 1;
        }
        final EditorialSectionIndex index = EditorialSectionIndex.chapters(keys, rows);
        outSections.clear();
        for (int i = 0; i < count; i++) {
            outSections.add(new SectionScrubber.Section(keys[i], titles[i], index.startAt(i)));
        }
        return index;
    }

    List<SectionScrubber.Section> createSectionList() {
        return new ArrayList<>(mIssueAdapter.getSectionCount());
    }

    private void installChapter(final int index, final EditorialIssueModels.Chapter chapter) {
        final EditorialChapterAdapter adapter =
                new EditorialChapterAdapter(mResources, chapter, mHeaderListener);
        mIssueAdapter.insertSection(index, adapter, chapter.mKey);
        mIssueAdapter.setSectionCollapseMode(
                chapter.mKey, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
        mChapterAdapters.put(chapter.mKey, adapter);
    }

    private void syncChapterExpandedFlags() {
        for (int index = 0; index < mIssueAdapter.getSectionCount(); index++) {
            final EditorialChapterAdapter adapter =
                    (EditorialChapterAdapter) mIssueAdapter.getSectionAdapter(index);
            adapter.syncExpandedWithoutNotify(
                    mIssueAdapter.isSectionExpanded(adapter.getChapterKey()));
        }
    }
}
