package ch.personalbudget.tax;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Everything an income tax table depends on. Two scenarios with the same profile share one table.
 * <ul>
 *   <li>household: civil status, denomination, children (the wealth table and the estimates are found by it)</li>
 *   <li>personal: the age</li>
 * </ul>
 * The table is keyed by net income and fetched at wealth 0, so neither the salary nor the wealth matter.
 * The wealth tax comes from the wealth table of the household. age is null while no birthday is saved.
 */
public record TaxProfile(String civilStatus, String denomination, int children, Integer age) {

    public String householdHash() {
        return sha256(String.join("|", civilStatus, denomination, String.valueOf(children)));
    }

    public String hash() {
        return sha256(String.join("|", householdHash(), age == null ? "" : age.toString()));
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
