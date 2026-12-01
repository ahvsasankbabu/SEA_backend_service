package com.smartnotification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.google.api.services.gmail.model.WatchResponse;
import com.smartnotification.entity.ConnectedAccount;
import com.smartnotification.repository.ConnectedAccountRepository;

/**
 * Gmail push watches expire after 7 days. This re-arms the watch for every
 * active connected account so Pub/Sub keeps delivering to /gmail/push.
 *
 * Runs daily and also once at startup, because on hosts that sleep when idle
 * (e.g. Render free tier) the daily cron can be missed.
 */
@Service
public class GmailWatchRenewalService {

    private static final Logger log = LoggerFactory.getLogger(GmailWatchRenewalService.class);

    private final ConnectedAccountRepository connectedAccountRepository;
    private final GoogleCredentialService googleCredentialService;
    private final GmailService gmailService;
    private final OAuthTokenService oauthTokenService;

    public GmailWatchRenewalService(
            ConnectedAccountRepository connectedAccountRepository,
            GoogleCredentialService googleCredentialService,
            GmailService gmailService,
            OAuthTokenService oauthTokenService) {

        this.connectedAccountRepository = connectedAccountRepository;
        this.googleCredentialService = googleCredentialService;
        this.gmailService = gmailService;
        this.oauthTokenService = oauthTokenService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void renewOnStartup() {
        renewAllWatches();
    }

    // Daily at 2 AM server time.
    @Scheduled(cron = "0 0 2 * * *")
    public void renewDaily() {
        renewAllWatches();
    }

    public void renewAllWatches() {
        var accounts = connectedAccountRepository.findByActiveTrue();
        log.info("Renewing Gmail watch for {} connected account(s)", accounts.size());

        int renewed = 0;
        for (ConnectedAccount account : accounts) {
            if (renewWatch(account.getGmailEmail())) {
                renewed++;
            }
        }

        log.info("Gmail watch renewal finished: {}/{} succeeded", renewed, accounts.size());
    }

    private boolean renewWatch(String gmailEmail) {
        try {
            var token = oauthTokenService.getToken(gmailEmail);
            if (token.isEmpty()) {
                log.warn("Skipping Gmail watch renewal for {}: no OAuth token stored", gmailEmail);
                return false;
            }

            String accessToken = googleCredentialService.getValidAccessToken(gmailEmail);
            WatchResponse response = gmailService.startWatch(accessToken);

            // Only seed the history cursor if we never had one; overwriting it
            // would skip emails that arrived since the last processed push.
            if (token.get().getLastHistoryId() == null && response.getHistoryId() != null) {
                oauthTokenService.updateHistoryId(gmailEmail, response.getHistoryId().longValue());
            }

            log.info("Gmail watch renewed for {} (expires at {})", gmailEmail, response.getExpiration());
            return true;

        } catch (Exception e) {
            log.error("Gmail watch renewal failed for {}: {}", gmailEmail, e.getMessage(), e);
            return false;
        }
    }
}
