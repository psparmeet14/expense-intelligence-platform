-- V10 · check-ins (Phase 13.4 part D). Home shows one card at a time: last month's wrap-up, or the
-- check-in for the week just ended. Only that it was done is kept; its figures are worked out live.
CREATE TABLE check_in (
    kind         VARCHAR(5)  NOT NULL,
    period_start DATE        NOT NULL,
    done_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_check_in PRIMARY KEY (kind, period_start),
    CONSTRAINT ck_check_in_start CHECK (
        (kind = 'week' AND extract(isodow FROM period_start) = 1)
        OR (kind = 'month' AND extract(day FROM period_start) = 1))
);
