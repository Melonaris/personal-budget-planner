package db.migration;

import ch.personalbudget.calc.Formula;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Formulas in budget amounts. A position gets a formula column, and every group and position (outside the Sparen
 * group) needs a variable of its own within its budget:
 * <ul>
 *   <li>a name whose variable is already taken in the budget gets a number ("Abos 2"); groups go first, then the
 *       positions, each in the order of the page;</li>
 *   <li>a name that becomes brutto, netto or netto_nach_steuern gets a number too ("Netto 2");</li>
 *   <li>a name without a letter gets "Gruppe " or "Position " in front ("2024" becomes "Position 2024").</li>
 * </ul>
 * Written in Java, so the variables are made by the same rule as in the app.
 */
public class V34__budget_formulas extends BaseJavaMigration {

    private static final int MAX_NAME = 200;

    private record Named(String table, long id, String name, boolean group) {
    }

    @Override
    public void migrate(Context context) throws Exception {
        Connection c = context.getConnection();
        try (Statement st = c.createStatement()) {
            st.execute("alter table budget_item add column formula text");
        }
        List<Long> scenarios = new ArrayList<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("select id from scenario order by id")) {
            while (rs.next()) {
                scenarios.add(rs.getLong(1));
            }
        }
        for (long scenario : scenarios) {
            renameInScenario(c, scenario);
        }
    }

    private static void renameInScenario(Connection c, long scenario) throws SQLException {
        List<Named> names = new ArrayList<>();
        List<Long> groups = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "select id, name from budget_group where scenario_id = ? and kind = 'NORMAL' order by sort_order, id")) {
            ps.setLong(1, scenario);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    groups.add(rs.getLong(1));
                    names.add(new Named("budget_group", rs.getLong(1), rs.getString(2), true));
                }
            }
        }
        for (long group : groups) {
            try (PreparedStatement ps = c.prepareStatement(
                    "select id, name from budget_item where group_id = ? order by sort_order, id")) {
                ps.setLong(1, group);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        names.add(new Named("budget_item", rs.getLong(1), rs.getString(2), false));
                    }
                }
            }
        }
        // first those that keep their name, so a new number never takes a name that is already there
        Set<String> taken = new HashSet<>(Formula.INCOME);
        List<Named> renamed = new ArrayList<>();
        for (Named n : names) {
            if (Formula.hasLetter(n.name()) && taken.add(Formula.variable(n.name()))) {
                continue;
            }
            renamed.add(n);
        }
        for (Named n : renamed) {
            String name = n.name();
            if (!Formula.hasLetter(name)) {
                name = cut((n.group() ? "Gruppe " : "Position ") + name.strip(), "");
            }
            String free = name;
            for (int number = 2; taken.contains(Formula.variable(free)); number++) {
                free = cut(name, " " + number);
            }
            taken.add(Formula.variable(free));
            if (!free.equals(n.name())) {
                try (PreparedStatement ps = c.prepareStatement("update " + n.table() + " set name = ? where id = ?")) {
                    ps.setString(1, free);
                    ps.setLong(2, n.id());
                    ps.executeUpdate();
                }
            }
        }
    }

    /** name + suffix, with the name shortened so that the whole fits into the column. */
    private static String cut(String name, String suffix) {
        String base = name.strip();
        if (base.length() + suffix.length() > MAX_NAME) {
            base = base.substring(0, MAX_NAME - suffix.length()).strip();
        }
        return base + suffix;
    }
}
