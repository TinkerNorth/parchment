// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

import mobi.parchment.showcase.domain.CoastFraming

internal fun travelFarFramingFor(index: Int): CoastFraming =
    if (index == 0 || index == CoastalPlates.AllMeta.lastIndex) {
        CoastFraming.Top
    } else {
        CoastFraming.StandardPrimary
    }
