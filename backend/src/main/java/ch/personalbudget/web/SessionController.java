package ch.personalbudget.web;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Logging in and out happens at the SSO service; the frontend only asks whether it is still logged in. */
@RestController
public class SessionController {

    /** 204 while logged in (in either mode; the answer says nothing about it), otherwise 401 from the security layer. */
    @GetMapping("/api/auth/session")
    public ResponseEntity<Void> session() {
        return ResponseEntity.noContent().build();
    }
}
