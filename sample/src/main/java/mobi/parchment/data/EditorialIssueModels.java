// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import android.content.res.Resources;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import mobi.parchment.sample.R;

public final class EditorialIssueModels {
    public static final int CH_PREFACE = 50;
    public static final int CH_TIDES = 100;
    public static final int CH_HEADLANDS = 200;
    public static final int CH_LIGHTHOUSES = 300;
    public static final int CH_HARBOURS = 400;
    public static final int FEATURE_CHAPTER_KEY = CH_LIGHTHOUSES;
    public static final int FEATURE_ARTICLE_LOCAL_POSITION = 1;

    private EditorialIssueModels() {}

    public static List<Chapter> defaultChapters(final Resources resources) {
        final List<Chapter> chapters = new ArrayList<>(4);
        chapters.add(
                buildChapter(
                        resources,
                        CH_TIDES,
                        R.string.editorial_chapter_tides_title,
                        R.array.editorial_chapter_tides_articles,
                        R.array.editorial_chapter_tides_meta,
                        0));
        chapters.add(
                buildChapter(
                        resources,
                        CH_HEADLANDS,
                        R.string.editorial_chapter_headlands_title,
                        R.array.editorial_chapter_headlands_articles,
                        R.array.editorial_chapter_headlands_meta,
                        1));
        chapters.add(
                buildChapter(
                        resources,
                        CH_LIGHTHOUSES,
                        R.string.editorial_chapter_lighthouses_title,
                        R.array.editorial_chapter_lighthouses_articles,
                        R.array.editorial_chapter_lighthouses_meta,
                        2));
        chapters.add(
                buildChapter(
                        resources,
                        CH_HARBOURS,
                        R.string.editorial_chapter_harbours_title,
                        R.array.editorial_chapter_harbours_articles,
                        R.array.editorial_chapter_harbours_meta,
                        3));
        return Collections.unmodifiableList(chapters);
    }

    public static Chapter prefaceChapter(final Resources resources) {
        return buildChapter(
                resources,
                CH_PREFACE,
                R.string.editorial_chapter_preface_title,
                R.array.editorial_chapter_preface_articles,
                R.array.editorial_chapter_preface_meta,
                4);
    }

    private static Chapter buildChapter(
            final Resources resources,
            final int key,
            final int titleRes,
            final int articlesRes,
            final int metaRes,
            final int artworkOffset) {
        final String title = resources.getString(titleRes);
        final String[] titles = resources.getStringArray(articlesRes);
        final String[] metas = resources.getStringArray(metaRes);
        final int count = Math.min(titles.length, metas.length);
        final List<Article> articles = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final int artwork =
                    CoastalCatalog.artwork((artworkOffset + index) % CoastalCatalog.SCENE_COUNT);
            final int crop = index % CoastalCatalog.TILES;
            articles.add(new Article(index + 1, titles[index], metas[index], artwork, crop));
        }
        return new Chapter(key, title, Collections.unmodifiableList(articles));
    }

    public static final class Chapter {
        public final int mKey;
        public final String mTitle;
        public final List<Article> mArticles;

        Chapter(final int key, final String title, final List<Article> articles) {
            mKey = key;
            mTitle = title;
            mArticles = articles;
        }
    }

    public static final class Article {
        public final int mId;
        public final String mTitle;
        public final String mMeta;
        public final int mArtworkRes;
        public final int mCrop;

        Article(
                final int id,
                final String title,
                final String meta,
                final int artworkRes,
                final int crop) {
            mId = id;
            mTitle = title;
            mMeta = meta;
            mArtworkRes = artworkRes;
            mCrop = crop;
        }
    }
}
