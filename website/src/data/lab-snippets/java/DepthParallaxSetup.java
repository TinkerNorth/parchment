// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs;

import android.view.View;
import android.widget.ImageView;

import mobi.parchment.widget.adapterview.ImageCropParallax;
import mobi.parchment.widget.adapterview.ItemMotionPolicy;
import mobi.parchment.widget.adapterview.ItemMotionPose;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class DepthParallaxSetup {
    // Each row clips an oversized photo. Supply the available travel on either side in pixels.
    public static void bind(ListView<?> feed, int photoId, float overscanPx) {
        ImageCropParallax cropParallax = new ImageCropParallax(0.55f, overscanPx);
        feed.setItemMotionPolicy(
                new ItemMotionPolicy() {
                    @Override
                    public void apply(View view, ItemMotionPose pose) {
                        ImageView photo = view.findViewById(photoId);
                        cropParallax.applyToImageView(photo, pose, overscanPx);
                    }

                    @Override
                    public void reset(View view) {
                        ImageCropParallax.resetImageView(view.findViewById(photoId));
                    }
                });
    }
}
