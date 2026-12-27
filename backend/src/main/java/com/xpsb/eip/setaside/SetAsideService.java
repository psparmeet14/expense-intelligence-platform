package com.xpsb.eip.setaside;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.domain.SetAside;
import com.xpsb.eip.domain.SetAsideAmount;
import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.repository.SetAsideAmountRepository;
import com.xpsb.eip.repository.SetAsideRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.repository.projection.SetAsidePayment;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.service.TypicalSpend;
import com.xpsb.eip.service.UnprocessableException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Set-asides (Phase 13.3): money put aside each month for a big purchase or a yearly bill.
 *
 * <ul>
 *   <li>The monthly amount is date-versioned like budgets and salary: a change applies from the
 *       current month, and past months keep theirs. Closing one stops amounts from the current
 *       month.</li>
 *   <li>The balance is worked out, never stored. Month by month from its start: add that month's
 *       amount, then take the month's payments (expenses marked as paid from it) in date order.
 *       A payment's covered part is the smaller of its amount and the balance at that point; the
 *       rest stays everyday spending in its month.</li>
 *   <li>The suggestion: how far each of the last 12 full months' everyday spending (outside the
 *       fixed categories) ran above the typical everyday month, counting only months above it,
 *       averaged per month and rounded up to ₹500. None with fewer than 6 full months.</li>
 * </ul>
 */
@Service
public class SetAsideService {

    /** DECIMAL(12,2): ten integer digits. */
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999.99");
    private static final BigDecimal STEP = BigDecimal.valueOf(500);
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final int NAME_MAX = 60;
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MMM yyyy", java.util.Locale.ENGLISH);
    static final int SUGGESTION_MONTHS = 12;
    static final int SUGGESTION_MIN_MONTHS = 6;

    private final SetAsideRepository setAsides;
    private final SetAsideAmountRepository amounts;
    private final TransactionRepository transactions;
    private final Clock clock;

    @Autowired
    public SetAsideService(SetAsideRepository setAsides, SetAsideAmountRepository amounts,
                           TransactionRepository transactions) {
        this(setAsides, amounts, transactions, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public SetAsideService(SetAsideRepository setAsides, SetAsideAmountRepository amounts,
                           TransactionRepository transactions, Clock clock) {
        this.setAsides = setAsides;
        this.amounts = amounts;
        this.transactions = transactions;
        this.clock = clock;
    }

    /**
     * One set-aside as of today. {@code monthlyAmount} is this month's (null once closed);
     * {@code saved} every month's amount so far, {@code paid} what payments drew from it, and
     * {@code balance = saved − paid}.
     */
    public record Item(Long id, String name, BigDecimal monthlyAmount, BigDecimal target, YearMonth since,
                       YearMonth closedFrom, BigDecimal saved, BigDecimal paid, BigDecimal balance) {}

    /** {@code monthly} rounded up to ₹500, over {@code months} full months; null without enough history. */
    public record Suggestion(BigDecimal monthly, int months) {}

    /** The open set-asides, and closed ones until their balance is spent. */
    public record Overview(YearMonth month, List<Item> items, BigDecimal monthlyTotal, Suggestion suggestion) {}

    /** What a create or change asks for; {@code target} null means none. */
    public record Draft(String name, BigDecimal monthlyAmount, BigDecimal target) {}

    /** A set-aside's amount in a month, or what payments in that month drew from it. */
    public record Line(Long id, String name, BigDecimal amount) {}

    /**
     * A month's set-aside amounts and what that month's payments drew from them (covered parts),
     * also by the payments' category.
     */
    public record MonthView(YearMonth month, List<Line> amounts, List<Line> draws, Map<String, BigDecimal> drawsByCategory) {
        public BigDecimal amountTotal() { return total(amounts); }
        public BigDecimal drawTotal() { return total(draws); }

        private static BigDecimal total(List<Line> lines) {
            return lines.stream().map(Line::amount).reduce(ZERO, BigDecimal::add);
        }
    }

    /** One set-aside over a month (Phase 13.4 part D): put aside, paid from it, and what was in it at the end. */
    public record MonthEnd(Long id, String name, BigDecimal added, BigDecimal paid, BigDecimal balance) {}

    // ----------------------------------------------------------------- reads

    @Transactional(readOnly = true)
    public Overview overview() {
        YearMonth now = YearMonth.now(clock);
        List<Item> items = new ArrayList<>();
        BigDecimal monthlyTotal = ZERO;
        for (Replay r : replayAll()) {
            boolean closed = r.setAside.getClosedOn() != null;
            if (closed && r.balance.signum() <= 0) {
                continue;   // closed and spent: nothing left to show
            }
            BigDecimal thisMonth = r.amountIn(now);
            monthlyTotal = monthlyTotal.add(thisMonth);
            items.add(new Item(r.setAside.getId(), r.setAside.getName(),
                    closed ? null : thisMonth, scale(r.setAside.getTarget()),
                    YearMonth.from(r.setAside.getStartedOn()),
                    closed ? YearMonth.from(r.setAside.getClosedOn()) : null,
                    r.saved, r.paid, r.balance));
        }
        return new Overview(now, items, monthlyTotal, suggestion(now));
    }

    /** {@code month}'s amounts and draws, for flexible money and the past-month card. */
    @Transactional(readOnly = true)
    public MonthView month(YearMonth month) {
        return month(month, month.atEndOfMonth());
    }

    /**
     * The same with the draws up to and including {@code upTo}. Payments draw in date order, so what a
     * later one took doesn't change an earlier day.
     */
    @Transactional(readOnly = true)
    public MonthView month(YearMonth month, LocalDate upTo) {
        List<Line> monthAmounts = new ArrayList<>();
        List<Line> draws = new ArrayList<>();
        Map<String, BigDecimal> byCategory = new HashMap<>();
        for (Replay r : replayAll()) {
            BigDecimal amount = r.amountIn(month);
            if (amount.signum() > 0) {
                monthAmounts.add(new Line(r.setAside.getId(), r.setAside.getName(), amount));
            }
            for (Draw d : r.draws) {
                if (d.within(month.atDay(1), upTo)) {
                    byCategory.merge(d.category(), d.amount(), BigDecimal::add);
                }
            }
            BigDecimal drawn = r.drawnBetween(month.atDay(1), upTo);
            if (drawn.signum() > 0) {
                draws.add(new Line(r.setAside.getId(), r.setAside.getName(), drawn));
            }
        }
        return new MonthView(month, monthAmounts, draws, byCategory);
    }

    /** Every set-aside that had something put in, paid or left in {@code month}, as it stood at its end. */
    @Transactional(readOnly = true)
    public List<MonthEnd> monthEnds(YearMonth month) {
        List<MonthEnd> out = new ArrayList<>();
        for (Replay r : replayAll()) {
            YearMonth start = YearMonth.from(r.setAside.getStartedOn());
            BigDecimal balance = ZERO;
            for (YearMonth m = start; !m.isAfter(month); m = m.plusMonths(1)) {
                balance = balance.add(r.amountIn(m));
            }
            balance = balance.subtract(r.drawnBetween(r.setAside.getStartedOn(), month.atEndOfMonth()));
            BigDecimal added = r.amountIn(month);
            BigDecimal paid = r.drawnBetween(month.atDay(1), month.atEndOfMonth());
            if (added.signum() > 0 || paid.signum() > 0 || balance.signum() > 0) {
                out.add(new MonthEnd(r.setAside.getId(), r.setAside.getName(), added, paid, balance));
            }
        }
        return out;
    }

    /** True when {@code id} names a set-aside that can still be paid from (it's listed). */
    @Transactional(readOnly = true)
    public boolean payable(Long id) {
        return id != null && overview().items().stream().anyMatch(i -> i.id().equals(id));
    }

    // ----------------------------------------------------------------- writes

    /** Where an entry's money came from after {@link #assign}: a set-aside, or the month (nulls). */
    public record Assignment(UUID txnId, Long setAsideId, String setAsideName) {}

    /**
     * Pay an expense from a set-aside, or from the month again ({@code setAsideId} null). Any
     * set-aside still listed can be paid from, closed ones included.
     */
    @Transactional
    public Assignment assign(UUID txnId, Long setAsideId) {
        Transaction t = transactions.findById(txnId)
                .orElseThrow(() -> new NotFoundException("no transaction " + txnId));
        String name = null;
        if (setAsideId != null) {
            requirePayable(t.getTxnType(), t.getTxnDate(), setAsideId);
            name = setAsides.findById(setAsideId).map(SetAside::getName).orElseThrow();
        }
        transactions.assignSetAside(txnId.toString(), setAsideId);
        return new Assignment(txnId, setAsideId, name);
    }

    /**
     * The checks for paying an entry of {@code txnType} dated {@code txnDate} from
     * {@code setAsideId} (422 when not): it's still listed, and {@link #requireStarted}.
     */
    @Transactional(readOnly = true)
    public void requirePayable(String txnType, LocalDate txnDate, Long setAsideId) {
        if ("expense".equals(txnType) && !payable(setAsideId)) {
            throw new UnprocessableException("no set-aside " + setAsideId + " to pay from");
        }
        requireStarted(txnType, txnDate, setAsideId);
    }

    /**
     * What stays true of an entry already paid from {@code setAsideId} when it's changed (Phase
     * 13.4): it's an expense, and not from before the set-aside's first month, when nothing was put
     * aside yet and the replay would cover none of it. The set-aside itself may be closed and spent
     * by now — often by this very entry.
     */
    @Transactional(readOnly = true)
    public void requireStarted(String txnType, LocalDate txnDate, Long setAsideId) {
        if (!"expense".equals(txnType)) {
            throw new UnprocessableException("only an expense can be paid from a set-aside");
        }
        SetAside s = setAsides.findById(setAsideId)
                .orElseThrow(() -> new UnprocessableException("no set-aside " + setAsideId + " to pay from"));
        YearMonth since = YearMonth.from(s.getStartedOn());
        if (txnDate != null && YearMonth.from(txnDate).isBefore(since)) {
            throw new UnprocessableException("Your " + s.getName() + " set-aside started in "
                    + since.format(MONTH_LABEL) + ", after this entry's month, so it can't pay for it.");
        }
    }

    @Transactional
    public Overview create(Draft draft) {
        String name = validName(draft.name(), null);
        BigDecimal amount = validAmount(draft.monthlyAmount(), "monthly amount");
        BigDecimal target = draft.target() == null ? null : validAmount(draft.target(), "target");
        LocalDate from = YearMonth.now(clock).atDay(1);
        SetAside saved = setAsides.saveAndFlush(new SetAside(name, target, from));
        amounts.saveAndFlush(new SetAsideAmount(saved.getId(), from, amount));
        return overview();
    }

    /** Name and target change at once; the amount from the current month on. */
    @Transactional
    public Overview change(Long id, Draft draft) {
        SetAside s = find(id);
        if (s.getClosedOn() != null) {
            throw new UnprocessableException("'" + s.getName() + "' is closed");
        }
        s.setName(validName(draft.name(), id));
        s.setTarget(draft.target() == null ? null : validAmount(draft.target(), "target"));
        BigDecimal amount = validAmount(draft.monthlyAmount(), "monthly amount");

        LocalDate from = YearMonth.now(clock).atDay(1);
        List<SetAsideAmount> rows = amounts.findBySetAsideIdOrderByEffectiveFromAsc(id);
        SetAsideAmount active = activeOn(rows, from);
        if (active == null || active.getMonthlyAmount().compareTo(amount) != 0) {
            amounts.deleteAll(rows.stream().filter(r -> r.getEffectiveFrom().isAfter(from)).toList());
            if (active != null && active.getEffectiveFrom().equals(from)) {
                active.setMonthlyAmount(amount);
            } else {
                if (active != null) {
                    active.endOn(from.minusDays(1));
                }
                amounts.save(new SetAsideAmount(id, from, amount));
            }
        }
        setAsides.flush();
        amounts.flush();
        return overview();
    }

    /** No amount from the current month on; the balance stays listed until it's spent. */
    @Transactional
    public Overview close(Long id) {
        SetAside s = find(id);
        if (s.getClosedOn() == null) {
            s.closeFrom(YearMonth.now(clock).atDay(1));
            setAsides.flush();
        }
        return overview();
    }

    // ----------------------------------------------------------------- the replay

    /** What a payment drew from a set-aside: its covered part. */
    private record Draw(LocalDate day, String category, BigDecimal amount) {
        boolean within(LocalDate from, LocalDate to) {
            return !day.isBefore(from) && !day.isAfter(to);
        }
    }

    /** One set-aside replayed up to the current month. */
    private static final class Replay {
        final SetAside setAside;
        final List<SetAsideAmount> rows;
        final List<Draw> draws = new ArrayList<>();
        BigDecimal saved = ZERO;
        BigDecimal paid = ZERO;
        BigDecimal balance = ZERO;

        Replay(SetAside setAside, List<SetAsideAmount> rows) {
            this.setAside = setAside;
            this.rows = rows;
        }

        BigDecimal drawnBetween(LocalDate from, LocalDate to) {
            return draws.stream().filter(d -> d.within(from, to)).map(Draw::amount).reduce(ZERO, BigDecimal::add);
        }

        /** The amount put aside in {@code month}: zero before it started or from its closing month. */
        BigDecimal amountIn(YearMonth month) {
            YearMonth start = YearMonth.from(setAside.getStartedOn());
            if (month.isBefore(start)) {
                return ZERO;
            }
            if (setAside.getClosedOn() != null && !month.isBefore(YearMonth.from(setAside.getClosedOn()))) {
                return ZERO;
            }
            SetAsideAmount row = activeOn(rows, month.atDay(1));
            return row == null ? ZERO : row.getMonthlyAmount().setScale(2, RoundingMode.HALF_UP);
        }
    }

    private List<Replay> replayAll() {
        YearMonth now = YearMonth.now(clock);
        Map<Long, List<SetAsideAmount>> rowsBy = new HashMap<>();
        for (SetAsideAmount a : amounts.findAllByOrderBySetAsideIdAscEffectiveFromAsc()) {
            rowsBy.computeIfAbsent(a.getSetAsideId(), k -> new ArrayList<>()).add(a);
        }
        Map<Long, List<SetAsidePayment>> paymentsBy = new HashMap<>();
        for (SetAsidePayment p : transactions.setAsidePayments(LocalDate.now(clock))) {
            paymentsBy.computeIfAbsent(p.getSetAsideId(), k -> new ArrayList<>()).add(p);
        }

        List<Replay> out = new ArrayList<>();
        for (SetAside s : setAsides.findAllByOrderByIdAsc()) {
            Replay r = new Replay(s, rowsBy.getOrDefault(s.getId(), List.of()));
            Map<YearMonth, List<SetAsidePayment>> byMonth = new LinkedHashMap<>();
            for (SetAsidePayment p : paymentsBy.getOrDefault(s.getId(), List.of())) {
                byMonth.computeIfAbsent(YearMonth.from(p.getTxnDate()), k -> new ArrayList<>()).add(p);
            }
            YearMonth start = YearMonth.from(s.getStartedOn());
            for (YearMonth m = start; !m.isAfter(now); m = m.plusMonths(1)) {
                BigDecimal amount = r.amountIn(m);
                r.saved = r.saved.add(amount);
                r.balance = r.balance.add(amount);
                for (SetAsidePayment p : byMonth.getOrDefault(m, List.of())) {
                    BigDecimal covered = p.getAmount().min(r.balance.max(ZERO)).setScale(2, RoundingMode.HALF_UP);
                    r.balance = r.balance.subtract(covered);
                    r.paid = r.paid.add(covered);
                    r.draws.add(new Draw(p.getTxnDate(), p.getCategory(), covered));
                }
            }
            // Payments dated before the set-aside started draw nothing: nothing was put aside yet.
            out.add(r);
        }
        return out;
    }

    // ----------------------------------------------------------------- the suggestion

    private Suggestion suggestion(YearMonth now) {
        List<YearMonth> full = new ArrayList<>();
        for (String m : transactions.months()) {
            YearMonth ym = YearMonth.parse(m);
            if (ym.isBefore(now)) {
                full.add(ym);
            }
        }
        if (full.size() > SUGGESTION_MONTHS) {
            full = full.subList(full.size() - SUGGESTION_MONTHS, full.size());
        }
        if (full.size() < SUGGESTION_MIN_MONTHS) {
            return null;
        }
        Map<String, BigDecimal> medians = TypicalSpend.medians(transactions, "expense", now);
        BigDecimal typical = ZERO;
        if (medians != null) {
            for (Map.Entry<String, BigDecimal> e : medians.entrySet()) {
                if (!Categories.FIXED.contains(e.getKey())) {
                    typical = typical.add(e.getValue());
                }
            }
        }
        Map<String, BigDecimal> everyday = new HashMap<>();
        for (CategoryMonthTotal row : transactions.categoryMonthTotals("expense",
                full.get(0).toString(), full.get(full.size() - 1).toString())) {
            if (!Categories.FIXED.contains(row.getCategory())) {
                everyday.merge(row.getYm(), row.getTotal(), BigDecimal::add);
            }
        }
        BigDecimal above = ZERO;
        for (YearMonth m : full) {
            BigDecimal over = everyday.getOrDefault(m.toString(), ZERO).subtract(typical);
            if (over.signum() > 0) {
                above = above.add(over);
            }
        }
        BigDecimal perMonth = above.divide(BigDecimal.valueOf(full.size()), 2, RoundingMode.HALF_UP);
        BigDecimal rounded = perMonth.divide(STEP, 0, RoundingMode.CEILING).multiply(STEP).setScale(2);
        return new Suggestion(rounded, full.size());
    }

    // ----------------------------------------------------------------- helpers

    private SetAside find(Long id) {
        return setAsides.findById(id).orElseThrow(() -> new NotFoundException("no set-aside " + id));
    }

    private static SetAsideAmount activeOn(List<SetAsideAmount> rows, LocalDate day) {
        for (SetAsideAmount a : rows) {
            if (!a.getEffectiveFrom().isAfter(day) && (a.getEffectiveTo() == null || !a.getEffectiveTo().isBefore(day))) {
                return a;
            }
        }
        return null;
    }

    private String validName(String raw, Long self) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty()) {
            throw new UnprocessableException("name is required");
        }
        if (name.length() > NAME_MAX) {
            throw new UnprocessableException("name: at most " + NAME_MAX + " characters");
        }
        for (Item i : overview().items()) {
            if (!i.id().equals(self) && i.name().equalsIgnoreCase(name)) {
                throw new ConflictException("a set-aside named '" + i.name() + "' already exists");
            }
        }
        return name;
    }

    private static BigDecimal validAmount(BigDecimal value, String what) {
        if (value == null || value.signum() <= 0) {
            throw new UnprocessableException(what + " must be more than zero");
        }
        if (value.stripTrailingZeros().scale() > 2) {
            throw new UnprocessableException(what + ": at most 2 decimal places");
        }
        if (value.compareTo(MAX_AMOUNT) > 0) {
            throw new UnprocessableException(what + " is too large");
        }
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }

    private static BigDecimal scale(BigDecimal v) {
        return v == null ? null : v.setScale(2, RoundingMode.HALF_UP);
    }
}
