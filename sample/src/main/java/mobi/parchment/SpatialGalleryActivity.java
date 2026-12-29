// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.bumptech.glide.Glide;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.generated.SpatialGalleryCardFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.CardDeckTouchController;
import mobi.parchment.widget.adapterview.CardTransformPresets;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.MagneticSnapPolicy;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SpatialMotionPolicy;

public final class SpatialGalleryActivity extends Activity {

    public static final String EXTRA_MODE = "mode";

    private static final String STATE_MODE = "spatialMode";
    private static final String STATE_DECK_ORDER = "spatialDeckOrder";
    private static final String STATE_UNDO_IDS = "spatialUndoIds";
    private static final String STATE_UNDO_DIRECTIONS = "spatialUndoDirections";
    private static final String STATE_PINNED_IDS = "spatialPinnedIds";
    private static final String STATE_DECK_CONTROLLER = "spatialDeckController";

    private static final int POOL_CAPACITY = 8;
    private static final int WARM_CARD_COUNT = 6;
    private static final int ITEM_VIEW_CACHE_SIZE = 4;
    private static final int SHELF_CARD_WIDTH_DP = 220;
    private static final int ACCORDION_CARD_WIDTH_DP = 200;
    private static final int CARD_HEIGHT_DP = 280;
    private static final int DECK_CARD_HEIGHT_DP = 264;
    private static final int DECK_MIN_CARD_HEIGHT_DP = 160;
    private static final int DECK_CLEARANCE_DP = 64;
    private static final int DECK_MAX_WIDE_CARD_WIDTH_DP = 420;
    private static final int DECK_MIN_WIDE_CARD_WIDTH_DP = 240;
    private static final float DECK_WIDE_ASPECT_RATIO = 1.45f;
    private static final int PAGER_MAX_WIDE_CARD_WIDTH_DP = 460;
    private static final int PAGER_MIN_WIDE_CARD_WIDTH_DP = 260;
    private static final float PAGER_WIDE_ASPECT_RATIO = 1.55f;
    private static final int PAGER_MIN_HORIZONTAL_PAD_DP = 24;
    private static final int DECK_DEFAULT_HORIZONTAL_PAD_DP = 24;
    private static final int MAGNETIC_CAPTURE_RADIUS_DP = 64;
    private static final int MAGNETIC_ESCAPE_VELOCITY_DP_PER_SEC = 2400;
    private static final float SWIPE_BADGE_GAIN = 1.6f;

    enum Mode {
        COVER_FLOW_3D(R.id.spatial_mode_cover_flow, R.string.spatial_mode_cover_flow),
        CYLINDRICAL_WHEEL(R.id.spatial_mode_cylinder, R.string.spatial_mode_cylinder),
        CARD_CUBE(R.id.spatial_mode_cube, R.string.spatial_mode_cube),
        BOOK_FLIP(R.id.spatial_mode_book, R.string.spatial_mode_book),
        ACCORDION_FOLD(R.id.spatial_mode_accordion, R.string.spatial_mode_accordion),
        HELIX_DEPTH(R.id.spatial_mode_helix, R.string.spatial_mode_helix),
        CARD_DECK(R.id.spatial_mode_deck, R.string.spatial_mode_deck);

        final int mChipId;
        final int mLabelRes;

        Mode(final int chipId, final int labelRes) {
            mChipId = chipId;
            mLabelRes = labelRes;
        }
    }

    private List<SpatialCardAdapter.SpatialCard> mCatalog;
    private final Map<Long, SpatialCardAdapter.SpatialCard> mCardsById = new HashMap<>();
    private final List<Long> mDeckOrder = new ArrayList<>();
    private final Deque<DismissedEntry> mUndoStack = new ArrayDeque<>();
    private final Set<Long> mPinnedIds = new HashSet<>();

    private SharedRowPool mCardPool;
    private AsyncPoolWarmer mPoolWarmer;
    private AdpfWorkloadHintSink mAdpfSink;
    private CardDeckTouchController mDeckController;
    private DeckTouchCallbacks mDeckCallbacks;
    private PinToggleCallback mPinCallback;
    private StageLayoutListener mStageLayoutListener;

    private TextView mStatusView;
    private View mModeStrip;
    private View mDeckControlsBar;
    private Button mUndoButton;
    private FrameLayout mStage;
    private View mSwipeOverlay;
    private TextView mBadgeLike;
    private TextView mBadgeNope;
    private TextView mBadgeSuper;
    private View mDeckEmptyOverlay;
    private TextView mDeckEmptyMessage;
    private View mDeckEmptyResetButton;
    private final Button[] mModeChips = new Button[Mode.values().length];
    @Nullable private TvAudioFeedback mAudio;
    @Nullable private TvControllerHintBar mHintBar;
    private boolean mTvMode;
    private int mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;

    private int mAccentColor;
    private int mOnAccentColor;
    private Mode mMode = Mode.COVER_FLOW_3D;
    @Nullable private String mLastActionText;
    @Nullable private SpatialHostViews.BaseSpatialHostView mActiveHost;
    @Nullable private SpatialCardAdapter mActiveAdapter;
    @Nullable private CaptureHooks.Session mCaptureHarness;
    private int mLastStageWidth;
    private int mLastStageHeight;

    @Override
    protected void onCreate(@Nullable final Bundle savedInstanceState) {
        getTheme().applyStyle(R.style.Playground_AlignedLoop, true);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_spatial_gallery);
        mTvMode = TvMode.isTelevision(this);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            if (mTvMode) {
                actionBar.hide();
            } else {
                actionBar.setDisplayHomeAsUpEnabled(true);
            }
        }
        mAudio = mTvMode ? new TvAudioFeedback(this) : null;

        mAccentColor = SpatialCardAdapter.resolveColor(getResources(), R.color.suite_accent);
        mOnAccentColor = SpatialCardAdapter.resolveColor(getResources(), R.color.suite_on_accent);

        mCatalog = SpatialCardAdapter.buildCatalog(getResources());
        for (int index = 0; index < mCatalog.size(); index++) {
            final SpatialCardAdapter.SpatialCard card = mCatalog.get(index);
            mCardsById.put(Long.valueOf(card.mId), card);
        }
        restoreState(savedInstanceState);

        mCardPool = new SharedRowPool(POOL_CAPACITY);
        mPoolWarmer = new AsyncPoolWarmer(this);
        mPoolWarmer.warm(mCardPool, SpatialGalleryCardFactory.INSTANCE, 0, WARM_CARD_COUNT);
        mAdpfSink = AdpfWorkloadHintSink.create();

        mDeckController = new CardDeckTouchController();
        mDeckController.setAllowedDirections(true, true, true, false);
        mDeckController.setKeyboardControlEnabled(false);
        mDeckController.setTapBackgroundToFocusEnabled(true);
        if (savedInstanceState != null) {
            mDeckController.restoreState(savedInstanceState.getBundle(STATE_DECK_CONTROLLER));
        }
        mDeckCallbacks = new DeckTouchCallbacks(this);
        mDeckController.setOnSwipeProgressListener(mDeckCallbacks);
        mDeckController.setOnCardDismissedListener(mDeckCallbacks);
        mDeckController.setOnCardUndoListener(mDeckCallbacks);
        mDeckController.setOnCardFocusListener(mDeckCallbacks);
        mPinCallback = new PinToggleCallback(this);
        mStageLayoutListener = new StageLayoutListener(this);

        mStatusView = findViewById(R.id.spatial_status);
        mModeStrip = findViewById(R.id.spatial_mode_strip);
        mDeckControlsBar = findViewById(R.id.spatial_deck_controls);
        mUndoButton = findViewById(R.id.spatial_deck_undo);
        mStage = findViewById(R.id.spatial_stage);
        if (mTvMode) {
            applyTvChromeCompactLayout();
        }
        mSwipeOverlay = findViewById(R.id.spatial_swipe_overlay);
        mBadgeLike = findViewById(R.id.spatial_badge_like);
        mBadgeNope = findViewById(R.id.spatial_badge_nope);
        mBadgeSuper = findViewById(R.id.spatial_badge_super);
        mDeckEmptyOverlay = findViewById(R.id.spatial_deck_empty);
        mDeckEmptyMessage = findViewById(R.id.spatial_deck_empty_message);
        mDeckEmptyMessage.setText(
                getResources()
                        .getQuantityString(
                                R.plurals.spatial_deck_empty_message,
                                mCatalog.size(),
                                mCatalog.size()));
        mUndoButton.setText(getString(R.string.spatial_deck_undo, mUndoStack.size()));
        mUndoButton.setEnabled(!mUndoStack.isEmpty());

        final Mode[] modes = Mode.values();
        for (int index = 0; index < modes.length; index++) {
            final Mode mode = modes[index];
            final Button chip = findViewById(mode.mChipId);
            chip.setOnClickListener(new ModeClickListener(this, mode));
            mModeChips[index] = chip;
        }

        final DeckCommandListener deckCommands = new DeckCommandListener(this);
        findViewById(R.id.spatial_deck_nope).setOnClickListener(deckCommands);
        findViewById(R.id.spatial_deck_like).setOnClickListener(deckCommands);
        findViewById(R.id.spatial_deck_super).setOnClickListener(deckCommands);
        mUndoButton.setOnClickListener(deckCommands);
        findViewById(R.id.spatial_deck_reset).setOnClickListener(deckCommands);
        mDeckEmptyResetButton = findViewById(R.id.spatial_deck_empty_reset);
        mDeckEmptyResetButton.setOnClickListener(deckCommands);
        mStage.addOnLayoutChangeListener(mStageLayoutListener);

        if (mTvMode && !CaptureHooks.shouldHideChrome(this)) {
            final LinearLayout root = findViewById(R.id.spatial_root);
            mHintBar =
                    TvControllerHintBar.attachIfTv(
                            root,
                            mMode == Mode.CARD_DECK
                                    ? R.string.tv_hint_spatial_deck
                                    : R.string.tv_hint_spatial_3d,
                            mAudio);
        }

        applyMode(mMode, true);
        mCaptureHarness =
                CaptureHooks.attachSpatial(
                        this,
                        mStage,
                        mActiveHost,
                        mDeckController,
                        mMode == Mode.CARD_DECK,
                        R.id.spatial_status,
                        R.id.spatial_mode_strip,
                        R.id.spatial_deck_controls);
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_MODE, mMode.name());
        outState.putLongArray(STATE_DECK_ORDER, toLongArray(mDeckOrder));
        final int undoCount = mUndoStack.size();
        final long[] undoIds = new long[undoCount];
        final String[] undoDirections = new String[undoCount];
        int index = 0;
        for (final DismissedEntry entry : mUndoStack) {
            undoIds[index] = entry.mCardId;
            undoDirections[index] = entry.mDirection.name();
            index++;
        }
        outState.putLongArray(STATE_UNDO_IDS, undoIds);
        outState.putStringArray(STATE_UNDO_DIRECTIONS, undoDirections);
        outState.putLongArray(STATE_PINNED_IDS, toLongArray(mPinnedIds));
        if (mDeckController != null) {
            outState.putBundle(STATE_DECK_CONTROLLER, mDeckController.saveState());
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mAudio != null) {
            mAudio.onStart();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mAudio != null) {
            mAudio.onResume();
        }
        if (mHintBar != null) {
            mHintBar.refreshSoundChip();
        }
    }

    @Override
    protected void onStop() {
        if (mAudio != null) {
            mAudio.onStop();
        }
        super.onStop();
    }

    @Override
    public void onTrimMemory(final int level) {
        super.onTrimMemory(level);
        Glide.get(this).trimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            if (mCardPool != null) {
                mCardPool.clear();
            }
            if (mPoolWarmer != null) {
                mPoolWarmer.close();
                mPoolWarmer = null;
            }
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        Glide.get(this).clearMemory();
        if (mCardPool != null) {
            mCardPool.clear();
        }
    }

    @Override
    protected void onDestroy() {
        if (mCaptureHarness != null) {
            mCaptureHarness.close();
            mCaptureHarness = null;
        }
        if (mAudio != null) {
            mAudio.release();
            mAudio = null;
        }
        if (mStage != null && mStageLayoutListener != null) {
            mStage.removeOnLayoutChangeListener(mStageLayoutListener);
        }
        if (mDeckController != null) {
            mDeckController.setOnSwipeProgressListener(null);
            mDeckController.setOnCardDismissedListener(null);
            mDeckController.setOnCardUndoListener(null);
            mDeckController.setOnCardFocusListener(null);
            mDeckController.detach();
        }
        if (mActiveHost != null) {
            mActiveHost.setWorkloadHintSink(null);
            mActiveHost.setItemMotionPolicy(null);
            mActiveHost.setAdapter(null);
            mActiveHost = null;
        }
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
        if (mPoolWarmer != null) {
            mPoolWarmer.close();
        }
        if (mCardPool != null) {
            mCardPool.close();
        }
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    public boolean dispatchKeyEvent(final KeyEvent event) {
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKeyCode == keyCode) {
            mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (action == KeyEvent.ACTION_DOWN && event.hasNoModifiers()) {
            if (handleSpatialKeyDown(keyCode, event)) {
                mHandledKeyCode = keyCode;
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleSpatialKeyDown(final int keyCode, final KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_M) {
            if (!mTvMode || TvMode.isEditingText(this)) {
                return false;
            }
            if (event.getRepeatCount() == 0 && mAudio != null) {
                final boolean on = mAudio.toggleUserEnabled();
                if (mHintBar != null) {
                    mHintBar.refreshSoundChip();
                }
                if (on) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            if (event.getRepeatCount() == 0) {
                cycleMode(-1);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_R1 || keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
            if (event.getRepeatCount() == 0) {
                cycleMode(1);
            }
            return true;
        }
        if (mMode == Mode.CARD_DECK) {
            return handleDeckKeyDown(keyCode, event);
        }
        if (TvMode.isConfirmKey(keyCode) && event.getRepeatCount() == 0 && !isFocusInChrome()) {
            final View focused = TvMode.findCurrentFocus(this);
            if (focused != null && focused.getId() == R.id.spatial_card_pin) {
                return false;
            }
            final long cardId = resolveFocused3DCardId();
            if (cardId != AdapterView.INVALID_ROW_ID) {
                onTogglePin(cardId);
                return true;
            }
        }
        return false;
    }

    private boolean handleDeckKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_BUTTON_START) {
            if (!repeating) {
                resetDeck();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_L2) {
            if (!repeating && canUndoDeck()) {
                performUndo();
            }
            return true;
        }
        if ((keyCode == KeyEvent.KEYCODE_BUTTON_B || keyCode == KeyEvent.KEYCODE_DEL)
                && canUndoDeck()) {
            if (!repeating) {
                performUndo();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_X) {
            if (!repeating && !mDeckOrder.isEmpty()) {
                mDeckController.dismiss(CardDeckTouchController.SwipeDirection.LEFT);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            if (!repeating && !mDeckOrder.isEmpty()) {
                mDeckController.dismiss(CardDeckTouchController.SwipeDirection.UP);
            }
            return true;
        }
        if (isFocusInChrome()) {
            return false;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            if (!repeating && !mDeckOrder.isEmpty()) {
                mDeckController.dismiss(CardDeckTouchController.SwipeDirection.RIGHT);
            }
            return true;
        }
        if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                        || keyCode == KeyEvent.KEYCODE_ENTER
                        || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
                && !mDeckOrder.isEmpty()) {
            final View focused = TvMode.findCurrentFocus(this);
            if (focused != null && focused.getId() == R.id.spatial_card_pin) {
                return false;
            }
            if (!repeating) {
                onTogglePin(mDeckOrder.get(0).longValue());
            }
            return true;
        }
        if (!mDeckOrder.isEmpty()) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (!repeating) {
                    mDeckController.dismiss(CardDeckTouchController.SwipeDirection.LEFT);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (!repeating) {
                    mDeckController.dismiss(CardDeckTouchController.SwipeDirection.RIGHT);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (!repeating) {
                    mDeckController.dismiss(CardDeckTouchController.SwipeDirection.UP);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (mHintBar != null && mHintBar.getVisibility() == View.VISIBLE) {
                    if (!repeating && mHintBar.requestFocus(View.FOCUS_DOWN) && mAudio != null) {
                        mAudio.playFocusTick();
                    }
                    return true;
                }
                return false;
            }
        }
        return false;
    }

    private void cycleMode(final int delta) {
        final Mode[] modes = Mode.values();
        final int nextIndex = (mMode.ordinal() + delta + modes.length) % modes.length;
        selectMode(modes[nextIndex]);
        if (mAudio != null) {
            mAudio.playFocusTick();
        }
    }

    private boolean canUndoDeck() {
        return mDeckController.canUndo() || !mUndoStack.isEmpty();
    }

    private boolean isFocusInChrome() {
        final View focused = TvMode.findCurrentFocus(this);
        if (focused == null) {
            return false;
        }
        return isDescendantOf(focused, mModeStrip)
                || isDescendantOf(focused, mDeckControlsBar)
                || isDescendantOf(focused, mDeckEmptyOverlay)
                || (mHintBar != null && isDescendantOf(focused, mHintBar));
    }

    private boolean isFocusInRetainedChrome(final Mode nextMode) {
        final View focused = TvMode.findCurrentFocus(this);
        if (focused == null) {
            return false;
        }
        return isDescendantOf(focused, mModeStrip)
                || (nextMode == Mode.CARD_DECK && isDescendantOf(focused, mDeckControlsBar))
                || (mHintBar != null && isDescendantOf(focused, mHintBar));
    }

    private static boolean isDescendantOf(final View view, @Nullable final View ancestor) {
        if (ancestor == null) {
            return false;
        }
        View current = view;
        while (current != null) {
            if (current == ancestor) {
                return true;
            }
            final android.view.ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private long resolveFocused3DCardId() {
        if (mActiveHost == null || mActiveAdapter == null || mActiveAdapter.getCount() == 0) {
            return AdapterView.INVALID_ROW_ID;
        }
        final View focused = mActiveHost.findFocus();
        if (focused != null && focused != mActiveHost) {
            final int pos = mActiveHost.getPositionForView(focused);
            if (pos >= 0 && pos < mActiveAdapter.getCount()) {
                return mActiveAdapter.getItemId(pos);
            }
        }
        final int selected = mActiveHost.getSelectedItemPosition();
        if (selected >= 0 && selected < mActiveAdapter.getCount()) {
            return mActiveAdapter.getItemId(selected);
        }
        final int first = mActiveHost.getFirstVisiblePosition();
        if (first >= 0 && first < mActiveAdapter.getCount()) {
            return mActiveAdapter.getItemId(first);
        }
        return mActiveAdapter.getItemId(0);
    }

    private void applyTvChromeCompactLayout() {
        final int overscanH = TvMode.overscanHorizontalPx(this);
        final int topPad = TvMode.overscanVerticalPx(this);
        final int smallPad = TvMode.dpPx(this, 2);
        mStatusView.setPadding(overscanH, topPad, overscanH, smallPad);
        mModeStrip.setPadding(overscanH, smallPad, overscanH, smallPad);
        mDeckControlsBar.setPadding(overscanH, smallPad, overscanH, smallPad);
        final int chipMinHeight = TvMode.dpPx(this, 40);
        final int chipPadV = TvMode.dpPx(this, 4);
        for (final Mode mode : Mode.values()) {
            final Button chip = findViewById(mode.mChipId);
            if (chip != null) {
                chip.setMinHeight(chipMinHeight);
                chip.setMinimumHeight(chipMinHeight);
                chip.setPadding(chip.getPaddingLeft(), chipPadV, chip.getPaddingRight(), chipPadV);
            }
        }
    }

    @Nullable
    TvAudioFeedback audioForTest() {
        return mAudio;
    }

    int activeCardWidthPxForTest() {
        return mActiveAdapter == null ? 0 : mActiveAdapter.cardWidthPx();
    }

    Mode currentMode() {
        return mMode;
    }

    @Nullable
    SpatialHostViews.BaseSpatialHostView activeHost() {
        return mActiveHost;
    }

    CardDeckTouchController deckController() {
        return mDeckController;
    }

    @Nullable
    SpatialCardAdapter activeAdapter() {
        return mActiveAdapter;
    }

    @Nullable
    AdpfWorkloadHintSink adpfSink() {
        return mAdpfSink;
    }

    int pinnedCount() {
        return mPinnedIds.size();
    }

    int undoCount() {
        return mUndoStack.size();
    }

    int deckRemainingCount() {
        return mDeckOrder.size();
    }

    private void restoreState(@Nullable final Bundle savedInstanceState) {
        mDeckOrder.clear();
        mUndoStack.clear();
        mPinnedIds.clear();
        if (savedInstanceState == null) {
            final Intent intent = getIntent();
            final Mode launchMode =
                    parseMode(intent == null ? null : intent.getStringExtra(EXTRA_MODE));
            if (launchMode != null) {
                mMode = launchMode;
            }
            resetDeckOrderToCatalog();
            return;
        }
        final String savedMode = savedInstanceState.getString(STATE_MODE);
        if (savedMode != null) {
            try {
                mMode = Mode.valueOf(savedMode);
            } catch (final IllegalArgumentException ignored) {
                mMode = Mode.COVER_FLOW_3D;
            }
        }
        final long[] savedDeckOrder = savedInstanceState.getLongArray(STATE_DECK_ORDER);
        if (savedDeckOrder != null) {
            final Set<Long> seen = new HashSet<>();
            for (int index = 0; index < savedDeckOrder.length; index++) {
                final Long id = Long.valueOf(savedDeckOrder[index]);
                if (mCardsById.containsKey(id) && seen.add(id)) {
                    mDeckOrder.add(id);
                }
            }
        } else {
            resetDeckOrderToCatalog();
        }
        final long[] undoIds = savedInstanceState.getLongArray(STATE_UNDO_IDS);
        final String[] undoDirections = savedInstanceState.getStringArray(STATE_UNDO_DIRECTIONS);
        if (undoIds != null) {
            for (int index = 0; index < undoIds.length; index++) {
                final long cardId = undoIds[index];
                if (!mCardsById.containsKey(Long.valueOf(cardId))) {
                    continue;
                }
                final CardDeckTouchController.SwipeDirection direction =
                        undoDirections != null && index < undoDirections.length
                                ? parseDirection(undoDirections[index])
                                : CardDeckTouchController.SwipeDirection.RIGHT;
                mUndoStack.addLast(new DismissedEntry(cardId, direction));
            }
        }
        final long[] pinnedIds = savedInstanceState.getLongArray(STATE_PINNED_IDS);
        if (pinnedIds != null) {
            for (int index = 0; index < pinnedIds.length; index++) {
                final Long id = Long.valueOf(pinnedIds[index]);
                if (mCardsById.containsKey(id)) {
                    mPinnedIds.add(id);
                }
            }
        }
    }

    private void resetDeckOrderToCatalog() {
        mDeckOrder.clear();
        for (int index = 0; index < mCatalog.size(); index++) {
            mDeckOrder.add(Long.valueOf(mCatalog.get(index).mId));
        }
    }

    void selectMode(final Mode nextMode) {
        if (mMode == nextMode && mActiveHost != null) {
            return;
        }
        mLastActionText = null;
        applyMode(nextMode, false);
    }

    private void applyMode(final Mode mode, final boolean initial) {
        final boolean focusWasInChrome = !initial && isFocusInRetainedChrome(mode);
        mMode = mode;
        detachActiveHost();
        updateModeChips();
        updateSwipeBadges(0f, 0f, 0f);

        final int stageWidth = resolveStageWidth();
        final int stageHeight = resolveStageHeight();
        mLastStageWidth = stageWidth;
        mLastStageHeight = stageHeight;

        final SpatialHostViews.BaseSpatialHostView host = createHostForMode(mode);
        configureHostPerformance(host, mode);
        final int cardWidth = computeCardWidthPx(mode, stageWidth, stageHeight);
        final int cardHeight = computeCardHeightPx(mode, stageHeight);
        if (host instanceof SpatialHostViews.PagerHostView) {
            final int horizontalPad = Math.max(0, (stageWidth - cardWidth) / 2);
            ((SpatialHostViews.PagerHostView) host).applyHorizontalPadding(horizontalPad);
        } else if (host instanceof SpatialHostViews.DeckHostView) {
            final int horizontalPad =
                    cardWidth > 0
                            ? Math.max(0, (stageWidth - cardWidth) / 2)
                            : dpPx(DECK_DEFAULT_HORIZONTAL_PAD_DP);
            ((SpatialHostViews.DeckHostView) host).applyHorizontalPadding(horizontalPad);
        }

        final List<SpatialCardAdapter.SpatialCard> items =
                mode == Mode.CARD_DECK ? resolveDeckCards() : mCatalog;
        final SpatialCardAdapter adapter =
                new SpatialCardAdapter(
                        getResources(),
                        mCardPool,
                        items,
                        mPinnedIds,
                        cardWidth,
                        cardHeight,
                        mTvMode,
                        mPinCallback);
        adapter.setDeckMode(mode == Mode.CARD_DECK);
        host.setAdapter(adapter);
        host.setItemMotionPolicy(policyForMode(mode));
        if (mode != Mode.CARD_DECK) {
            host.setFocusAlignment(SnapAlignment.CENTER);
            if (mTvMode) {
                host.setOnItemClickListener(new PinItemClickListener(this));
            }
        }
        if (mAudio != null) {
            if (mode == Mode.CARD_DECK) {
                mAudio.manageSystemSoundSuppression(host);
            } else {
                mAudio.manageNavigationAudio(host);
            }
        }

        final FrameLayout.LayoutParams hostParams =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        mStage.addView(host, 0, hostParams);
        mActiveHost = host;
        mActiveAdapter = adapter;

        final boolean deckMode = mode == Mode.CARD_DECK;
        final boolean hideChrome = CaptureHooks.shouldHideChrome(this);
        mDeckControlsBar.setVisibility(deckMode && !hideChrome ? View.VISIBLE : View.GONE);
        mSwipeOverlay.setVisibility(deckMode ? View.VISIBLE : View.GONE);
        if (mHintBar != null) {
            mHintBar.setHintText(
                    deckMode ? R.string.tv_hint_spatial_deck : R.string.tv_hint_spatial_3d);
        }
        if (deckMode) {
            mDeckController.attach(host);
            if (!mDeckOrder.isEmpty()) {
                centerDeckTopCard();
            }
            updateDeckChrome();
        } else {
            mDeckEmptyOverlay.setVisibility(View.GONE);
        }
        if (!initial) {
            host.refreshItemMotion();
        }
        if (mTvMode && !focusWasInChrome) {
            if (deckMode && mDeckOrder.isEmpty()) {
                focusDeckEmptyReset();
            } else {
                TvFocusHelper.requestInitialContentFocus(host);
            }
        }
        updateStatusText();
    }

    private void detachActiveHost() {
        if (mDeckController != null && mDeckController.isAttached()) {
            mDeckController.detach();
        }
        if (mActiveHost != null) {
            if (mAudio != null) {
                mAudio.unmanageSystemSoundSuppression(mActiveHost);
            }
            mActiveHost.setWorkloadHintSink(null);
            mActiveHost.setItemMotionPolicy(null);
            mActiveHost.setAdapter(null);
            mStage.removeView(mActiveHost);
            mActiveHost = null;
        }
        mActiveAdapter = null;
    }

    private SpatialHostViews.BaseSpatialHostView createHostForMode(final Mode mode) {
        switch (mode) {
            case CYLINDRICAL_WHEEL:
                return new SpatialHostViews.CircularWheelHostView(this);
            case CARD_CUBE:
            case BOOK_FLIP:
                return new SpatialHostViews.PagerHostView(this);
            case ACCORDION_FOLD:
                return new SpatialHostViews.AccordionHostView(this);
            case CARD_DECK:
                return new SpatialHostViews.DeckHostView(this);
            case COVER_FLOW_3D:
            case HELIX_DEPTH:
            default:
                return new SpatialHostViews.ShelfHostView(this);
        }
    }

    private static SpatialMotionPolicy policyForMode(final Mode mode) {
        switch (mode) {
            case CYLINDRICAL_WHEEL:
                return CardTransformPresets.cylindricalWheel();
            case CARD_CUBE:
                return CardTransformPresets.cardCube();
            case BOOK_FLIP:
                return CardTransformPresets.bookFlip();
            case ACCORDION_FOLD:
                return CardTransformPresets.accordionFold();
            case HELIX_DEPTH:
                return CardTransformPresets.helixDepthWheel();
            case CARD_DECK:
                return CardTransformPresets.cardDeckStack();
            case COVER_FLOW_3D:
            default:
                return CardTransformPresets.coverFlow3D();
        }
    }

    private void configureHostPerformance(
            final SpatialHostViews.BaseSpatialHostView host, final Mode mode) {
        host.setWorkloadHintSink(mAdpfSink);
        host.setGpuWorkloadHintsEnabled(true);
        host.setHapticDetentConfig(HapticDetentConfig.defaults());
        host.setItemViewCacheSize(ITEM_VIEW_CACHE_SIZE);
        host.setItemPrefetchEnabled(true);
        host.setTouchPredictionEnabled(true);
        if (mode == Mode.COVER_FLOW_3D
                || mode == Mode.CYLINDRICAL_WHEEL
                || mode == Mode.ACCORDION_FOLD
                || mode == Mode.HELIX_DEPTH) {
            host.setTapToSnapEnabled(true);
            host.setMagneticSnapPolicy(
                    new MagneticSnapPolicy(
                            dpPx(MAGNETIC_CAPTURE_RADIUS_DP),
                            dpPx(MAGNETIC_ESCAPE_VELOCITY_DP_PER_SEC)));
        }
    }

    private void updateModeChips() {
        final Mode[] modes = Mode.values();
        for (int index = 0; index < modes.length; index++) {
            final boolean selected = modes[index] == mMode;
            final Button chip = mModeChips[index];
            chip.setSelected(selected);
            chip.setBackground(
                    getDrawable(
                            selected ? R.drawable.suite_primary_button : R.drawable.suite_card));
            chip.setTextColor(selected ? mOnAccentColor : mAccentColor);
        }
    }

    void onStageSizeChanged(final int width, final int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        if (width == mLastStageWidth && height == mLastStageHeight) {
            return;
        }
        mLastStageWidth = width;
        mLastStageHeight = height;
        if (mActiveHost == null || mActiveAdapter == null) {
            return;
        }
        final boolean focusWasInChrome = isFocusInRetainedChrome(mMode);
        final int cardWidth = computeCardWidthPx(mMode, width, height);
        final int cardHeight = computeCardHeightPx(mMode, height);
        final boolean dimensionsChanged =
                cardWidth != mActiveAdapter.cardWidthPx()
                        || cardHeight != mActiveAdapter.cardHeightPx();
        if (mActiveHost instanceof SpatialHostViews.PagerHostView) {
            final int horizontalPad = Math.max(0, (width - cardWidth) / 2);
            ((SpatialHostViews.PagerHostView) mActiveHost).applyHorizontalPadding(horizontalPad);
        } else if (mActiveHost instanceof SpatialHostViews.DeckHostView) {
            final int horizontalPad =
                    cardWidth > 0
                            ? Math.max(0, (width - cardWidth) / 2)
                            : dpPx(DECK_DEFAULT_HORIZONTAL_PAD_DP);
            ((SpatialHostViews.DeckHostView) mActiveHost).applyHorizontalPadding(horizontalPad);
        }
        mActiveAdapter.setCardDimensions(cardWidth, cardHeight);
        if (mMode == Mode.CARD_DECK) {
            centerDeckTopCard();
        }
        mActiveHost.refreshItemMotion();
        if (mTvMode && dimensionsChanged && !focusWasInChrome) {
            if (mMode == Mode.CARD_DECK && mDeckOrder.isEmpty()) {
                focusDeckEmptyReset();
            } else if (mMode == Mode.CARD_DECK) {
                focusDeckTopCardAfterRelayout();
            } else {
                TvFocusHelper.requestInitialContentFocus(mActiveHost);
            }
        }
    }

    void onTogglePin(final long cardId) {
        final Long key = Long.valueOf(cardId);
        final boolean nowPinned;
        if (mPinnedIds.contains(key)) {
            mPinnedIds.remove(key);
            nowPinned = false;
        } else {
            mPinnedIds.add(key);
            nowPinned = true;
        }
        if (mActiveAdapter != null) {
            mActiveAdapter.updatePinnedState(mActiveHost, mPinnedIds);
        }
        final SpatialCardAdapter.SpatialCard card = mCardsById.get(key);
        if (card != null) {
            mLastActionText =
                    getString(
                            nowPinned
                                    ? R.string.spatial_action_pinned
                                    : R.string.spatial_action_unpinned,
                            card.mTitle);
        }
        if (mAudio != null) {
            mAudio.playSelectChime();
        }
        updateStatusText();
    }

    void handleDeckCommand(final int viewId) {
        if (mMode != Mode.CARD_DECK) {
            return;
        }
        if (viewId == R.id.spatial_deck_nope) {
            mDeckController.dismiss(CardDeckTouchController.SwipeDirection.LEFT);
        } else if (viewId == R.id.spatial_deck_like) {
            mDeckController.dismiss(CardDeckTouchController.SwipeDirection.RIGHT);
        } else if (viewId == R.id.spatial_deck_super) {
            mDeckController.dismiss(CardDeckTouchController.SwipeDirection.UP);
        } else if (viewId == R.id.spatial_deck_undo) {
            performUndo();
        } else if (viewId == R.id.spatial_deck_reset || viewId == R.id.spatial_deck_empty_reset) {
            resetDeck();
        }
    }

    private void performUndo() {
        if (mDeckController.canUndo()) {
            mDeckController.undoLastDismiss();
            return;
        }
        if (mUndoStack.isEmpty()) {
            return;
        }
        final DismissedEntry restored = mUndoStack.removeLast();
        restoreCardToDeckTop(restored.mCardId);
    }

    private void resetDeck() {
        mDeckController.clearUndoHistory();
        mUndoStack.clear();
        resetDeckOrderToCatalog();
        updateSwipeBadges(0f, 0f, 0f);
        if (mActiveAdapter != null) {
            mActiveAdapter.setCards(resolveDeckCards());
        }
        centerDeckTopCard();
        mLastActionText = getString(R.string.spatial_action_reset);
        updateDeckChrome();
        if (mTvMode) {
            focusDeckTopCardAfterRelayout();
        }
        updateStatusText();
    }

    void updateSwipeBadges(final float likeAlpha, final float nopeAlpha, final float superAlpha) {
        if (Float.compare(mBadgeLike.getAlpha(), likeAlpha) != 0) {
            mBadgeLike.setAlpha(likeAlpha);
        }
        if (Float.compare(mBadgeNope.getAlpha(), nopeAlpha) != 0) {
            mBadgeNope.setAlpha(nopeAlpha);
        }
        if (Float.compare(mBadgeSuper.getAlpha(), superAlpha) != 0) {
            mBadgeSuper.setAlpha(superAlpha);
        }
    }

    void onDeckCardDismissed(
            final long itemId, @NonNull final CardDeckTouchController.SwipeDirection direction) {
        final Long target = resolveDismissedId(itemId);
        if (target == null) {
            return;
        }
        final boolean retainDeckFocus = mTvMode && !isFocusInChrome();
        mDeckOrder.remove(target);
        mUndoStack.addLast(new DismissedEntry(target.longValue(), direction));
        if (mActiveAdapter != null) {
            mActiveAdapter.setCards(resolveDeckCards());
        }
        if (!mDeckOrder.isEmpty()) {
            centerDeckTopCard();
        }
        updateSwipeBadges(0f, 0f, 0f);
        final SpatialCardAdapter.SpatialCard card = mCardsById.get(target);
        if (card != null) {
            mLastActionText = getString(dismissActionLabel(direction), card.mTitle);
        }
        playDeckDismissEarcon(direction);
        updateDeckChrome();
        if (retainDeckFocus) {
            if (mDeckOrder.isEmpty()) {
                focusDeckEmptyReset();
            } else {
                focusDeckTopCardAfterRelayout();
            }
        }
        updateStatusText();
    }

    private void playDeckDismissEarcon(
            @NonNull final CardDeckTouchController.SwipeDirection direction) {
        if (mAudio == null) {
            return;
        }
        switch (direction) {
            case LEFT:
                mAudio.playDeckNope();
                break;
            case UP:
                mAudio.playDeckSuper();
                break;
            case RIGHT:
            case DOWN:
            case NONE:
            default:
                mAudio.playDeckLike();
                break;
        }
    }

    void onDeckCardUndo(final long itemId) {
        final DismissedEntry popped = mUndoStack.isEmpty() ? null : mUndoStack.removeLast();
        final long restoredId = popped != null ? popped.mCardId : itemId;
        restoreCardToDeckTop(restoredId);
    }

    void onDeckCardFocused(final long itemId) {
        final Long key = Long.valueOf(itemId);
        final int currentIndex = mDeckOrder.indexOf(key);
        if (currentIndex < 0) {
            return;
        }
        if (currentIndex > 0) {
            mDeckOrder.remove(currentIndex);
            mDeckOrder.add(0, key);
            if (mActiveAdapter != null) {
                mActiveAdapter.setCards(resolveDeckCards());
            }
            centerDeckTopCard();
        }
        final SpatialCardAdapter.SpatialCard card = mCardsById.get(key);
        if (card != null) {
            mLastActionText = getString(R.string.spatial_action_focus, card.mTitle);
        }
        updateStatusText();
    }

    private void restoreCardToDeckTop(final long cardId) {
        final Long key = Long.valueOf(cardId);
        if (!mCardsById.containsKey(key)) {
            return;
        }
        final boolean retainDeckFocus =
                mTvMode
                        && (!isFocusInChrome()
                                || (mUndoButton != null
                                        && mUndoButton.hasFocus()
                                        && mUndoStack.isEmpty())
                                || (mDeckEmptyOverlay != null && mDeckEmptyOverlay.hasFocus()));
        mDeckOrder.remove(key);
        mDeckOrder.add(0, key);
        if (mActiveAdapter != null) {
            mActiveAdapter.setCards(resolveDeckCards());
        }
        centerDeckTopCard();
        final SpatialCardAdapter.SpatialCard card = mCardsById.get(key);
        if (card != null) {
            mLastActionText = getString(R.string.spatial_action_undo, card.mTitle);
        }
        if (mAudio != null) {
            mAudio.playDeckUndo();
        }
        updateDeckChrome();
        if (retainDeckFocus) {
            focusDeckTopCardAfterRelayout();
        }
        updateStatusText();
    }

    private void focusDeckEmptyReset() {
        if (mMode != Mode.CARD_DECK || !mDeckOrder.isEmpty() || mDeckEmptyResetButton == null) {
            return;
        }
        mDeckEmptyResetButton.requestFocus();
        mDeckEmptyResetButton.post(new DeckEmptyResetFocusRunnable(this));
    }

    void requestDeckEmptyResetFocus() {
        if (mMode == Mode.CARD_DECK
                && mDeckOrder.isEmpty()
                && mDeckEmptyResetButton != null
                && mDeckEmptyResetButton.getVisibility() == View.VISIBLE) {
            mDeckEmptyResetButton.requestFocus();
        }
    }

    private void focusDeckTopCardAfterRelayout() {
        final SpatialHostViews.BaseSpatialHostView host = mActiveHost;
        if (host == null || mMode != Mode.CARD_DECK || mDeckOrder.isEmpty()) {
            return;
        }
        requestTopDeckCardFocus(host);
        host.post(new DeckTopFocusRunnable(this, host));
    }

    void requestTopDeckCardFocus(@NonNull final SpatialHostViews.BaseSpatialHostView host) {
        if (mActiveHost != host || mMode != Mode.CARD_DECK || mDeckOrder.isEmpty()) {
            return;
        }
        final int count = host.getChildCount();
        for (int index = 0; index < count; index++) {
            final View child = host.getChildAt(index);
            if (host.getPositionForView(child) == 0) {
                child.requestFocus();
                return;
            }
        }
        if (count > 0) {
            host.getChildAt(0).requestFocus();
        }
    }

    private void centerDeckTopCard() {
        if (mActiveHost == null || mDeckOrder.isEmpty()) {
            return;
        }
        final int hostHeight =
                mActiveHost.getHeight() > 0 ? mActiveHost.getHeight() : resolveStageHeight();
        final int cardHeight = computeCardHeightPx(Mode.CARD_DECK, hostHeight);
        final int offset = Math.max(0, (hostHeight - cardHeight) / 2);
        mActiveHost.scrollToPositionWithOffset(0, offset);
        mActiveHost.refreshItemMotion();
    }

    private void updateDeckChrome() {
        final int undoCount = mUndoStack.size();
        mUndoButton.setText(getString(R.string.spatial_deck_undo, undoCount));
        mUndoButton.setEnabled(undoCount > 0);
        final boolean empty = mDeckOrder.isEmpty();
        mDeckEmptyOverlay.setVisibility(empty ? View.VISIBLE : View.GONE);
        mSwipeOverlay.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    private void updateStatusText() {
        final String modeLabel = getString(mMode.mLabelRes);
        final String base;
        if (mMode == Mode.CARD_DECK) {
            base =
                    getResources()
                            .getQuantityString(
                                    R.plurals.spatial_status_deck,
                                    mDeckOrder.size(),
                                    modeLabel,
                                    mDeckOrder.size(),
                                    mUndoStack.size(),
                                    mPinnedIds.size());
        } else {
            base =
                    getResources()
                            .getQuantityString(
                                    R.plurals.spatial_status_mode,
                                    mCatalog.size(),
                                    modeLabel,
                                    mCatalog.size(),
                                    mPinnedIds.size());
        }
        if (mLastActionText != null) {
            mStatusView.setText(getString(R.string.spatial_status_action, base, mLastActionText));
        } else {
            mStatusView.setText(base);
        }
    }

    @Nullable
    private Long resolveDismissedId(final long itemId) {
        final Long key = Long.valueOf(itemId);
        if (mDeckOrder.contains(key)) {
            return key;
        }
        return mDeckOrder.isEmpty() ? null : mDeckOrder.get(0);
    }

    private List<SpatialCardAdapter.SpatialCard> resolveDeckCards() {
        if (mDeckOrder.isEmpty()) {
            return Collections.emptyList();
        }
        final List<SpatialCardAdapter.SpatialCard> cards = new ArrayList<>(mDeckOrder.size());
        for (int index = 0; index < mDeckOrder.size(); index++) {
            final SpatialCardAdapter.SpatialCard card = mCardsById.get(mDeckOrder.get(index));
            if (card != null) {
                cards.add(card);
            }
        }
        return cards;
    }

    private int resolveStageWidth() {
        final int measured = mStage.getWidth();
        if (measured > 0) {
            return measured;
        }
        final DisplayMetrics metrics = getResources().getDisplayMetrics();
        return Math.max(1, metrics.widthPixels);
    }

    private int resolveStageHeight() {
        final int measured = mStage.getHeight();
        if (measured > 0) {
            return measured;
        }
        final DisplayMetrics metrics = getResources().getDisplayMetrics();
        return Math.max(1, metrics.heightPixels / 2);
    }

    private int computeCardWidthPx(
            final Mode mode, final int stageWidthPx, final int stageHeightPx) {
        final boolean wide = mTvMode || stageWidthPx > stageHeightPx;
        if (mode == Mode.CARD_DECK) {
            if (!wide) {
                return 0;
            }
            final int cardHeight = computeCardHeightPx(mode, stageHeightPx);
            final int horizontalMargin =
                    mTvMode ? TvMode.overscanHorizontalPx(this) : dpPx(PAGER_MIN_HORIZONTAL_PAD_DP);
            final int available = Math.max(1, stageWidthPx - (2 * horizontalMargin));
            final int proportional =
                    Math.max(
                            dpPx(DECK_MIN_WIDE_CARD_WIDTH_DP),
                            Math.round(cardHeight * DECK_WIDE_ASPECT_RATIO));
            final int capped = Math.min(dpPx(DECK_MAX_WIDE_CARD_WIDTH_DP), proportional);
            return Math.max(1, Math.min(available, capped));
        }
        if (mode == Mode.CARD_CUBE || mode == Mode.BOOK_FLIP) {
            final int horizontalPad = Math.max(dpPx(PAGER_MIN_HORIZONTAL_PAD_DP), stageWidthPx / 6);
            final int base = Math.max(1, stageWidthPx - (2 * horizontalPad));
            if (!wide) {
                return base;
            }
            final int cardHeight = computeCardHeightPx(mode, stageHeightPx);
            final int proportional =
                    Math.max(
                            dpPx(PAGER_MIN_WIDE_CARD_WIDTH_DP),
                            Math.round(cardHeight * PAGER_WIDE_ASPECT_RATIO));
            final int capped = Math.min(dpPx(PAGER_MAX_WIDE_CARD_WIDTH_DP), proportional);
            return Math.max(1, Math.min(base, capped));
        }
        final int desiredDp =
                mode == Mode.ACCORDION_FOLD ? ACCORDION_CARD_WIDTH_DP : SHELF_CARD_WIDTH_DP;
        return Math.max(1, Math.min(dpPx(desiredDp), stageWidthPx));
    }

    private int computeCardHeightPx(final Mode mode, final int stageHeightPx) {
        if (mode == Mode.CARD_DECK) {
            final int maxDeckHeight =
                    Math.max(
                            dpPx(DECK_MIN_CARD_HEIGHT_DP), stageHeightPx - dpPx(DECK_CLEARANCE_DP));
            final int preferred = Math.min(dpPx(DECK_CARD_HEIGHT_DP), maxDeckHeight);
            return Math.max(1, Math.min(stageHeightPx, preferred));
        }
        return Math.max(1, Math.min(dpPx(CARD_HEIGHT_DP), stageHeightPx));
    }

    private int dpPx(final int dp) {
        return Math.max(1, Math.round(dp * getResources().getDisplayMetrics().density));
    }

    private static int dismissActionLabel(
            @NonNull final CardDeckTouchController.SwipeDirection direction) {
        switch (direction) {
            case LEFT:
                return R.string.spatial_action_dismiss_left;
            case UP:
                return R.string.spatial_action_dismiss_up;
            case DOWN:
                return R.string.spatial_action_dismiss_down;
            case RIGHT:
            case NONE:
            default:
                return R.string.spatial_action_dismiss_right;
        }
    }

    private static CardDeckTouchController.SwipeDirection parseDirection(
            @Nullable final String raw) {
        if (raw == null) {
            return CardDeckTouchController.SwipeDirection.RIGHT;
        }
        try {
            return CardDeckTouchController.SwipeDirection.valueOf(raw);
        } catch (final IllegalArgumentException ignored) {
            return CardDeckTouchController.SwipeDirection.RIGHT;
        }
    }

    private static long[] toLongArray(final Collection<Long> values) {
        final long[] result = new long[values.size()];
        int index = 0;
        for (final Long value : values) {
            result[index++] = value.longValue();
        }
        return result;
    }

    @Nullable
    static Mode parseMode(@Nullable final String raw) {
        if (raw == null) {
            return null;
        }
        final String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return Mode.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (final IllegalArgumentException ignored) {
            // Fall through to friendly alias matching.
        }
        final String normalized =
                trimmed.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
        switch (normalized) {
            case "coverflow":
            case "coverflow3d":
                return Mode.COVER_FLOW_3D;
            case "wheel":
            case "cylinder":
            case "cylindrical":
            case "cylindricalwheel":
                return Mode.CYLINDRICAL_WHEEL;
            case "cube":
            case "cardcube":
            case "3dcube":
                return Mode.CARD_CUBE;
            case "book":
            case "bookflip":
            case "flip":
                return Mode.BOOK_FLIP;
            case "accordion":
            case "accordionfold":
            case "fold":
                return Mode.ACCORDION_FOLD;
            case "helix":
            case "helixdepth":
            case "helixdepthwheel":
                return Mode.HELIX_DEPTH;
            case "deck":
            case "carddeck":
            case "swipecarddeck":
            case "swipe":
                return Mode.CARD_DECK;
            default:
                return null;
        }
    }

    static float clampUnit(final float value) {
        if (!Float.isFinite(value) || value <= 0f) {
            return 0f;
        }
        return Math.min(1f, value);
    }

    private static final class DismissedEntry {
        final long mCardId;
        final CardDeckTouchController.SwipeDirection mDirection;

        DismissedEntry(
                final long cardId,
                @NonNull final CardDeckTouchController.SwipeDirection direction) {
            mCardId = cardId;
            mDirection = direction;
        }
    }

    private static final class ModeClickListener implements View.OnClickListener {
        private final SpatialGalleryActivity mOwner;
        private final Mode mMode;

        ModeClickListener(final SpatialGalleryActivity owner, final Mode mode) {
            mOwner = owner;
            mMode = mode;
        }

        @Override
        public void onClick(final View view) {
            mOwner.selectMode(mMode);
        }
    }

    private static final class DeckCommandListener implements View.OnClickListener {
        private final SpatialGalleryActivity mOwner;

        DeckCommandListener(final SpatialGalleryActivity owner) {
            mOwner = owner;
        }

        @Override
        public void onClick(final View view) {
            mOwner.handleDeckCommand(view.getId());
        }
    }

    private static final class PinToggleCallback implements SpatialCardAdapter.OnPinToggleListener {
        private final SpatialGalleryActivity mOwner;

        PinToggleCallback(final SpatialGalleryActivity owner) {
            mOwner = owner;
        }

        @Override
        public void onTogglePin(final long cardId) {
            mOwner.onTogglePin(cardId);
        }
    }

    private static final class PinItemClickListener implements AdapterView.OnItemClickListener {
        private final SpatialGalleryActivity mOwner;

        PinItemClickListener(final SpatialGalleryActivity owner) {
            mOwner = owner;
        }

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mOwner.onTogglePin(id);
        }
    }

    private static final class StageLayoutListener implements View.OnLayoutChangeListener {
        private final SpatialGalleryActivity mOwner;

        StageLayoutListener(final SpatialGalleryActivity owner) {
            mOwner = owner;
        }

        @Override
        public void onLayoutChange(
                final View view,
                final int left,
                final int top,
                final int right,
                final int bottom,
                final int oldLeft,
                final int oldTop,
                final int oldRight,
                final int oldBottom) {
            mOwner.onStageSizeChanged(right - left, bottom - top);
        }
    }

    private static final class DeckTouchCallbacks
            implements CardDeckTouchController.OnSwipeProgressListener,
                    CardDeckTouchController.OnCardDismissedListener,
                    CardDeckTouchController.OnCardUndoListener,
                    CardDeckTouchController.OnCardFocusListener {
        private final SpatialGalleryActivity mOwner;

        DeckTouchCallbacks(final SpatialGalleryActivity owner) {
            mOwner = owner;
        }

        @Override
        public void onSwipeProgress(
                final int position,
                final float swipeProgressX,
                final float swipeProgressY,
                @NonNull final CardDeckTouchController.SwipeDirection direction) {
            final float likeAlpha = clampUnit(swipeProgressX * SWIPE_BADGE_GAIN);
            final float nopeAlpha = clampUnit(-swipeProgressX * SWIPE_BADGE_GAIN);
            final float superAlpha = clampUnit(-swipeProgressY * SWIPE_BADGE_GAIN);
            mOwner.updateSwipeBadges(likeAlpha, nopeAlpha, superAlpha);
        }

        @Override
        public void onCardDismissed(
                final int position,
                final long itemId,
                @NonNull final CardDeckTouchController.SwipeDirection direction) {
            mOwner.onDeckCardDismissed(itemId, direction);
        }

        @Override
        public void onCardUndo(
                final int position,
                final long itemId,
                @NonNull final CardDeckTouchController.SwipeDirection previousDirection) {
            mOwner.onDeckCardUndo(itemId);
        }

        @Override
        public void onCardFocused(final int position, final long itemId) {
            mOwner.onDeckCardFocused(itemId);
        }
    }

    private static final class DeckTopFocusRunnable implements Runnable {
        private final SpatialGalleryActivity mOwner;
        private final SpatialHostViews.BaseSpatialHostView mHost;

        DeckTopFocusRunnable(
                final SpatialGalleryActivity owner,
                final SpatialHostViews.BaseSpatialHostView host) {
            mOwner = owner;
            mHost = host;
        }

        @Override
        public void run() {
            mOwner.requestTopDeckCardFocus(mHost);
        }
    }

    private static final class DeckEmptyResetFocusRunnable implements Runnable {
        private final SpatialGalleryActivity mOwner;

        DeckEmptyResetFocusRunnable(final SpatialGalleryActivity owner) {
            mOwner = owner;
        }

        @Override
        public void run() {
            mOwner.requestDeckEmptyResetFocus();
        }
    }
}
