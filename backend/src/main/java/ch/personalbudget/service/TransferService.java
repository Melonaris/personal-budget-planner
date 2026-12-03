package ch.personalbudget.service;

import ch.personalbudget.data.AccountRepo;
import ch.personalbudget.data.Rows.AccountRow;
import ch.personalbudget.data.Rows.GroupRow;
import ch.personalbudget.data.Rows.ItemRow;
import ch.personalbudget.data.Rows.TargetRow;
import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.service.CalculationService.Calculation;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-account monthly transfer summary: what has to arrive on each account every month
 * (budget items, credit payments and savings shares assigned to it).
 */
@Service
public class TransferService {

    /** kind: ITEM, CREDIT, SAVING or PILLAR3A. label is the item, credit or target name. */
    public record Line(String kind, String label, BigDecimal amount) {
    }

    /** accountId is null for the entry that collects everything without an account. */
    public record AccountTransfer(Long accountId, String name, String bank, String kind, BigDecimal total,
                                  List<Line> lines) {
    }

    private final CalculationService calculation;
    private final CreditService credits;
    private final ScenarioRepo scenarios;
    private final AccountRepo accounts;

    public TransferService(CalculationService calculation, CreditService credits, ScenarioRepo scenarios,
                           AccountRepo accounts) {
        this.calculation = calculation;
        this.credits = credits;
        this.scenarios = scenarios;
        this.accounts = accounts;
    }

    public List<AccountTransfer> transfers(long userId, long scenarioId) {
        Calculation calc = calculation.calculate(userId, scenarioId);

        Map<Long, List<Line>> byAccount = new LinkedHashMap<>();
        List<Line> unassigned = new ArrayList<>();
        for (GroupRow g : scenarios.groups(scenarioId)) {
            if (!g.active()) {
                continue;
            }
            for (ItemRow i : scenarios.items(g.id())) {
                if (i.active()) {
                    add(byAccount, unassigned, i.accountId(),
                            new Line("ITEM", i.name(), calc.itemMonthly().getOrDefault(i.id(), BigDecimal.ZERO)));
                }
            }
        }
        for (CreditService.CreditView v : credits.views(scenarioId)) {
            if (v.countsNow() && v.summary().monthlyPayment().signum() > 0) {
                add(byAccount, unassigned, v.credit().accountId(),
                        new Line("CREDIT", v.credit().name(), v.summary().monthlyPayment()));
            }
        }
        for (TargetRow t : scenarios.targets(scenarioId)) {
            BigDecimal amount = calc.result().allocations().getOrDefault(t.name(), BigDecimal.ZERO);
            add(byAccount, unassigned, t.accountId(), new Line("SAVING", t.name(), amount));
        }
        // the pillar 3a payment has no account of its own
        BigDecimal pillar3a = calc.result().pillar3aMonthly();
        if (pillar3a.signum() > 0) {
            unassigned.add(new Line("PILLAR3A", "3a", pillar3a));
        }

        List<AccountTransfer> result = new ArrayList<>();
        for (AccountRow a : accounts.list(userId)) {
            List<Line> lines = byAccount.getOrDefault(a.id(), List.of());
            result.add(new AccountTransfer(a.id(), a.name(), a.bank(), a.kind(), sum(lines), lines));
        }
        if (!unassigned.isEmpty()) {
            result.add(new AccountTransfer(null, null, null, null, sum(unassigned), unassigned));
        }
        return result;
    }

    private static void add(Map<Long, List<Line>> byAccount, List<Line> unassigned, Long accountId, Line line) {
        if (accountId == null) {
            unassigned.add(line);
        } else {
            byAccount.computeIfAbsent(accountId, k -> new ArrayList<>()).add(line);
        }
    }

    private static BigDecimal sum(List<Line> lines) {
        return lines.stream().map(Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
