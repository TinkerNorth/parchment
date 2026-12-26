// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.compiler;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import probe.compiler.generated.CompiledCardRowFactory;

/** Java verification entry point referencing the generated layout factory. */
public final class CompiledRowHolder {
    private CompiledRowHolder() {}

    /** Returns a fresh generated factory instance. */
    public static TypedViewFactory createFactory() {
        return new CompiledCardRowFactory();
    }

    /** Creates an unbound row view via the generated singleton factory. */
    public static View createRow(final Context context, final ViewGroup parent) {
        return CompiledCardRowFactory.INSTANCE.createView(context, parent, 0);
    }
}
