package ch.personalbudget.web;

import ch.personalbudget.data.AccountRepo;
import ch.personalbudget.data.Rows.AccountRow;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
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
            @Size(max = 200) String bank) {
    }

    private final AccountRepo accounts;

    public AccountController(AccountRepo accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    public List<AccountRow> list() {
        return accounts.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountRow create(@Valid @RequestBody AccountBody b) {
        String name = b.name().trim();
        if (accounts.nameExists(name, -1)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        return get(accounts.insert(name, blankToNull(b.bank())));
    }

    @PutMapping("/{id}")
    public AccountRow update(@PathVariable long id,
                             @Valid @RequestBody AccountBody b) {
        get(id);
        String name = b.name().trim();
        if (accounts.nameExists(name, id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NAME_EXISTS");
        }
        accounts.update(id, name, blankToNull(b.bank()));
        return get(id);
    }

    /** All accounts, in their new order. Lists and the transfer summary follow it. */
    @PutMapping("/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void order(@RequestBody List<Long> ids) {
        NewOrder.checkSameIds(ids, accounts.list().stream().map(AccountRow::id).toList());
        accounts.order(ids);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        get(id);
        accounts.delete(id);
    }

    private AccountRow get(long id) {
        return accounts.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
