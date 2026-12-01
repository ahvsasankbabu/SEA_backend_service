package com.smartnotification.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import com.smartnotification.dto.ConnectedAccountResponse;
import com.smartnotification.entity.ConnectedAccount;
import com.smartnotification.entity.User;
import com.smartnotification.repository.ConnectedAccountRepository;
import com.smartnotification.repository.UserRepository;

@RestController
@RequestMapping("/accounts")
public class ConnectedAccountController {

    private final ConnectedAccountRepository repository;
    private final UserRepository userRepository;

    public ConnectedAccountController(
            ConnectedAccountRepository repository,
            UserRepository userRepository) {
        this.repository = repository;
        this.userRepository = userRepository;
    }

    private User currentUser() {
        String email = SecurityContextHolder.getContext()
                .getAuthentication()
                .getName();

        return userRepository.findByPrimaryEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    @GetMapping
    public List<ConnectedAccountResponse> getAccounts() {

        return repository.findByUser(currentUser())
                .stream()
                .map(a -> new ConnectedAccountResponse(
                        a.getId(),
                        a.getGmailEmail(),
                        a.getDisplayName(),
                        a.isActive(),
                        a.getConnectedAt()))
                .toList();
    }

    @DeleteMapping("/{id}")
    public String disconnect(
            @PathVariable Long id) {

        ConnectedAccount account =
                repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (!account.getUser().getId().equals(currentUser().getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        account.setActive(false);

        repository.save(account);

        return "Disconnected";
    }
}
