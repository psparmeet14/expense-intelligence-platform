# Phase 14 — A fresh look (spec)

Status: **approved by the owner on 28 Dec 2026**, with the six recommended decisions. Plan:
[14-fresh-look-plan.md](14-fresh-look-plan.md).
Decided before writing (28 Dec 2026): three looks to choose from. **Classic**, which is today's colours, is the
one the app opens with; **Sky blue** and **Dark** are there to switch to.

## Objective

The app is pleasant to open, and colour tells you something:

- Today's number is the first thing on Home.
- Strong colour appears only where something needs you.
- You choose the look, and one of them is easy on the eyes at night.

**Why now.** Phase 13 settled what the app says. How it looks grew one screen at a time:

- 153 different colour values in 38 files, with no shared set and no dark mode.
- Main buttons are black, blue or green depending on the screen. Green means "on track", "money
  left" and "save".
- On Insights, a paid rent gets the same solid green bar as everything else that's fine, so the one
  real problem doesn't stand out.
- Home opens with the weekly card, which then repeats the number below it.

**How we'll know it worked:** on the first screen of a 375 × 812 phone, the owner sees what's safe to
spend and what's wrong without scrolling, in every look. No amount in the app has changed, and nobody's
colours change until they choose another look.

Three parts, in this order. The owner asked for them together, so they share one branch and one pull request,
with separate commits:

| Part | What | Needs |
|---|---|---|
| A | The three looks and the choice, one style for buttons and cards, small faults (§1–3) | — |
| B | Home and Insights (§4–5) | A |
| C | Activity and Plan (§6–7) | A |

All amounts below are invented examples.

## 1. The colours (part A)

Each colour has one job, in every look:

| Job | Classic | Sky blue | Dark |
|---|---|---|---|
| Page | `#F9FAFC` | `#F1F8FD` | `#0D151B` |
| Card | `#FFFFFF` | `#FFFFFF` | `#16212A` |
| Main card (today's number) | `#FFFFFF` | `#D6EDFB` | `#17364A` |
| Quiet highlights (the check-in, notes) | `#F7FAFF` | `#D6EDFB` | `#17364A` |
| Lines | `#E3E5E7` | `#D5E4EE` | `#293844` |
| Empty bars | `#EDEEF1` | `#D5E4EE` | `#293844` |
| Edge of a box you type in | `#D5D8DB` | `#7690A1` | `#64798A` |
| Text | `#1C1F24` | `#10222E` | `#E6F0F6` |
| Quieter text | `#656970` | `#4A5F6D` | `#A3B5C1` |
| Main button, with its text | `#232933`, `#FFFFFF` | `#7CC7F0`, `#06283D` | `#7CC7F0`, `#06283D` |
| Links | `#2B568B` | `#0A6596` | `#7CC7F0` |
| Money spent | `#474D58` | `#536876` | `#8B9DA9` |
| Money invested | `#5182C1` | `#7A66CC` | `#B3A4F2` |
| Money left (bar, then text) | `#3F945B`, `#197037` | `#1B8560` | `#4CC495` |
| Heading over (bar) | `#9E5E00` | `#9E5E00` | `#E0A33E` |
| Heading over (label, with its text) | `#FBF1DC`, `#7A4B00` | `#FCF1DC`, `#7A4B00` | `#33270F`, `#F3C877` |
| Over, and errors | `#A83634` | `#B3261E` | `#FF9A8F` |

- **Classic is today's look, tidied.** White cards, near-black buttons and blue links stay. Four things differ
  from today:
  - main buttons are all near-black, where some are blue or green;
  - the faintest greys are a little darker, so they can be read;
  - "money left" uses the deeper green of today's budget bars;
  - the page has no thin white frame (§2).
- **One main button colour in each look.** On sky blue the text is dark navy, because white is too faint to
  read there (1.9 to 1, where 4.5 is the minimum). Other buttons are plain, with an edge.
- **Green means money left,** and income. It no longer means "on track" or "save".
- **Invested is violet in Sky blue and Dark,** where blue would get lost. It stays blue in Classic.
- **Never colour alone.** A label or an amount always says the same thing. The parts of a bar have a
  small gap between them, because "spent" and "left" can be about equally dark.
- **Readable everywhere.** Text is at least 4.5 to 1 against what's behind it, and bars and icons at least
  3 to 1. The colours above were measured and pass. Some of today's grey labels are at 3.9 or less.
  Box edges reach 3 to 1 too, except in Classic, which keeps today's light ones.
- **Category colours** in "Where it went" keep their hues. Transport and any other below 3 to 1 on
  white get slightly darker.

The colours live in one file, `frontend/src/theme.css`, as named values (`--card`, `--text`,
`--left`), with one set for each look. Components keep their inline styles and refer to the names, so a
look is only a set of colours and never a second version of a screen.

## 2. Choosing the look (part A)

- **Where:** the account menu, the round button at the top right, gets **Look** with four choices:
  - **Classic**, chosen until you pick another;
  - **Sky blue**;
  - **Dark**;
  - **Automatic**: Sky blue, and Dark while your phone or Mac is in dark mode.
- **It changes at once,** with no Save and no reload.
- **Each device remembers its own,** like Hide salary, so the phone can be dark and the Mac Classic. It
  stays after logging out, and the sign-in page uses it too. If the browser can't store it, the choice lasts
  until the app is closed.
- **It covers colours, not layout** (decision 1). Parts B and C change the layout for every look.
- **Dark covers everything,** including menus, date pickers, charts and their pop-ups, sheets, notes,
  the sign-in page and the page shown when the Mac can't be reached. The page opens in the chosen look
  straight away, with no flash of another one.
- **The page reaches the edges in every build.** Today only the home build does. The others have a
  thin white frame, which would stand out in the dark.
- **The phone's status bar** matches the page.

## 3. One style, and small faults (part A)

- **One card, one button, one input box,** defined once and used everywhere. They're copied into
  most components today, with small differences.
- **One typeface.** Many buttons and boxes use the browser's own font today.
- **Fewer text sizes:** 18 today, 7 after, and none under 12 px.
- **Faults fixed here,** each with a failing test first:
  1. "Needs attention" and "What to watch" show ₹7000. They will show ₹7,000, and ₹2,35,000 in the
     Indian style.
  2. A budget that's already over is called "heading over". It will say "Groceries is over its ₹7,000
     budget", on Home, in the weekly check-in and on Insights.
  3. The example questions in Ask always say July 2026. They will use the last full month.

The layout stays as it is in part A.

## 4. Home (part B)

Top to bottom on a phone:

1. **Safe to spend today,** on the main card: **₹4,827**, then "₹28,960 left for 6 days, as
   of 25 Dec". Its bar shows **the same money as the number**: everyday spent, what went above a
   commitment (only when something did), and left. Today that bar shows the whole salary, so its
   "left" isn't the amount written above it.
   - "At your usual pace…" appears only when you'd end the month short (decision 3).
2. **The weekly check-in or the wrap-up,** as one row: "Your week is ready · 21 to 27 December", with
   **Check**. It opens in place, and **Done** still puts it away. Two things show without opening it:
   - "Last entry Fri, 25 Dec. Is everything in?", when entries are missing;
   - the red line about a backup that stopped.

   Its last line about the safe amount goes, because the number is right above it.
3. **The "behind" banner,** when there's no check-in row, in the same place. As today, only one of the
   two asks what's missing.
4. **Needs attention:** up to three items, each with a name, a label and one line. "Groceries · **Over
   by ₹450** · ₹7,450 of ₹7,000. At this pace, about ₹9,238 by month-end." Red when it's over, amber
   when it's heading over.
5. **Can I afford it?** On a phone, one row that opens the same form in place. On a desktop the form
   is always open (decision 2).
6. "This month in detail →", as today.

**Desktop:** two columns. The number and the afford form on the left; the check-in row and what needs
attention on the right.

## 5. Insights (part B)

- **Problems first.** The budget list starts with what's over, then what's heading over, then the rest
  in today's order.
- **Quiet when fine.** A category on track gets a quiet bar in the "spent" colour and "₹3,950 of ₹10,000", with no
  coloured label. A full bar means the whole budget is used.
- **Heading over** is amber, with where it's heading. **Over** is red, with by how much. The expected
  month-end amount shows only for these two (decision 4).
- **Commitments fold into one row:** "Commitments · ₹49,000 of ₹52,000 paid" (decision 5). It opens to
  the full list. One that went over is listed above with the problems, so it's never hidden.
  - Not paid yet isn't a problem while the month is running. A missed investment shows as one once
    the month has ended.
- **Order on the page:** the month and its picker, the salary card, budgets, what to watch, where it
  went, financial health, trend, averages. Ask stays at the top, with its example questions on one line
  that scrolls sideways on a phone.
- Tapping a category still opens its transactions.

## 6. Activity (part C)

- **One continuous list** with a heading for each day, in place of a box for each day.
- **The day's total shows only when it adds something:** more than one line that day, or a line that
  isn't spending.
- **The filters fit in two rows** on a phone: search, then month and category side by side.
- Tags, tapping an entry to change it, "To review" and loading more all stay.

## 7. Plan (part C)

- **Values first, editing second.** Salary, commitments, everyday budgets and the profile show as plain
  lists with one **Edit** button each. Edit opens today's form in place. **Cancel** leaves everything
  as it was, and **Save** closes the form.
- Each list ends with its total. A budget below your typical month still says so.
- **What isn't set yet opens as a form,** as today, so the first setup takes no extra tap.
- The long explanations move into the form, where they're needed.
- Set-asides keep their lines and buttons.
- The demo has no Edit buttons.

## 8. Hide salary and the demo

- **Hide salary** masks the same figures as today. New places follow the same rule: the bar on Home and the
  salary on Plan are masked. Commitments aren't salary, so they stay visible, as today.
- **The demo** opens in Classic, and visitors can switch the look for themselves; it's saved only in their own
  browser. The demo changes only when the owner asks for an update.

## 9. Server changes

Small, and no change to the database:

- Amounts inside alert sentences are written the Indian way.
- An alert, and the check-in's budget line, says whether the budget is already over or heading over,
  and by how much.
- The budget list comes in the order of §5. The alerts are made from it, so they follow the same order.
- The budget answer gains the commitments' total and how much of it is paid. Each commitment counts up
  to its own amount, so one that went over can't hide another that isn't paid.

## Out of scope

- Any change to how a figure is worked out; new figures beyond the two in §9; new categories.
- Keeping the old layout as a choice (unless decision 1 says so); looks you can make yourself.
- New dependencies. The app's name and its Home Screen icon (decision 6).
- Updating the demo.

## Tests (the proof)

- **Colours:** a test reads `theme.css` and measures every text and bar pair in each look. Another
  fails if a component writes a colour of its own.
- **The choice:** Classic until another is picked; it changes at once and survives a reload and logging out;
  Automatic follows the device, while the app is open too; blocked storage doesn't break anything.
- **In a real browser:** every tab, sheet, menu and chart in each look, on a phone and a desktop size; no
  flash of another look on opening.
- **Home:** the number comes first; the row opens, closes and goes with Done; missing entries and a
  stopped backup show without opening it; the bar adds up to the flexible money, with and without
  something above a commitment; over and heading over are worded right.
- **Insights:** problems first; a commitment that went over is outside the fold; paid of total, with one
  over and one unpaid; an unpaid investment in a running and in an ended month.
- **Activity and Plan:** the day total's rule; Cancel changes nothing; what isn't set opens as a form;
  no Edit in the demo.
- **Hide salary:** on every tab, no salary figure is readable, on screen or in hover text.
- **Plain language:** the guard covers the new words.
- **No amount changed:** the server's answers before and after are compared on a throwaway copy of the
  real data. Only the additions, wording and order in §9 may differ. The results stay out of this repo.
- **On the owner's iPhone,** after each install: the status bar in each look in the Home Screen app.
  A test browser can't show this.

## Decisions (approved: the recommended option in each)

1. **What the choice covers:** colours only, with one improved layout for every look (recommended), or the old
   layout as well. The second means two versions of Home, Insights, Activity and Plan to build, check and
   keep working from then on.
2. **"Can I afford it?" on a phone:** one row that opens (recommended, because the problems then fit on
   the first screen), or the form always open, as today.
3. **"At your usual pace" on Home:** only when you'd end the month short (recommended; Insights always
   shows it), or always.
4. **Expected month-end amounts on Insights:** only for categories over or heading over (recommended), or
   for every category, as today.
5. **The commitments row:** the amount paid (recommended), or a count such as "4 of 5 paid", as in the
   sketch. With a count, a bill ₹100 under its usual amount would read as unpaid.
6. **The Home Screen icon:** stays as it is (recommended), or turns sky blue. An iPhone may show a new icon
   only after the app is removed and added again. That signs you out, and can lose entries still
   waiting on the phone.

## Concerns

- **Part A touches almost every component.** It changes only styles and the three faults, in commits of its
  own, so a problem is easy to trace.
- **The first screen has limited room.** With entries missing, a stopped backup and three problems at once,
  the last ones move below it. The number and the row under it always stay on it.
- **Folding hides things.** That's why missing entries, a stopped backup and a commitment that went over
  are never inside a fold.
- **Three looks mean more to check.** Every later change has to look right in all three. The colour tests cover
  most of that by themselves.
