// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

public final class SamplePackageBoundaryRulesTest {
    private static final String ROOT = "mobi.parchment.";
    private static final String FEATURE = "ui.feature.";
    private static final Pattern REFERENCE =
            Pattern.compile(
                    "\\b(?:androidx?|com\\.bumptech\\.glide|mobi\\.parchment)\\.[\\w.]+\\*?");

    @Test
    public void dependenciesStayInsideTheirLayerOrFlowDownToSharedCode() throws IOException {
        final List<String> violations = new ArrayList<>();
        for (final SampleSources source : SampleSources.production()) {
            final Matcher references = REFERENCE.matcher(source.mCode);
            while (references.find()) {
                final String target = references.group();
                if (!allowed(source.mType, target)) {
                    violations.add(source.mType + " depends on " + target);
                }
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    public void platformReferencesAndIndirectFeatureImportsAreRejected() {
        assertThat(allowed("domain.tv.Policy", "android.os.Bundle")).isFalse();
        assertThat(allowed("domain.tv.Policy", "mobi.parchment.sample.R")).isFalse();
        assertThat(allowed("data.Catalog", "android.view.View")).isFalse();
        assertThat(allowed("playground.Options", "mobi.parchment.data.Topic")).isFalse();
        assertThat(allowed("host.CaptureHooks", "mobi.parchment.SpatialGalleryActivity.EXTRA"))
                .isFalse();
        assertThat(allowed("ui.widget.Card", "mobi.parchment.ui.feature.demo.Catalog")).isFalse();
        assertThat(allowed("ui.feature.home.Rails", "mobi.parchment.ui.feature.home2.Card"))
                .isFalse();
        assertThat(allowed("ui.feature.home.Rails", "mobi.parchment.ui.feature.home.Card"))
                .isTrue();
    }

    private static boolean allowed(final String owner, final String reference) {
        if (owner.startsWith("domain.")) {
            return reference.startsWith(ROOT + "domain.");
        }
        if (!reference.startsWith(ROOT)) {
            return allowsPlatform(owner, reference);
        }
        final String target = reference.substring(ROOT.length());
        if (target.matches("[A-Z]\\w*Activity(?:\\..*)?")) {
            return owner.equals("host.SampleNavigator");
        }
        if (owner.startsWith("playground.")) {
            return target.startsWith("playground.")
                    || target.startsWith("sample.R")
                    || target.startsWith("widget.");
        }
        if (owner.startsWith("data.")) {
            return !target.startsWith("host.") && !target.startsWith("ui.");
        }
        if (owner.startsWith("host.")) {
            return !target.startsWith("ui.")
                    || target.equals("ui.widget.TvControllerHintBar")
                    || target.equals("ui.widget.TvFocusHelper");
        }
        if (owner.startsWith("ui.widget.")) {
            return !target.startsWith(FEATURE)
                    && !target.startsWith("playground.")
                    && (!target.startsWith("host.")
                            || target.equals("host.SampleColors")
                            || target.equals("host.TvMode")
                            || target.equals("host.ArtworkReadiness"));
        }
        if (owner.startsWith(FEATURE)) {
            final String feature = owner.substring(0, owner.indexOf('.', FEATURE.length()) + 1);
            return !target.startsWith(FEATURE) || target.startsWith(feature);
        }
        return owner.endsWith("Activity") && !target.equals("host.CaptureWalkHarness");
    }

    private static boolean allowsPlatform(final String owner, final String target) {
        if (owner.startsWith("data.")) {
            return !target.startsWith("android.view.")
                    && !target.startsWith("android.widget.")
                    && !target.equals("android.app.Activity");
        }
        if (owner.startsWith("ui.widget.") || owner.startsWith("playground.")) {
            return !target.equals("android.app.Activity");
        }
        return true;
    }
}
