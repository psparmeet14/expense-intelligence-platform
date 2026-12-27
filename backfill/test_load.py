#!/usr/bin/env python3
"""The importer's guard against counting money twice (Phase 13.4).

Once entries are made in the app, a spreadsheet row dated on or after the first of them may be the
same expense again. load.py must refuse such rows in both of its modes, before writing anything.

Runs against a throwaway database on the Postgres server in EIP_TEST_DSN (the local one by
default), built from the real migrations and dropped afterwards. All rows invented.

    python -m unittest discover -s backfill
"""
import contextlib
import csv
import glob
import io
import os
import re
import tempfile
import unittest

import psycopg

import load

SERVER = os.environ.get("EIP_TEST_DSN", "host=localhost port=5433 dbname=postgres user=postgres password=eip")
DB = f"eip_test_load_{os.getpid()}"
MIGRATIONS = os.path.join(os.path.dirname(__file__), "..", "backend", "src", "main", "resources", "db", "migration")


def migrations():
    """V1, V2, … in order; the repeatable R__ seeds aren't needed here."""
    paths = glob.glob(os.path.join(MIGRATIONS, "V*__*.sql"))
    return sorted(paths, key=lambda p: int(re.match(r"V(\d+)__", os.path.basename(p)).group(1)))


class OverlapGuard(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        with psycopg.connect(SERVER, autocommit=True) as c:
            c.execute(f"CREATE DATABASE {DB}")
        cls.addClassCleanup(cls.drop)
        cls.dsn = psycopg.conninfo.make_conninfo(SERVER, dbname=DB)
        with psycopg.connect(cls.dsn) as c:
            for path in migrations():
                with open(path) as fh:
                    c.execute(fh.read())

    @classmethod
    def drop(cls):
        with psycopg.connect(SERVER, autocommit=True) as c:
            c.execute(f"DROP DATABASE IF EXISTS {DB} WITH (FORCE)")

    def setUp(self):
        real, load.DSN = load.DSN, self.dsn      # never the real database
        self.addCleanup(setattr, load, "DSN", real)
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = tmp.name
        self.sql("DELETE FROM transactions")

    def sql(self, statement):
        with psycopg.connect(self.dsn) as c:
            cur = c.execute(statement)
            return cur.fetchall() if cur.description else None

    def app_entry(self, day):
        self.sql("INSERT INTO transactions (txn_date, amount, category, txn_type, description, source, raw_ref) "
                 f"VALUES (DATE '{day}', 37, 'Eat Out/Order', 'expense', 'filter coffee', 'app', 'app:{day}')")

    def sheet(self, name, *rows):
        """A tidy CSV of (date, amount, description) rows, as backfill.py writes them."""
        path = os.path.join(self.dir, name)
        with open(path, "w", newline="") as fh:
            out = csv.writer(fh)
            out.writerow(["txn_date", "amount", "txn_type", "category", "description", "source", "raw_ref"])
            for n, (day, amount, what) in enumerate(rows):
                out.writerow([day, amount, "expense", "Eat Out/Order", what, "import", f"import:{name}:{n}"])
        return path

    def run_load(self, *args):
        """(exit code, what it said)"""
        said = io.StringIO()
        with contextlib.redirect_stdout(said), contextlib.redirect_stderr(said):
            try:
                code = load.main(list(args))
            except SystemExit as stop:
                code = stop.code
        if isinstance(code, str):                # sys.exit("message") prints it and exits with 1
            said.write(code)
            code = 1
        return code, said.getvalue()

    def imported(self):
        return [r[0] for r in self.sql("SELECT description FROM transactions WHERE source = 'import' ORDER BY txn_date, description")]

    def test_rows_from_the_apps_first_day_on_are_refused_and_nothing_is_written(self):
        self.app_entry("2026-12-28")
        earlier = self.sheet("a.csv", ("2026-11-30", 45, "november tea"))
        december = self.sheet("b.csv", ("2026-12-27", 260, "fuel"), ("2026-12-28", 37, "filter coffee"),
                              ("2026-12-31", 640, "phone bill"))

        code, said = self.run_load(earlier, december)

        self.assertEqual(code, 1)
        self.assertEqual(self.imported(), [])    # not even the earlier file
        self.assertIn("2026-12-28", said)
        self.assertIn("filter coffee", said)
        self.assertIn("phone bill", said)
        self.assertNotIn("fuel", said)           # that row is fine
        self.assertIn("--allow-overlap", said)

    def test_replace_month_is_refused_before_it_deletes(self):
        old = self.sheet("old.csv", ("2026-12-10", 260, "fuel"))
        self.assertEqual(self.run_load(old)[0], 0)
        self.app_entry("2026-12-28")
        new = self.sheet("new.csv", ("2026-12-10", 280, "fuel, corrected"), ("2026-12-29", 37, "filter coffee"))

        code, _ = self.run_load("--replace-month", "2026-12", new)

        self.assertEqual(code, 1)
        self.assertEqual(self.imported(), ["fuel"])

    def test_rows_before_the_apps_first_day_still_load_in_both_modes(self):
        self.app_entry("2026-12-28")
        december = self.sheet("dec.csv", ("2026-12-26", 260, "fuel"), ("2026-12-27", 45, "tea"))

        self.assertEqual(self.run_load(december)[0], 0)
        self.assertEqual(self.run_load("--replace-month", "2026-12", december)[0], 0)

        self.assertEqual(self.imported(), ["fuel", "tea"])
        self.assertEqual(self.sql("SELECT count(*) FROM transactions WHERE source = 'app'"), [(1,)])

    def test_a_forgotten_expense_dated_earlier_doesnt_lock_out_what_was_already_imported(self):
        rows = [("2026-12-05", 260, "fuel"), ("2026-12-12", 45, "tea"), ("2026-12-20", 640, "phone bill")]
        self.assertEqual(self.run_load(self.sheet("dec.csv", *rows))[0], 0)
        self.app_entry("2026-12-28")
        self.app_entry("2026-12-10")             # logged late, with its own date
        rows[0] = ("2026-12-05", 280, "fuel, corrected")

        code, said = self.run_load("--replace-month", "2026-12", self.sheet("dec.csv", *rows))
        self.assertEqual(code, 0, said)
        self.assertEqual(self.imported(), ["fuel, corrected", "tea", "phone bill"])
        self.assertEqual(self.run_load(self.sheet("dec.csv", *rows))[0], 0)

        code, said = self.run_load(self.sheet("dec.csv", *rows, ("2026-12-21", 90, "a new row")))
        self.assertEqual(code, 1)
        self.assertIn("a new row", said)
        self.assertNotIn("phone bill", said)     # clearing that cell would delete it from the app

    def test_the_override_loads_them(self):
        self.app_entry("2026-12-28")
        code, _ = self.run_load("--allow-overlap", self.sheet("dec.csv", ("2026-12-28", 640, "phone bill")))
        self.assertEqual(code, 0)
        self.assertEqual(self.imported(), ["phone bill"])

    def test_with_no_app_entries_any_date_loads_as_before(self):
        code, _ = self.run_load(self.sheet("ahead.csv", ("2027-01-05", 640, "typed ahead")))
        self.assertEqual(code, 0)
        self.assertEqual(self.imported(), ["typed ahead"])


if __name__ == "__main__":
    unittest.main()
