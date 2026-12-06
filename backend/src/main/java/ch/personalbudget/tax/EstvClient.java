package ch.personalbudget.tax;

import java.math.BigDecimal;
import java.util.List;

/**
 * The ESTV (Swiss Federal Tax Administration) tax calculator. Only tax inputs go out, never names.
 * The service is an internal, undocumented one, so everything that can go wrong is mapped to the exceptions below.
 */
public interface EstvClient {

    record Location(String locationId, String city, String canton, String zip) {
    }

    /**
     * One income and wealth tax calculation.
     * relationship / confession use the ESTV codes; partner fields are 0 for a single person.
     */
    record TaxRequest(int taxYear, String locationId, int relationship, int confession1, List<Integer> childAges,
                      int age1, BigDecimal netIncome1, BigDecimal wealth, int confession2, int age2,
                      BigDecimal netIncome2) {
    }

    /**
     * total is the net tax (TotalNetTax: federal + canton + municipality + church + personal tax - credits).
     * wealthTax is the wealth tax alone (canton + municipality + church), without the federal share, which has none.
     * available is false when the ESTV has no rates for that year yet: it answers 200 with all zeros then.
     */
    record TaxResult(BigDecimal total, boolean available, BigDecimal wealthTax) {
        public TaxResult(BigDecimal total, boolean available) {
            this(total, available, BigDecimal.ZERO);
        }
    }

    List<Location> searchLocation(String search, int taxYear) throws EstvException;

    TaxResult calculate(TaxRequest request) throws EstvException;

    /** Any failure; {@link TooManyRequests} is the one that means "slow down". */
    class EstvException extends Exception {
        public EstvException(String message) {
            super(message);
        }

        public EstvException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** HTTP 429 or 503. retryAfterSeconds is 0 if the service did not say. */
    class TooManyRequests extends EstvException {
        private final long retryAfterSeconds;

        public TooManyRequests(String message, long retryAfterSeconds) {
            super(message);
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public long retryAfterSeconds() {
            return retryAfterSeconds;
        }
    }
}
