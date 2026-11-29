// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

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
        return new GridPatternGroupDefinition(isVerticalScroll, gridPatternItemDefinitions);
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
    }

    private boolean hasNoGridPatternGroupDefinition() {
        return mGridPatternGroupDefinitions.isEmpty();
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
                getGridPatternGroupDefinitionForAdapterPosition(adapterPosition);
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
        final int positionLimit = Math.min(adapterCount, adapterPosition + numberOfItems);
        for (int position = adapterPosition; position < positionLimit; position++) {
            final int gridPatternItemDefinitionPosition = position - adapterPosition;
            final int maxMeasureWidth =
                    gridPatternGroupDefinition.getItemWidth(
                            viewGroup, cellSpacing, ratio, gridPatternItemDefinitionPosition);
            final int maxMeasureHeight =
                    gridPatternGroupDefinition.getItemHeight(
                            viewGroup, cellSpacing, ratio, gridPatternItemDefinitionPosition);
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
        final int limit = views.size();
        for (int index = 0; index < limit; index++) {
            final View view = views.get(index);
            final int itemLeft =
                    gridPatternGroupDefinition.getItemLeft(viewGroup, cellSpacing, ratio, index);
            final int itemTop =
                    gridPatternGroupDefinition.getItemTop(viewGroup, cellSpacing, ratio, index);
            final int width =
                    gridPatternGroupDefinition.getItemWidth(viewGroup, cellSpacing, ratio, index);
            final int height =
                    gridPatternGroupDefinition.getItemHeight(viewGroup, cellSpacing, ratio, index);
            final int left = groupLeft + itemLeft;
            final int top = groupTop + itemTop;
            final int right = left + width;
            final int bottom = top + height;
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
        return gridPatternGroupDefinition.getItemHeight(
                viewGroup, cellSpacing, ratio, gridItemPosition);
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
        return gridPatternGroupDefinition.getItemWidth(
                viewGroup, cellSpacing, ratio, gridItemPosition);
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
        for (int index = 0; index < views.size(); index++) {
            final View view = views.get(index);
            final int maxMeasureWidth =
                    gridPatternGroupDefinition.getItemWidth(viewGroup, cellSpacing, ratio, index);
            final int maxMeasureHeight =
                    gridPatternGroupDefinition.getItemHeight(viewGroup, cellSpacing, ratio, index);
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

        int adapterPositionOffset = 0;
        for (int index = 0; index < gridPatternGroupDefinitionPosition; index++) {
            final GridPatternGroupDefinition gridPatternGroupDefinition =
                    mGridPatternGroupDefinitions.get(index);
            final int numberOfItems = gridPatternGroupDefinition.getNumberOfItems();
            adapterPositionOffset += numberOfItems;
        }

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

        int adapterPositionOffset = 0;
        for (int index = 0; index <= gridPatternGroupDefinitionPosition; index++) {
            final GridPatternGroupDefinition gridPatternGroupDefinition =
                    mGridPatternGroupDefinitions.get(index);
            final int numberOfItems = gridPatternGroupDefinition.getNumberOfItems();
            adapterPositionOffset += numberOfItems;
        }

        final int adapterPosition =
                gridPatternGroupDefinitionsRepeated * mNumberOfGridItemsPerRepetition
                        + adapterPositionOffset
                        - 1;

        return adapterPosition;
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

        int position = 0;
        int cellOffsetCounter = 0;
        int cellOffset = 0;

        while (position <= adapterPositionOffset) {
            final GridPatternGroupDefinition gridPatternGroupDefinition =
                    mGridPatternGroupDefinitions.get(cellOffsetCounter);
            final int numberOfItems = gridPatternGroupDefinition.getNumberOfItems();
            position += numberOfItems;
            cellOffset = cellOffsetCounter++;
        }

        final int numberOfCellsRepeated = numberOfRepetitions * mGridPatternGroupDefinitions.size();
        final int cellPosition = numberOfCellsRepeated + cellOffset;
        return cellPosition;
    }

    private GridPatternGroupDefinition getGridPatternGroupDefinitionForAdapterPosition(
            final int adapterPosition) {
        if (hasNoGridPatternGroupDefinition()) {
            return mFallbackGridPatternGroupDefinition;
        }
        int views = 0;

        int index = 0;
        while (views < adapterPosition) {
            final GridPatternGroupDefinition gridPatternGroupDefinition =
                    mGridPatternGroupDefinitions.get(index);
            final int viewsInCell = gridPatternGroupDefinition.getNumberOfItems();
            views += viewsInCell;
            index = (index + 1) % mGridPatternGroupDefinitions.size();
        }
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                mGridPatternGroupDefinitions.get(index);
        return gridPatternGroupDefinition;
    }

    public void clearGridPatternGroupDefinition() {
        if (hasNoGridPatternGroupDefinition()) return;
        final int firstPosition = getFirstDrawnAdapterPosition();
        removeAllGridPatternGroupDefinitions();
        rebuildCellsAt(firstPosition);
    }

    private void removeAllGridPatternGroupDefinitions() {
        mGridPatternGroupDefinitions.clear();
        mNumberOfGridItemsPerRepetition = NO_ITEMS;
    }
}
