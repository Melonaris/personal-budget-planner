package ch.personalbudget.tax;

import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.SettingsRepo;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Builds the {@link TaxProfile} of a scenario from its settings, the salary settings, birthday and wealth. */
@Service
public class TaxProfileService {

    private final SettingsRepo settings;
    private final WealthService wealth;

    public TaxProfileService(SettingsRepo settings, WealthService wealth) {
        this.settings = settings;
        this.wealth = wealth;
    }

    public TaxProfile profile(ScenarioRow s) {
        return profile(s.year(), s.taxCivilStatus(), s.taxDenomination(), s.taxChildren(),
                s.taxPartnerIncome(), s.taxWealth());
    }

    /** Profile of tax inputs that need not be saved on a scenario (preview of a table). */
    public TaxProfile profile(int year, String civilStatus, String denomination, int children,
                              BigDecimal partnerIncome, BigDecimal manualWealth) {
        var w = wealth.wealth(year, manualWealth);
        return new TaxProfile(civilStatus, denomination, children, partnerIncome,
                WealthService.roundForTax(w.amount()), ageAtYearEnd(settings.birthday(), year));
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
