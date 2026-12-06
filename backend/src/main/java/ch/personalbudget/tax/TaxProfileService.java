package ch.personalbudget.tax;

import ch.personalbudget.data.Rows.ScenarioRow;
import ch.personalbudget.data.SettingsRepo;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

/** Builds the {@link TaxProfile} of a scenario from its settings and the birthday. */
@Service
public class TaxProfileService {

    private final SettingsRepo settings;

    public TaxProfileService(SettingsRepo settings) {
        this.settings = settings;
    }

    public TaxProfile profile(ScenarioRow s) {
        return profile(s.year(), s.taxCivilStatus(), s.taxDenomination(), s.taxChildren());
    }

    /** Profile of tax inputs that need not be saved on a scenario (preview of a table). */
    public TaxProfile profile(int year, String civilStatus, String denomination, int children) {
        return new TaxProfile(civilStatus, denomination, children, ageAtYearEnd(settings.birthday(), year));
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
