## Select a row before the first draw

## Restore selection after recreation

The list saves its primary selection separately from [the rows you check](/next/guides/saving-large-selections/). Give the list a unique `android:id` and keep it across recreation. The [Android hierarchy tests](../library/src/androidTest/java/mobi/parchment/widget/adapterview/ImmediateRevealInstrumentedTest.java) save position 12 before the first draw. They restore into an empty list, then load the data with one extra row at the front. With stable IDs, item 1012 stays selected at position 13. Without stable IDs, position 12 now selects item 1011.

## Selection and animated scrolling

In the [list tests](../library/src/test/motion/java/mobi/parchment/widget/adapterview/ImmediateRevealTest.java), snapping is off and position 1 is selected. The list has prefetched row 40 but hasn’t drawn it. Call `scrollToPositionWithOffset(27, 39)` and then `setSelection(40)`. The list keeps position 1 selected and places row 27 exactly 39 pixels from the padded top. If you start `smoothScrollToPosition(27, completion)` instead, selecting the undrawn row during the animation reports `REPLACED` to `completion`.
