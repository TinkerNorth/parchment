// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.LayoutManagerAttributes;
import mobi.parchment.widget.adapterview.OnSelectedListener;

public class GridPatternLayoutManager extends LayoutManager<GridPatternGroup> {

    private static final int FALLBACK_ITEM_TOP = 0;
    private static final int FALLBACK_ITEM_LEFT = 0;
    private static final int FALLBACK_ITEM_HEIGHT = 1;
    private static final int FALLBACK_ITEM_WIDTH = 1;
    private static final int NO_ITEMS = 0;

    private final List<GridPatternGroupDefinition> mGridPatternGroupDefinitions =
            new ArrayList<GridPatternGroupDefinition>();
    private final GridPatternGroupDefinition mFallbackGridPatternGroupDefinition;
    private final List<Integer> mGroupEnds = new ArrayList<>();
    private int mNumberOfGridItemsPerRepetition;
    private final GridPatternLayoutManagerAttributes mGridPatternLayoutManagerAttributes;

    public GridPatternLayoutManager(
            final ViewGroup viewGroup,
            final OnSelectedListener onSelectedListener,
            final AdapterViewManager adapterViewManager,
            final LayoutManagerAttributes layoutManagerAttributes) {
        super(viewGroup, onSelectedListener, adapterViewManager, layoutManagerAttributes);
        mGridPatternLayoutManagerAttributes =
                (GridPatternLayoutManagerAttributes) layoutManagerAttributes;
        final boolean isVerticalScroll = layoutManagerAttributes.isVertical();
        mFallbackGridPatternGroupDefinition =
                createFallbackGridPatternGroupDefinition(isVerticalScroll);
    }

    private static GridPatternGroupDefinition createFallbackGridPatternGroupDefinition(
            final boolean isVerticalScroll) {
        final GridPatternItemDefinition gridPatternItemDefinition =
                new GridPatternItemDefinition(
                        FALLBACK_ITEM_TOP,
                        FALLBACK_ITEM_LEFT,
                        FALLBACK_ITEM_HEIGHT,
                        FALLBACK_ITEM_WIDTH);
        final List<GridPatternItemDefinition> gridPatternItemDefinitions =
                new ArrayList<GridPatternItemDefinition>();
        gridPatternItemDefinitions.add(gridPatternItemDefinition);
        final GridPatternGroupDefinition fallback =
                new GridPatternGroupDefinition(isVerticalScroll, gridPatternItemDefinitions);
        return new GridPatternGroupDefinition(fallback, isVerticalScroll);
    }

    public void addGridPatternGroupDefinition(
            final GridPatternGroupDefinition gridPatternGroupDefinition) {
        admitGridPatternGroupDefinition(gridPatternGroupDefinition);
    }

    public void setGridPatternGroupDefinitions(
            final List<GridPatternGroupDefinition> gridPatternGroupDefinitions) {
        removeAllGridPatternGroupDefinitions();
        if (gridPatternGroupDefinitions == null) {
            return;
        }
        final List<GridPatternGroupDefinition> gridPatternGroupDefinitionsToAdmit =
                new ArrayList<GridPatternGroupDefinition>(gridPatternGroupDefinitions);
        for (final GridPatternGroupDefinition gridPatternGroupDefinition :
                gridPatternGroupDefinitionsToAdmit) {
            admitGridPatternGroupDefinition(gridPatternGroupDefinition);
        }
    }

    private void admitGridPatternGroupDefinition(
            final GridPatternGroupDefinition gridPatternGroupDefinition) {
        final boolean isVerticalScroll = isVerticalScroll();
        final GridPatternGroupDefinition admittedGridPatternGroupDefinition =
                new GridPatternGroupDefinition(gridPatternGroupDefinition, isVerticalScroll);
        final int numberOfItems = admittedGridPatternGroupDefinition.getNumberOfItems();
        final boolean hasNoItems = numberOfItems == NO_ITEMS;
        if (hasNoItems) {
            return;
        }
        mGridPatternGroupDefinitions.add(admittedGridPatternGroupDefinition);
        mNumberOfGridItemsPerRepetition += numberOfItems;
        mGroupEnds.add(mNumberOfGridItemsPerRepetition);
    }

    private boolean hasNoGridPatternGroupDefinition() {
        return mGridPatternGroupDefinitions.isEmpty();
    }

    @Override
    protected boolean usesStandardCellLayout() {
        return getClass() == GridPatternLayoutManager.class;
    }

    @Override
    public View getLastView(final GridPatternGroup gridPatternGroup) {
        final View lastView = gridPatternGroup.getLastView();
        return lastView;
    }

    @Override
    public View getView(final GridPatternGroup gridPatternGroup) {
        final View representativeView = gridPatternGroup.getFirstView();
        return representativeView;
    }

    @Override
    public View getFirstView(final GridPatternGroup gridPatternGroup) {
        final View firstView = gridPatternGroup.getFirstView();
        return firstView;
    }

    @Override
    public int getCellStart(final GridPatternGroup gridPatternGroup) {
        if (isVerticalScroll()) {
            return gridPatternGroup.getTop();
        }
        return gridPatternGroup.getLeft();
    }

    @Override
    public int getCellEnd(final GridPatternGroup gridPatternGroup) {
        if (isVerticalScroll()) {
            return gridPatternGroup.getBottom();
        }
        return gridPatternGroup.getRight();
    }

    @Override
    public int getCellSize(final GridPatternGroup gridPatternGroup) {
        if (isVerticalScroll()) {
            return gridPatternGroup.getHeight();
        }
        return gridPatternGroup.getWidth();
    }

    @Override
    public int getCellBreadth(final GridPatternGroup gridPatternGroup) {
        return gridPatternGroup.getBreadth();
    }

    @Override
    public int measureBreadth(final ViewGroup viewGroup, final int breadthMeasureSpec) {
        return View.MeasureSpec.getSize(breadthMeasureSpec);
    }

    @Override
    public List<View> getViews(final GridPatternGroup gridPatternGroup) {
        final List<View> views = gridPatternGroup.getViews();
        return views;
    }

    @Override
    public int getCellViewCount(final GridPatternGroup gridPatternGroup) {
        return gridPatternGroup.getNumberOfItems();
    }

    @Override
    public View getCellView(final GridPatternGroup gridPatternGroup, final int viewIndex) {
        return gridPatternGroup.getView(viewIndex);
    }

    @Override
    protected GridPatternGroup getCell(final int adapterPosition) {
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                getGridPatternGroupDefinitionForCellPosition(getCellPosition(adapterPosition));
        final ViewGroup viewGroup = getViewGroup();
        final int cellSpacing = getCellSpacing();
        final float ratio = mGridPatternLayoutManagerAttributes.getRatio();
        final boolean isVerticalScroll = isVerticalScroll();
        final GridPatternGroup gridPatternGroup =
                new GridPatternGroup(
                        gridPatternGroupDefinition,
                        viewGroup,
                        isVerticalScroll,
                        ratio,
                        cellSpacing);

        final AdapterViewManager adapterViewManager = getAdapterViewManager();
        final int adapterCount = adapterViewManager.getAdapterCount();
        final int numberOfItems = gridPatternGroupDefinition.getNumberOfItems();
        final int remaining = adapterCount - adapterPosition;
        final int positionLimit = adapterPosition + Math.min(numberOfItems, remaining);
        final PatternGeometry geometry =
                gridPatternGroupDefinition.geometry(viewGroup, cellSpacing, ratio);
        for (int position = adapterPosition; position < positionLimit; position++) {
            final int gridPatternItemDefinitionPosition = position - adapterPosition;
            final PatternGeometry.Tile tile = geometry.tile(gridPatternItemDefinitionPosition);
            final int maxMeasureWidth = tile.mWidth;
            final int maxMeasureHeight = tile.mHeight;
            final int horizontalMeasureSpec =
                    View.MeasureSpec.makeMeasureSpec(maxMeasureWidth, View.MeasureSpec.EXACTLY);
            final int verticalMeasureSpec =
                    View.MeasureSpec.makeMeasureSpec(maxMeasureHeight, View.MeasureSpec.EXACTLY);
            final View view =
                    adapterViewManager.getView(
                            mViewGroup, position, horizontalMeasureSpec, verticalMeasureSpec);
            gridPatternGroup.addView(view);
        }

        return gridPatternGroup;
    }

    @Override
    protected void offsetCell(final GridPatternGroup group, final int displacement) {
        final int start = getCellStart(group);
        group.setStartOffset(start + displacement);
        super.offsetCell(group, displacement);
    }

    @Override
    public void layoutCell(
            final GridPatternGroup gridPatternGroup,
            final int cellStart,
            final int cellEnd,
            final int firstAdapterPositionInCell,
            final int breadth,
            final int cellSpacing) {
        gridPatternGroup.setStartOffset(cellStart);
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                gridPatternGroup.getGridPatternGroupDefinition();
        final ViewGroup viewGroup = getViewGroup();
        final float ratio = mGridPatternLayoutManagerAttributes.getRatio();
        final boolean vertical = isVerticalScroll();
        final int breadthStart = getStartBreadthPadding();
        final int groupLeft = vertical ? breadthStart : cellStart;
        final int groupTop = vertical ? cellStart : breadthStart;
        final List<View> views = gridPatternGroup.getViews();
        final PatternGeometry geometry =
                gridPatternGroupDefinition.geometry(viewGroup, cellSpacing, ratio);
        final int limit = views.size();
        for (int index = 0; index < limit; index++) {
            final View view = views.get(index);
            final PatternGeometry.Tile tile = geometry.tile(index);
            final int left = groupLeft + tile.mLeft;
            final int top = groupTop + tile.mTop;
            final int right = left + tile.mWidth;
            final int bottom = top + tile.mHeight;
            final int adapterPosition = firstAdapterPositionInCell + index;
            final boolean selected = isViewSelected(adapterPosition);
            view.setSelected(selected);
            view.layout(left, top, right, bottom);
        }
    }

    @Override
    protected int getChildHeightMeasureSpecSize(final int adapterPosition) {
        final int cellPosition = getCellPosition(adapterPosition);
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                getGridPatternGroupDefinitionForCellPosition(cellPosition);
        final int firstAdapterPosition = getFirstAdapterPositionInCell(cellPosition);
        final int gridItemPosition = adapterPosition - firstAdapterPosition;
        final int cellSpacing = getCellSpacing();
        final float ratio = mGridPatternLayoutManagerAttributes.getRatio();
        final ViewGroup viewGroup = getViewGroup();
        final PatternGeometry geometry =
                gridPatternGroupDefinition.geometry(viewGroup, cellSpacing, ratio);
        return geometry.tile(gridItemPosition).mHeight;
    }

    @Override
    protected int getChildWidthMeasureSpecSize(final int adapterPosition) {
        final int cellPosition = getCellPosition(adapterPosition);
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                getGridPatternGroupDefinitionForCellPosition(cellPosition);
        final int firstAdapterPosition = getFirstAdapterPositionInCell(cellPosition);
        final int gridItemPosition = adapterPosition - firstAdapterPosition;
        final int cellSpacing = getCellSpacing();
        final float ratio = mGridPatternLayoutManagerAttributes.getRatio();
        final ViewGroup viewGroup = getViewGroup();
        final PatternGeometry geometry =
                gridPatternGroupDefinition.geometry(viewGroup, cellSpacing, ratio);
        return geometry.tile(gridItemPosition).mWidth;
    }

    @Override
    protected int getCellBreadthUnits(final int cell) {
        final GridPatternGroupDefinition group = getGridPatternGroupDefinitionForCellPosition(cell);
        return isVerticalScroll() ? group.getWidth() : group.getHeight();
    }

    @Override
    protected int getCollectionBreadth() {
        int maximum = 1;
        final int used = Math.min(getCellCount(), mGridPatternGroupDefinitions.size());
        for (int index = 0; index < used; index++) {
            maximum = Math.max(maximum, getCellBreadthUnits(index));
        }
        return maximum;
    }

    @Override
    protected long getCollectionLine(final int cell) {
        if (hasNoGridPatternGroupDefinition()) return cell;
        final int groups = mGridPatternGroupDefinitions.size();
        final int cycles = cell / groups;
        final int remainder = cell % groups;
        long line = 0;
        for (int index = 0; index < groups; index++) {
            final GridPatternGroupDefinition group = mGridPatternGroupDefinitions.get(index);
            final int length = isVerticalScroll() ? group.getHeight() : group.getWidth();
            final long occurrences = (long) cycles + (index < remainder ? 1 : 0);
            line += occurrences * length;
        }
        return line;
    }

    @Override
    protected void getItemBoundsInCell(final int position, final Rect bounds) {
        final int cell = getCellPosition(position);
        final int index = position - getFirstAdapterPositionInCell(cell);
        final GridPatternGroupDefinition group = getGridPatternGroupDefinitionForCellPosition(cell);
        final GridPatternItemDefinition item = group.itemAt(index);
        final int left = item.getLeft();
        final int top = item.getTop();
        bounds.set(left, top, left + item.getWidth(), top + item.getHeight());
    }

    private GridPatternGroupDefinition getGridPatternGroupDefinitionForCellPosition(
            final int cellPosition) {
        if (hasNoGridPatternGroupDefinition()) {
            return mFallbackGridPatternGroupDefinition;
        }
        final int gridPatternGroupDefinitionCount = mGridPatternGroupDefinitions.size();
        final int gridPatternGroupDefinitionPosition =
                cellPosition % gridPatternGroupDefinitionCount;
        return mGridPatternGroupDefinitions.get(gridPatternGroupDefinitionPosition);
    }

    @Override
    public int getChildWidthMeasureSpecMode() {
        return View.MeasureSpec.EXACTLY;
    }

    @Override
    public int getChildHeightMeasureSpecMode() {
        return View.MeasureSpec.EXACTLY;
    }

    @Override
    public void measure(final GridPatternGroup gridPatternGroup, final ViewGroup viewGroup) {
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                gridPatternGroup.getGridPatternGroupDefinition();
        final List<View> views = gridPatternGroup.getViews();
        final AdapterViewManager adapterViewManager = getAdapterViewManager();
        final int cellSpacing = getCellSpacing();
        final float ratio = mGridPatternLayoutManagerAttributes.getRatio();
        final PatternGeometry geometry =
                gridPatternGroupDefinition.geometry(viewGroup, cellSpacing, ratio);
        for (int index = 0; index < views.size(); index++) {
            final View view = views.get(index);
            final PatternGeometry.Tile tile = geometry.tile(index);
            final int maxMeasureWidth = tile.mWidth;
            final int maxMeasureHeight = tile.mHeight;
            final int widthMeasureSpec =
                    View.MeasureSpec.makeMeasureSpec(
                            maxMeasureWidth, getChildWidthMeasureSpecMode());
            final int heightMeasureSpec =
                    View.MeasureSpec.makeMeasureSpec(
                            maxMeasureHeight, getChildHeightMeasureSpecMode());

            adapterViewManager.measureView(view, widthMeasureSpec, heightMeasureSpec);
        }
    }

    @Override
    public View getLastAdapterPositionView(final GridPatternGroup gridPatternGroup) {
        final List<View> views = gridPatternGroup.getViews();
        final int index = views.size() - 1;
        return views.get(index);
    }

    @Override
    public View getFirstAdapterPositionView(final GridPatternGroup gridPatternGroup) {
        final List<View> views = gridPatternGroup.getViews();
        return views.get(0);
    }

    @Override
    protected int getFirstAdapterPositionInCell(final int cellPosition) {
        if (hasNoGridPatternGroupDefinition()) {
            return cellPosition;
        }
        final int gridPatternGroupDefinitionSize = mGridPatternGroupDefinitions.size();
        final int gridPatternGroupDefinitionsRepeated =
                cellPosition / gridPatternGroupDefinitionSize;
        final int gridPatternGroupDefinitionPosition =
                cellPosition % gridPatternGroupDefinitionSize;

        final int adapterPositionOffset =
                gridPatternGroupDefinitionPosition <= 0
                        ? 0
                        : mGroupEnds.get(gridPatternGroupDefinitionPosition - 1);

        final int adapterPosition =
                gridPatternGroupDefinitionsRepeated * mNumberOfGridItemsPerRepetition
                        + adapterPositionOffset;

        return adapterPosition;
    }

    @Override
    protected int getDrawPosition(
            final List<GridPatternGroup> gridPatternGroups, final int drawCellPosition) {

        int drawPosition = 0;

        for (int index = 0; index < drawCellPosition; index++) {
            final GridPatternGroup gridPatternGroup = gridPatternGroups.get(index);
            final int numberOfItems = gridPatternGroup.getNumberOfItems();
            drawPosition += numberOfItems;
        }

        return drawPosition;
    }

    @Override
    protected int getLastAdapterPositionInCell(final int cellPosition) {
        if (hasNoGridPatternGroupDefinition()) {
            return cellPosition;
        }
        final int gridPatternGroupDefinitionSize = mGridPatternGroupDefinitions.size();
        final int gridPatternGroupDefinitionsRepeated =
                cellPosition / gridPatternGroupDefinitionSize;
        final int gridPatternGroupDefinitionPosition =
                cellPosition % gridPatternGroupDefinitionSize;

        final int end =
                gridPatternGroupDefinitionPosition < 0
                        ? 0
                        : mGroupEnds.get(gridPatternGroupDefinitionPosition);
        final long start =
                (long) gridPatternGroupDefinitionsRepeated * mNumberOfGridItemsPerRepetition;
        return (int) Math.min(Integer.MAX_VALUE, start + end - 1);
    }

    @Override
    protected int getCellCount() {
        final AdapterViewManager adapterViewManager = getAdapterViewManager();
        final int adapterCount = adapterViewManager.getAdapterCount();
        if (adapterCount <= 0) {
            return -1;
        }

        final int endPosition = Math.max(0, adapterCount - 1);
        return getCellPosition(endPosition) + 1;
    }

    @Override
    public int getCellPosition(final int adapterPosition) {
        if (hasNoGridPatternGroupDefinition()) {
            return adapterPosition;
        }
        final int adapterPositionOffset = adapterPosition % mNumberOfGridItemsPerRepetition;
        final int numberOfRepetitions = adapterPosition / mNumberOfGridItemsPerRepetition;

        int first = 0;
        int last = mGroupEnds.size() - 1;
        while (first < last) {
            final int middle = first + (last - first) / 2;
            if (adapterPositionOffset < mGroupEnds.get(middle)) {
                last = middle;
            } else {
                first = middle + 1;
            }
        }
        final int numberOfCellsRepeated = numberOfRepetitions * mGridPatternGroupDefinitions.size();
        final int cellPosition = numberOfCellsRepeated + first;
        return cellPosition;
    }

    public void clearGridPatternGroupDefinition() {
        if (hasNoGridPatternGroupDefinition()) return;
        final int firstPosition = getFirstDrawnAdapterPosition();
        removeAllGridPatternGroupDefinitions();
        rebuildCellsAt(firstPosition);
    }

    private void removeAllGridPatternGroupDefinitions() {
        mGroupEnds.clear();
        mGridPatternGroupDefinitions.clear();
        mNumberOfGridItemsPerRepetition = NO_ITEMS;
    }
}
