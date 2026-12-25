package com.ayojon.controller;

import com.ayojon.model.User;
import com.ayojon.model.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Sign up and "who am I?". Spring Security handles login and logout itself (see SecurityConfig). */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository users;
    private final PasswordEncoder passwords;

    public AuthController(UserRepository users, PasswordEncoder passwords) {
        this.users = users;
        this.passwords = passwords;
    }

    /** A secret code the page sends back with every change, so other websites cannot fake a request. */
    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
    }

    @GetMapping("/me")
    public Map<String, Object> me(Principal principal) {
        if (principal == null) {
            return Map.of("authenticated", false);
        }
        Optional<User> user = users.findByEmail(principal.getName());
        if (user.isEmpty()) {
            return Map.of("authenticated", false);
        }
        return Map.of("authenticated", true, "user", user.get());
    }

    public record Signup(String name, String email, String password, String role) {
    }

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, String> signup(@RequestBody Signup request) {
        String name = request.name() == null ? "" : request.name().trim();
        String email = request.email() == null ? "" : request.email().trim().toLowerCase(Locale.ROOT);
        String password = request.password() == null ? "" : request.password();

        boolean validName = !name.isEmpty() && name.length() <= 100;
        boolean validEmail = email.length() <= 254 && email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
        // BCrypt can only use the first 72 bytes of a password.
        boolean validPassword = password.length() >= 8
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
        if (!validName || !validEmail || !validPassword) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Enter a name, a valid email, and a password of 8-72 bytes.");
        }

        // Nobody can sign up as an admin.
        String role = "organizer".equals(request.role()) ? "ORGANIZER" : "USER";
        try {
            users.create(name, email, passwords.encode(password), role);
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.");
        }
        return Map.of("message", "Your account is ready. Log in to continue.");
    }
}
