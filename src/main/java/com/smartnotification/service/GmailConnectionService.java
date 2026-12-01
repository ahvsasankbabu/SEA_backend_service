package com.smartnotification.service;

import java.time.Instant;

import org.springframework.stereotype.Service;

import com.google.api.services.gmail.model.WatchResponse;
import com.smartnotification.entity.ConnectedAccount;
import com.smartnotification.entity.User;
import com.smartnotification.repository.ConnectedAccountRepository;

/**
 * Links a Gmail account to an app user: stores its OAuth tokens, creates or
 * re-activates the connected-account row, and starts the Gmail push watch.
 * Shared by the browser OAuth flow and the native Android sign-in flow.
 */
@Service
public class GmailConnectionService {

    private final OAuthTokenService oauthTokenService;
    private final ConnectedAccountRepository connectedAccountRepository;
    private final GmailService gmailService;

    public GmailConnectionService(
            OAuthTokenService oauthTokenService,
            ConnectedAccountRepository connectedAccountRepository,
            GmailService gmailService) {

        this.oauthTokenService = oauthTokenService;
        this.connectedAccountRepository = connectedAccountRepository;
        this.gmailService = gmailService;
    }

    public ConnectedAccount connect(
            User appUser,
            String gmailEmail,
            String accessToken,
            String refreshToken,
            Instant expiresAt) {

        ConnectedAccount account = connectedAccountRepository
                .findByGmailEmail(gmailEmail)
                .orElse(null);

        if (account != null
                && account.isActive()
                && !account.getUser().getId().equals(appUser.getId())) {

            throw new IllegalStateException(
                    "Gmail account already connected to another user");
        }

        oauthTokenService.saveToken(gmailEmail, accessToken, refreshToken, expiresAt);

        if (account == null) {
            account = new ConnectedAccount();
            account.setGmailEmail(gmailEmail);
            account.setDisplayName(gmailEmail);
        }

        // Reconnecting a previously disconnected account must flip it back on.
        account.setUser(appUser);
        account.setActive(true);
        account = connectedAccountRepository.save(account);

        WatchResponse watchResponse = gmailService.startWatch(accessToken);

        oauthTokenService.updateHistoryId(
                gmailEmail,
                watchResponse.getHistoryId().longValue());

        return account;
    }
}
