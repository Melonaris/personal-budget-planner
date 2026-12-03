package ch.personalbudget.web;

import ch.personalbudget.data.ScenarioRepo;
import ch.personalbudget.security.AppUser;
import ch.personalbudget.service.TransferService;
import ch.personalbudget.service.TransferService.AccountTransfer;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Monthly transfer summary per account for a scenario. */
@RestController
@RequestMapping("/api")
public class TransferController {

    private final TransferService transfers;
    private final ScenarioRepo scenarios;

    public TransferController(TransferService transfers, ScenarioRepo scenarios) {
        this.transfers = transfers;
        this.scenarios = scenarios;
    }

    @GetMapping("/scenarios/{id}/transfers")
    public List<AccountTransfer> transfers(@AuthenticationPrincipal AppUser me, @PathVariable long id) {
        scenarios.find(me.id(), id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
        return transfers.transfers(me.id(), id);
    }
}
