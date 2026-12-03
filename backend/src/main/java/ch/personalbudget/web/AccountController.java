package ch.personalbudget.web;

import ch.personalbudget.data.AccountRepo;
import ch.personalbudget.data.Rows.AccountRow;
import ch.personalbudget.security.AppUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Bank accounts. Deleting one only clears the link on items, targets and credits that used it. */
@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    public record AccountBody(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 200) String bank,
            @NotBlank @Pattern(regexp = "SALARY|EXPENSES|SAVINGS|EMERGENCY|INVESTMENT") String kind) {
    }

    private final AccountRepo accounts;

    public AccountController(AccountRepo accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    public List<AccountRow> list(@AuthenticationPrincipal AppUser me) {
        return accounts.list(me.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountRow create(@AuthenticationPrincipal AppUser me, @Valid @RequestBody AccountBody b) {
        String name = b.name().trim();
        if (accounts.nameExists(me.id(), name, -1)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        return get(me, accounts.insert(me.id(), name, blankToNull(b.bank()), b.kind()));
    }

    @PutMapping("/{id}")
    public AccountRow update(@AuthenticationPrincipal AppUser me, @PathVariable long id,
                             @Valid @RequestBody AccountBody b) {
        get(me, id);
        String name = b.name().trim();
        if (accounts.nameExists(me.id(), name, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        accounts.update(me.id(), id, name, blankToNull(b.bank()), b.kind());
        return get(me, id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        get(me, id);
        accounts.delete(me.id(), id);
    }

    private AccountRow get(AppUser me, long id) {
        return accounts.find(me.id(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
