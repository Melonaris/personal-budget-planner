package ch.personalbudget.tax;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Everything a tax table depends on. Two scenarios with the same profile share one table.
 * <ul>
 *   <li>household: civil status, denomination, children, partner income (used to find an estimate)</li>
 *   <li>personal: wealth (rounded to CHF 1'000) and age</li>
 *   <li>deductions: AHV, ALV, NBU rate and PK, because the table maps gross to tax via the net income</li>
 * </ul>
 * age is null while no birthday is saved; wealth is already rounded.
 */
public record TaxProfile(String civilStatus, String denomination, int children, BigDecimal partnerIncome,
                         BigDecimal wealth, Integer age,
                         BigDecimal ahvRate, BigDecimal alvRate, BigDecimal nbuRate, BigDecimal pkMonthly) {

    public String householdHash() {
        return sha256(String.join("|", civilStatus, denomination, String.valueOf(children), plain(partnerIncome)));
    }

    public String hash() {
        return sha256(String.join("|", householdHash(), plain(wealth), age == null ? "" : age.toString(),
                plain(ahvRate), plain(alvRate), plain(nbuRate), plain(pkMonthly)));
    }

    private static String plain(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
