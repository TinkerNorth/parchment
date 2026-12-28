# Manual Accessibility Verification Protocol (A5-HUMAN)

This protocol defines the human-in-the-loop verification required to certify
TalkBack, Switch Access, large text/display scaling, and reduced-motion behavior
across Parchment’s View, `AndroidView`, and native Compose collection surfaces.

## Honesty Boundary: Automated (`A5-AUTO`) vs. Human (`A5-HUMAN`)

Automated tests and human accessibility testing verify different layers and must
never be conflated in release evidence or roadmap claims.

| Gate | What it proves | What it cannot prove |
| --- | --- | --- |
| **`A5-AUTO`** (Espresso, Compose UI semantics, Robolectric, emulator focus/action tests) | Semantics tree presence, `CollectionInfo` / `CollectionItemInfo` indices, `ACTION_SCROLL_FORWARD` / `BACKWARD` handlers, `FocusFinder` Tab/Shift+Tab/D-pad order, `importantForAccessibility` flags, non-clipping 2× text layout bounds, and zero-animation-scale completion callbacks. | Actual TalkBack spoken phrasing, cadence, verbosity, duplicate announcements, Android Accessibility Suite focus-ring placement across `AndroidView` boundaries, physical Switch Access scan ergonomics, real-world legibility at 200% font + largest display size, or vestibular safety of motion cuts. |
| **`A5-HUMAN`** (this protocol on physical Android hardware) | Real spoken navigation with TalkBack, real 2-switch linear and row-column scanning with Switch Access, visual legibility under combined 200% font scale and largest display size, and human-observed reduced-motion transitions. | Exhaustive regression coverage on every pull request (handled by `A5-AUTO` in CI). |

**Rule:** An `A5-AUTO` green CI run never satisfies `A5-HUMAN`. Any surface that
has not completed the checklists below on a physical device must be reported as
`NOT RUN` or `BLOCKED` in the run log.

## Covered Surfaces

Run each applicable checklist against the surfaces affected by the release:

- **All 8 `AndroidView` hosts (`compose` module):**
  1. `ParchmentList`
  2. `ParchmentGrid`
  3. `ParchmentMasonryGrid`
  4. `ParchmentJustifiedGrid`
  5. `ParchmentPatternGrid`
  6. `ParchmentCarousel`
  7. `ParchmentShelf`
  8. `ParchmentParallax`
- **Native Compose layouts** (comparison gallery and Showcase surfaces: list,
  grid, repeating pattern/mosaic, masonry, justified rows, and carousel).
- **Cross-cutting interaction patterns:** pinned section headers, circular
  carousels, horizontal shelves nested inside vertical feeds, multi-select
  collections, section scrubbers, and decorative parallax planes.

## Pre-Flight Device Preparation

1. Build and install the exact candidate commit SHA on a physical Android device
   (record device model, Android API level, and Android Accessibility Suite
   version; **never** record device serial numbers, IMEI, accounts, or other
   PII).
2. Confirm the screen displays in default orientation and test both LTR and RTL
   (Developer options -> **Force RTL layout direction**) for horizontal and
   grid/masonry surfaces.
3. Verify the candidate commit SHA matches the installed APK before starting.

---

## 1. TalkBack Linear Swipe Traversal & Announcement Quality

Enable **Settings -> Accessibility -> TalkBack**. Use standard one-finger
swipe right (next), swipe left (previous), double-tap (activate), and local
reading controls (Headings, Controls).

### 1.1 All 8 `AndroidView` Hosts

For each of `ParchmentList`, `ParchmentGrid`, `ParchmentMasonryGrid`,
`ParchmentJustifiedGrid`, `ParchmentPatternGrid`, `ParchmentCarousel`,
`ParchmentShelf`, and `ParchmentParallax`:

- [ ] **Entry & exit:** Swiping right enters the host cleanly from preceding
      Compose controls and exits cleanly to following Compose controls after the
      last visible/reachable item (no focus trap, no jump back to top).
- [ ] **Reverse traversal:** Swiping left traverses items in exact reverse order
      and exits back to preceding controls without skipping the first item.
- [ ] **Focus ring alignment:** The green TalkBack highlight aligns with the
      visible card/row bounds and scrolls partially clipped items fully into
      view before speaking them.
- [ ] **Announcement clarity:** Each item speaks its primary label, role/state,
      and collection context without raw resource IDs, duplicated text, or
      unlabeled `"Unlabelled"` / `"Button"` announcements.

### 1.2 Native Compose Layouts

- [ ] **Continuous traversal:** Swiping right through native Compose list, grid,
      pattern/mosaic, masonry, justified, and carousel layouts automatically
      scrolls off-screen items into view without dropping TalkBack focus.
- [ ] **Boundary stability:** Reaching the start or end item does not bounce
      focus backward or repeat the terminal item indefinitely.
- [ ] **RTL parity:** Under forced RTL, swipe-right follows logical reading
      order (right-to-left across rows/strips) and matches visual layout order.

### 1.3 Pinned Section Headers

- [ ] **Heading role:** Pinned headers announce as headings and are reachable
      via TalkBack **Headings** granularity.
- [ ] **No spurious repeats:** Swiping across consecutive items inside the same
      section does not re-announce the pinned header on every item.
- [ ] **No occlusion:** When TalkBack auto-scrolls to a row near the top edge,
      the focused row is not hidden behind the pinned header.

### 1.4 Circular Carousels

- [ ] **Explicit progression:** Swiping right advances deterministically through
      carousel items and opens/focuses the active card cleanly.
- [ ] **Escape guarantee:** The user can reliably exit a circular carousel to
      the next or previous control outside the strip (never trapped in an
      endless circular swipe loop).

### 1.5 Horizontal Shelves Inside Vertical Feeds

- [ ] **Nested entry & traversal:** Swiping right from a vertical feed row
      enters the nested horizontal shelf (`ParchmentShelf` or native shelf),
      traverses its cards in order, and then advances to the next vertical feed
      row.
- [ ] **Scroll preservation:** Exiting a scrolled horizontal shelf and returning
      to it preserves the remembered horizontal scroll position and announces
      the visible card accurately.

### 1.6 Multi-Select Announcements

- [ ] **Selection state spoken:** Activating a selectable item immediately
      announces its updated state (`selected` / `not selected` or `checked` /
      `not checked`).
- [ ] **No announcement storm:** Toggling selection or updating a batch of items
      does not flood TalkBack with stale or duplicated queue announcements.
- [ ] **State persistence:** Swiping away and back to a selected item still
      announces its selected state accurately.

### 1.7 Silent Decorative Parallax Planes

- [ ] **Skipped by linear swipe:** In `ParchmentParallax` and paired parallax
      scenes, decorative background/midground planes receive zero TalkBack focus
      stops during swipe-right and swipe-left traversal.
- [ ] **Silent on explore-by-touch:** Touching empty decorative background space
      does not speak hidden adapter counts, placeholder labels, or invisible
      background tiles.

---

## 2. Switch Access 2-Switch Linear & Row-Column Scanning

Enable **Settings -> Accessibility -> Switch Access** and configure two switches
(**Next** and **Select**, using physical volume keys or an external Bluetooth/USB
switch). Test both **Linear scanning** and **Row-column scanning** modes.

- [ ] **Linear scan progression:** Pressing **Next** advances the highlight
      predictably through host controls and collection items; pressing
      **Select** activates the highlighted item without off-by-one drift.
- [ ] **Row-column scan grouping:** Row-column scanning groups grid/feed rows
      sensibly and lets the user narrow to an individual card and its internal
      action buttons without excessive redundant groups.
- [ ] **Escape from nested shelves & circular carousels:** From inside a nested
      horizontal shelf or circular carousel, the user can exit cleanly to parent
      feed/screen controls in bounded presses (no scan trap).
- [ ] **Section scrubber access:** The section scrubber is reachable via Switch
      Access, opens/activates cleanly, announces the chosen chapter/section, and
      places subsequent scan focus on or immediately after the landed section.
- [ ] **Custom Move / Swipe / Scroll actions:** Opening the Switch Access action
      menu on scrollable collections and cards exposes custom Scroll / Move /
      Swipe actions; executing each action moves content visibly and leaves the
      scan highlight on a valid, visible target.

---

## 3. Reduced Motion, 200% Font Scale & Largest Display Size

Configure all three system settings simultaneously on the device:

1. **Settings -> Accessibility -> Color and motion -> Remove animations** = ON
   (verifies `animator_duration_scale = 0`).
2. **Settings -> Display -> Display size and text -> Font size** = **200%**
   (largest step).
3. **Settings -> Display -> Display size and text -> Display size** = **Largest**.

Verify across all active surfaces in both portrait and landscape orientations:

- [ ] **No text clipping or overlap:** Item titles, badges, captions, section
      headers, and toolbar/action buttons remain readable without mid-character
      truncation or overlapping controls.
- [ ] **Target reachability:** Primary interactive controls stay on-screen and
      tappable (minimum 48 dp touch target preserved without clipping off the
      viewport edge).
- [ ] **Pinned headers & spacing:** Pinned section headers expand cleanly for
      200% text and never cover the first line of the item beneath them.
- [ ] **Reduced-motion cut:** Programmatic seeks, snapping, carousel selection,
      and parallax transitions cut/settle immediately without vestibular sweep,
      overshoot spring, or parallax drift animations.
- [ ] **No stuck transitions:** After repeated scrolls, selections, and screen
      rotations under **Remove animations**, no card freezes mid-scale,
      mid-alpha, or off-grid, and completion callbacks/state updates still fire.

---

## Run-Log Template

Copy the table below into a release verification comment or private test log.
**Privacy rule:** Do **not** include device serial numbers, IMEI, advertising
IDs, account emails, or other PII. Valid `Result` values are `PASS`, `FAIL`,
`BLOCKED`, or `NOT RUN`.

```markdown
| Date | Commit SHA | Device Model & API | TalkBack/Switch Access Version | Surface | Result | Notes | Reviewer |
| --- | --- | --- | --- | --- | --- | --- | --- |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | AndroidView: ParchmentList (TalkBack) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | AndroidView: ParchmentGrid (TalkBack) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | AndroidView: ParchmentMasonryGrid (TalkBack) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | AndroidView: ParchmentJustifiedGrid (TalkBack) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | AndroidView: ParchmentPatternGrid (TalkBack) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | AndroidView: ParchmentCarousel (TalkBack) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | AndroidView: ParchmentShelf (TalkBack) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | AndroidView: ParchmentParallax (TalkBack) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | Native Compose layouts (TalkBack) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | Pinned headers / Multi-select / Nested shelves (TalkBack) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | Switch Access (2-switch linear & row-column, scrubber, actions) | NOT RUN | | @handle |
| YYYY-MM-DD | `<40-char SHA>` | Pixel 8 (API 35) | Accessibility Suite X.Y.Z | Remove animations + 200% font + largest display size | NOT RUN | | @handle |
```
