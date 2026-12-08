package ch.personalbudget.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * An error with a code and values for its message, for example FORMULA_CIRCLE with the chain
 * "handy → abos → handy". The API sends the code as "detail" and the values as "params".
 */
public class ApiError extends ResponseStatusException {

    private final transient Map<String, Object> params;

    public ApiError(HttpStatus status, String code, Map<String, Object> params) {
        super(status, code);
        this.params = Map.copyOf(params);
    }

    public Map<String, Object> params() {
        return params;
    }
}
