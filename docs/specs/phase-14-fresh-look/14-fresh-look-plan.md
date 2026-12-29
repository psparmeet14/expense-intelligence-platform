# Phase 14 — A fresh look (plan)

Status: **approved 28 Dec 2026** ("complete all the changes, and open a PR"). Spec:
[14-fresh-look-spec.md](14-fresh-look-spec.md). Branch: `fresh-look`, from `main`. One pull request.

All names and amounts here are invented.

## Design choices

**Colours**

- `frontend/src/theme.css` holds every colour as a named value, once for each look, under `[data-look=…]`.
  `index.html` links it, so the page has its colours before anything is drawn.
- `lib/look.js` keeps the choice (`eip.look` in the browser's storage) and sets `data-look` on the page. A few
  lines in the head of `index.html` do the same before the first paint. Automatic listens to the device's setting.
- `lib/ui.js` holds the shared card, box, buttons and labels. Components keep inline styles, built from these.
- `color-scheme` is set for each look, so menus, date pickers and scrollbars follow without extra work.
- A look is only colours. No component asks which look is on.

**What needs attention**

- The server decides it, once: `Attention.of` (each category's `attention` in the answer) is *over*, *short* (a missed investment, only
  after the month has ended), *heading over*, or nothing. The budget list is sorted by it, and the bars, the
  alerts and the check-in all use it.
- The commitments row's paid and total amounts, and the totals on Plan, come from the server too.

**Home** keeps one order in the page for phone and desktop. A grid places the same blocks in two columns on a
wide screen, so turning a tablet doesn't lose what was typed.

## Steps

1. **Docs.** This plan and the spec. Commit.
2. **The three faults.** Failing tests, commit; then the fixes, commit.
3. **The three looks.** `theme.css`, `look.js`, `ui.js`, every component's colours, and **Look** in the account
   menu. Tests: contrast in each look, no colour outside `theme.css`, and the choice itself. Commit.
4. **Server, for Home and Insights.** What needs attention, its order, commitments paid and total, and the check-in's
   last line removed. Commit.
5. **Home**, then **Insights**. Commit each.
6. **Activity**, then **Plan**. Commit each.
7. **Docs.** `CLAUDE.md`, `README.md`. Commit.

## Verification

- Every test suite, locally and in CI, the frontend also as CI runs it.
- In a real browser, on invented data: every tab, sheet and menu in each look, at 375 × 812 and on a desktop,
  signed in and in the demo; no sideways scrolling; no flash on opening.
- On a throwaway copy of the real data, on this Mac only: the server's answers before and after. Only what §9 of
  the spec lists may differ.
- The real-data scan and the figure check, commit messages included, before the push.
- After the merge the owner runs the installer, and looks at the status bar in each look on the iPhone.
