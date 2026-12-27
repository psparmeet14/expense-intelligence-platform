# The move-over: from the spreadsheet to the app (Phase 13.4)

One last import, then expenses are logged only in the app. Done once, on a day of your choosing
(the *switch day*). It takes about half an hour, most of it filling in the spreadsheet.

**Why the order matters.** Until the switch, the database can be rebuilt from the spreadsheet. From
the first entry in the app it's the only copy, so the backup is set up and proven first. That first
entry also draws the line for the importer: it refuses rows dated on or after it.

## Before the day

- [ ] The pull request is merged and this folder is on `main`: `git switch main && git pull`.
- [ ] A copy from before the change: `./db/backup.sh`.
- [ ] Restart the API on the new code. It updates the database by itself (migration V8).
- [ ] If you try the new form now, delete the test entry afterwards. While an app entry exists, the
      importer refuses rows from its date on.

## On the day

**1. Turn on the hourly backup.**

```bash
./db/install-backup.sh
```

If macOS asks whether to allow access to iCloud Drive, click **Allow**. After a minute there should
be a file named for today in iCloud Drive → *Expense backups*, and one in `backups/daily/`.
`backups/daily/backup.log` says what each run did.

**2. Prove that it restores.** This reads the iCloud copy, so it also shows whether macOS let it
through. Counts and totals must match.

```bash
./db/restore-check.sh
```

**3. Finish the spreadsheet.** Fill it in up to **yesterday**. Clear anything typed ahead for today
or later, such as a bill due next week: log it in the app when it happens. Export the month's tab as
CSV into `data/raw/`.

**4. Import it for the last time.** With the month as `2026-12`:

```bash
backfill/.venv/bin/python backfill/backfill.py "data/raw/<the export>.csv"        # must reconcile
backfill/.venv/bin/python backfill/load.py --replace-month 2026-12 data/tidy/transactions_2026-12.csv
backfill/.venv/bin/python backfill/reclassify.py
backfill/.venv/bin/python backfill/recategorize.py
backfill/.venv/bin/python backfill/apply_merchant_map.py
backfill/.venv/bin/python backfill/reconcile_sql.py "data/raw/<the export>.csv"   # must PASS
```

Reloading the month drops any subcategory chosen in the app for its imported entries, so leave
those until after this step.

Then the usual AI pass, `enrich` and `split` ([db/README.md](../../db/README.md), "Month-end
close", step 3), and check that nothing is dated today or later:

```bash
docker exec eip-pg psql -U postgres -d eip -c "SELECT max(txn_date) FROM transactions"
```

**5. Log the first expense in the app.** That's the switch. From here the spreadsheet is history.

## Afterwards

- **A forgotten expense from before the switch** goes in the app too, with its own date. The importer
  then draws the line at that earlier day. What it already imported still reloads, so an earlier month
  can be corrected.
- **The importer refuses a file:** it lists the new rows it won't take and writes nothing. Clear those
  cells in the spreadsheet, and log any that are missing in the app. `--allow-overlap` loads them anyway; use it
  only when you're sure they aren't in the app.
- **Changing your mind** before step 5 costs nothing. After it, the app's entries exist only in the
  database and its backups.
- **Something went wrong with the database:** [db/README.md](../../db/README.md), "Restore".
