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

public final class SampleUiDisciplineTest {
    private static final Pattern FORBIDDEN =
            Pattern.compile(
                    "->|::|@(?:[\\w.]+\\.)?Suppress(?:Lint|Warnings)?\\b"
                        + "|\\bnew\\s+(?:[\\w.]+\\.)?(?:TextView|Button|LinearLayout|CheckBox)\\s*\\("
                        + "|\\bnew\\s+[\\w.<>?,\\s]+\\((?:[^();{}]++|\\([^(){};]*\\))*\\)\\s*\\{"
                        + "|\\bresolveColor\\s*\\(");
    private static final Pattern ROUTING =
            Pattern.compile(
                    "\\bstartActivity\\s*\\(|\\b\\w*Activity\\.class\\b|\\bnew\\s+(?:android\\.content\\.)?Intent\\s*\\(");
    private static final Pattern BIND =
            Pattern.compile(
                    "\\b(?:getView|onBindViewHolder|bind\\w*|updatePlaybackFocus)\\s*\\([^;{}]*\\)\\s*\\{");

    @Test
    public void chromeComesFromXmlAndCallbacksAndNavigationHaveNamedOwners() throws IOException {
        final List<String> violations = new ArrayList<>();
        for (final SampleSources source : SampleSources.production()) {
            collect(violations, source, FORBIDDEN);
            if (!source.mType.equals("host.SampleNavigator")) {
                collect(violations, source, ROUTING);
            }
        }
        assertThat(violations).isEmpty();
    }

    @Test
    public void featureAdaptersCacheRowViewsOutsideTheirBindPaths() throws IOException {
        final List<String> violations = new ArrayList<>();
        for (final SampleSources source : SampleSources.production()) {
            final String code = source.mCode;
            if (!source.mType.startsWith("ui.feature.") || !code.contains(" getView(")) continue;
            if (rawLookupInBind(code)) violations.add(source.mType);
        }
        assertThat(violations).isEmpty();
    }

    @Test
    public void examplesAndCommentsDoNotMaskAnonymousCallbacksOrLookupsAfterNestedBlocks() {
        final String example = "/* x::start */ final String xml = \"<!-- x -> y -->\";";
        assertThat(FORBIDDEN.matcher(SampleSources.code(example)).find()).isFalse();
        assertThat(FORBIDDEN.matcher("new Callback(fn()) { public void run() {} }").find())
                .isTrue();
        assertThat(FORBIDDEN.matcher("try (FileOut out = new FileOut(file)) {").find()).isFalse();
        assertThat(
                        rawLookupInBind(
                                "View getView() { if (ready) { return; } row.findViewById(id); }"))
                .isTrue();
        assertThat(
                        rawLookupInBind(
                                "View getView() { return item; } Holder() { item.findViewById(id);"
                                        + " }"))
                .isFalse();
    }

    private static void collect(
            final List<String> violations, final SampleSources source, final Pattern rule) {
        final Matcher match = rule.matcher(source.mCode);
        while (match.find()) {
            violations.add(source.mType + " contains " + match.group());
        }
    }

    private static boolean rawLookupInBind(final String code) {
        final Matcher bind = BIND.matcher(code);
        while (bind.find()) {
            int depth = 1;
            int end = bind.end();
            while (depth > 0 && end < code.length()) {
                final char ch = code.charAt(end++);
                if (ch == '{') depth++;
                if (ch == '}') depth--;
            }
            if (code.substring(bind.end(), end).contains("findViewById")) return true;
        }
        return false;
    }
}
