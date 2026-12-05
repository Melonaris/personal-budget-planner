package ch.personalbudget.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;

/** Check shared by the calls that save a new order. */
final class NewOrder {

    private NewOrder() {
    }

    /** The new order must name every stored entry exactly once; anything else is outdated or not the user's own. */
    static void checkSameIds(List<Long> wanted, Collection<Long> stored) {
        if (wanted.size() != stored.size() || !new HashSet<>(wanted).equals(new HashSet<>(stored))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ORDER_OUTDATED");
        }
    }
}
