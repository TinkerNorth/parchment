// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package android.util;

public interface AttributeSet {
    int getAttributeCount();

    int getAttributeNameResource(int index);

    boolean getAttributeBooleanValue(int index, boolean defaultValue);
}
