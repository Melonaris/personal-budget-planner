package ch.personalbudget.tax;

import ch.personalbudget.data.PeopleRepo;
import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.Rows.YearSettingsRow;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Optional;

/** Builds the {@link TaxProfile} of a scenario from its settings, the salary settings, birthday and wealth. */
@Service
public class TaxProfileService {

    private final PeopleRepo people;
    private final WealthService wealth;

    public TaxProfileService(PeopleRepo people, WealthService wealth) {
        this.people = people;
        this.wealth = wealth;
    }

    /** Empty while the scenario has no employer or no salary settings for its year. */
    public Optional<TaxProfile> profile(ScenarioRow s) {
        if (s.employerId() == null) {
            return Optional.empty();
        }
        return people.findYearSettings(s.employerId(), s.year()).map(y -> profile(s, y));
    }

    public TaxProfile profile(ScenarioRow s, YearSettingsRow y) {
        var w = wealth.wealth(s.userId(), s.year(), s.taxWealth());
        return new TaxProfile(s.taxCivilStatus(), s.taxDenomination(), s.taxChildren(), s.taxPartnerIncome(),
                WealthService.roundForTax(w.amount()), ageAtYearEnd(people.birthday(s.userId()), s.year()),
                y.ahvRate(), y.alvRate(), y.nbuRate(), y.pkMonthly());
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
