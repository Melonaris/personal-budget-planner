package ch.personalbudget.tax;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.ScenarioRow;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Builds the {@link TaxProfile} of a scenario from its settings, the salary settings, birthday and wealth. */
@Service
public class TaxProfileService {

    private final PeopleRepo people;
    private final WealthService wealth;

    public TaxProfileService(PeopleRepo people, WealthService wealth) {
        this.people = people;
        this.wealth = wealth;
    }

    public TaxProfile profile(ScenarioRow s) {
        return profile(s.userId(), s.year(), s.taxCivilStatus(), s.taxDenomination(), s.taxChildren(),
                s.taxPartnerIncome(), s.taxWealth());
    }

    /** Profile of tax inputs that need not be saved on a scenario (preview of a table). */
    public TaxProfile profile(long userId, int year, String civilStatus, String denomination, int children,
                              BigDecimal partnerIncome, BigDecimal manualWealth) {
        var w = wealth.wealth(userId, year, manualWealth);
        return new TaxProfile(civilStatus, denomination, children, partnerIncome,
                WealthService.roundForTax(w.amount()), ageAtYearEnd(people.birthday(userId), year));
    }

    /** Age on 31 December of the tax year; null without birthday. */
    public static Integer ageAtYearEnd(LocalDate birthday, int taxYear) {
        if (birthday == null) {
            return null;
        }
        // by 31 December everyone has had the birthday of that year
        return taxYear - birthday.getYear();
    }
}
