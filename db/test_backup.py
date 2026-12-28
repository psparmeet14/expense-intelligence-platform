#!/usr/bin/env python3
"""The hourly backup (Phase 13.4) must never swap a good copy for a worse one.

Runs db/backup-daily.sh for real, against a throwaway database in the Postgres container named by
EIP_PG_CONTAINER (the local one by default) and temporary folders. All rows invented.

    python3 -m unittest discover -s db
"""
import datetime
import glob
import os
import plistlib
import re
import subprocess
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
MIGRATIONS = os.path.join(HERE, "..", "backend", "src", "main", "resources", "db", "migration")
CONTAINER = os.environ.get("EIP_PG_CONTAINER", "eip-pg")
DB = f"eip_test_backup_{os.getpid()}"           # never the real database


def psql(statements, db=DB):
    return subprocess.run(["docker", "exec", "-i", CONTAINER, "psql", "-qAt", "-U", "postgres", "-d", db,
                           "-v", "ON_ERROR_STOP=1"], input=statements, text=True, check=True,
                          stdout=subprocess.PIPE).stdout.strip()


def new_database(tables=True):
    psql(f"DROP DATABASE IF EXISTS {DB} WITH (FORCE);", "postgres")
    psql(f"CREATE DATABASE {DB};", "postgres")
    if tables:
        paths = sorted(glob.glob(os.path.join(MIGRATIONS, "V*__*.sql")),
                       key=lambda p: int(re.match(r"V(\d+)__", os.path.basename(p)).group(1)))
        psql("\n".join(open(p, encoding="utf-8").read() for p in paths))


def add(source, *descriptions):
    for what in descriptions:
        psql("INSERT INTO transactions (txn_date, amount, category, txn_type, description, source, raw_ref) VALUES "
             f"('2026-12-20', 37, 'Eat Out/Order', 'expense', '{what}', '{source}', '{source}:{what}');")


class DailyBackup(unittest.TestCase):

    def setUp(self):
        self.addCleanup(psql, f"DROP DATABASE IF EXISTS {DB} WITH (FORCE);", "postgres")
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folders = [os.path.join(tmp.name, "mac"), os.path.join(tmp.name, "icloud")]
        self.told = os.path.join(tmp.name, "told")
        notify = os.path.join(tmp.name, "notify.sh")
        with open(notify, "w") as fh:
            fh.write(f'#!/bin/sh\necho "$1" >> "{self.told}"\n')
        os.chmod(notify, 0o755)
        self.env = {**os.environ, "EIP_PG_CONTAINER": CONTAINER, "EIP_DB_NAME": DB, "EIP_NOTIFY": notify,
                    "EIP_BACKUP_DIR": self.folders[0], "EIP_BACKUP_CLOUD_DIR": self.folders[1]}
        self.today = f"eip-{datetime.date.today()}.dump"
        new_database()

    def backup(self):
        run = subprocess.run(["/bin/bash", os.path.join(HERE, "backup-daily.sh")], env=self.env, text=True,
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        return run.returncode, run.stdout

    def copies(self, folder):
        return sorted(f for f in os.listdir(folder) if f.endswith(".dump"))

    def entries(self, folder, name):
        """The descriptions inside a copy."""
        with open(os.path.join(folder, name), "rb") as fh:
            dump = subprocess.run(["docker", "exec", "-i", CONTAINER, "pg_restore", "--data-only", "-t", "transactions",
                                   "-f", "-"], stdin=fh, stdout=subprocess.PIPE, check=True).stdout.decode()
        return sorted(set(re.findall(r"filter coffee|metro|fuel", dump)))

    def test_an_hour_later_the_days_copy_is_simply_refreshed(self):
        add("app", "metro")
        self.assertEqual(self.backup()[0], 0)
        add("app", "filter coffee")
        self.assertEqual(self.backup()[0], 0)
        for folder in self.folders:
            self.assertEqual(self.copies(folder), [self.today])
            self.assertEqual(self.entries(folder, self.today), ["filter coffee", "metro"])

    def test_an_emptied_database_never_replaces_a_good_copy(self):
        add("app", "metro")
        self.assertEqual(self.backup()[0], 0)
        for tables in (False, True):            # a new volume, before and after the app has started on it
            new_database(tables)
            code, said = self.backup()
            self.assertEqual(code, 1, said)
            for folder in self.folders:
                self.assertEqual(self.copies(folder), [self.today])
                self.assertEqual(self.entries(folder, self.today), ["metro"])
        with open(self.told) as fh:
            self.assertIn("no expenses", fh.read())

    def test_nor_does_it_start_a_new_day_with_an_empty_copy(self):
        add("app", "metro")
        self.assertEqual(self.backup()[0], 0)
        for folder in self.folders:
            os.rename(os.path.join(folder, self.today), os.path.join(folder, "eip-2026-01-02.dump"))
        new_database(tables=False)
        self.assertEqual(self.backup()[0], 1)
        for folder in self.folders:
            self.assertEqual(self.copies(folder), ["eip-2026-01-02.dump"])

    def test_when_entries_are_missing_the_earlier_copy_is_kept_beside_the_new_one(self):
        add("app", "metro")
        add("import", "fuel")
        self.assertEqual(self.backup()[0], 0)
        psql("DELETE FROM transactions WHERE source = 'app';")
        add("import", "filter coffee")          # rebuilt from the spreadsheet: as many rows, none from the app
        self.assertEqual(self.backup()[0], 0)
        for folder in self.folders:
            kept = [f for f in self.copies(folder) if f != self.today]
            self.assertEqual(len(kept), 1, self.copies(folder))
            self.assertEqual(self.entries(folder, kept[0]), ["fuel", "metro"])
            self.assertEqual(self.entries(folder, self.today), ["filter coffee", "fuel"])

    def test_a_database_thats_still_empty_is_fine(self):
        new_database(tables=False)
        self.assertEqual(self.backup()[0], 0)    # a first setup, before the app has started
        new_database()
        self.assertEqual(self.backup()[0], 0)
        add("app", "metro")
        self.assertEqual(self.backup()[0], 0)
        self.assertEqual(self.copies(self.folders[1]), [self.today])
        self.assertEqual(self.entries(self.folders[1], self.today), ["metro"])

    def test_copies_kept_aside_are_limited_too(self):
        add("app", "metro")
        for folder in self.folders:
            os.makedirs(folder)
            for n in range(10, 45):
                for name in (f"eip-2025-01-{n - 9:02}-before-1200{n}.dump", f"eip-2025-03-01-before-1200{n}.dump"):
                    open(os.path.join(folder, name), "w").close()
            open(os.path.join(folder, "my own note.dump"), "w").close()
        self.assertEqual(self.backup()[0], 0)
        for folder in self.folders:
            left = self.copies(folder)
            self.assertEqual(len([f for f in left if "-before-" in f]), 30)
            self.assertIn("eip-2025-03-01-before-120044.dump", left)
            self.assertIn("my own note.dump", left)
            self.assertIn(self.today, left)


class Installer(unittest.TestCase):
    """db/install-backup.sh, in a made-up home folder and with stand-ins for macOS's own commands."""

    def test_a_backup_missed_while_the_mac_slept_runs_when_it_wakes(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        commands, calls = os.path.join(tmp.name, "bin"), os.path.join(tmp.name, "calls")
        os.mkdir(commands)
        for name in ("launchctl", "plutil"):
            path = os.path.join(commands, name)
            with open(path, "w") as fh:
                fh.write(f'#!/bin/sh\necho "{name} $1" >> "{calls}"\n')
            os.chmod(path, 0o755)
        subprocess.run(["/bin/bash", os.path.join(HERE, "install-backup.sh")], check=True, stdout=subprocess.PIPE,
                       env={**os.environ, "HOME": tmp.name, "PATH": f"{commands}:{os.environ['PATH']}"})

        with open(os.path.join(tmp.name, "Library", "LaunchAgents", "com.eip.backup.plist"), "rb") as fh:
            agent = plistlib.load(fh)
        # launchd makes up for a missed calendar time on waking; a missed StartInterval is just skipped.
        self.assertNotIn("StartInterval", agent)
        self.assertEqual(agent["StartCalendarInterval"], {"Minute": 0})      # no hour named: every hour
        self.assertTrue(agent["RunAtLoad"])
        self.assertTrue(agent["ProgramArguments"][1].endswith("/db/backup-daily.sh"))
        with open(calls) as fh:
            self.assertEqual(fh.read().split("\n")[:-1], ["launchctl bootout", "plutil -lint", "launchctl bootstrap"])


if __name__ == "__main__":
    unittest.main()
