package com.ayojon.controller;

import com.ayojon.model.User;
import com.ayojon.model.UserRepository;
import java.security.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Finds out who sent the request. Every controller that needs the logged-in user calls this. */
final class CurrentUser {

    private CurrentUser() {
    }

    /**
     * Spring gives us a Principal for the logged-in person. Its name is the email they logged in with.
     * We never trust a user id sent by the browser, because anyone could type another person's id.
     */
    static User find(Principal principal, UserRepository users) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return users.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Account no longer exists."));
    }

    static int findId(Principal principal, UserRepository users) {
        return find(principal, users).id();
    }
}
