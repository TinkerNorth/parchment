// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package org.xmlpull.v1;

import java.io.IOException;

public interface XmlPullParser {
    int END_DOCUMENT = 1;
    int START_TAG = 2;
    int END_TAG = 3;

    int next() throws XmlPullParserException, IOException;

    int getDepth();

    String getName();
}
