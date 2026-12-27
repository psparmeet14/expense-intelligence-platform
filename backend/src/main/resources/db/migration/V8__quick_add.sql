-- V8 · quick add (Phase 13.4): three dates on the profile row, none of them part of its form, so
-- none is guarded by its version.
--
--   caught_up_to       "Nothing since": the owner said everything up to this day is logged. Current-
--                      month figures are measured to the later of this and the last everyday expense.
--   commitments_since  the first month whose commitments the owner saved. Earlier months have no
--                      flexible-money figure to compare against.
--   last_backup_at     when db/backup-daily.sh last made a good copy.
ALTER TABLE user_profile
    ADD COLUMN caught_up_to      DATE        NULL,
    ADD COLUMN commitments_since DATE        NULL,
    ADD COLUMN last_backup_at    TIMESTAMPTZ NULL;

-- Commitments saved before this was recorded: this month is the earliest that's certain.
UPDATE user_profile SET commitments_since = date_trunc('month', current_date)::date WHERE commitments_set;
