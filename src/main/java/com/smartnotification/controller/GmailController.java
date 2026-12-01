package com.smartnotification.controller;

import java.time.Instant;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.google.api.client.auth.oauth2.TokenResponse;
import com.smartnotification.dto.ConnectedAccountResponse;
import com.smartnotification.dto.NativeGmailConnectRequest;
import com.smartnotification.entity.ConnectedAccount;
import com.smartnotification.entity.User;
import com.smartnotification.repository.UserRepository;
import com.smartnotification.service.FirebaseNotificationService;
import com.smartnotification.service.GmailConnectionService;
import com.smartnotification.service.GmailService;
import com.smartnotification.service.GoogleCredentialService;
import com.smartnotification.service.JwtService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@RestController
public class GmailController {

    private static final Logger log = LoggerFactory.getLogger(GmailController.class);

    private final FirebaseNotificationService firebaseNotificationService;
    private final GmailService gmailService;
    private final GmailConnectionService gmailConnectionService;
    private final GoogleCredentialService googleCredentialService;
    private final UserRepository userRepository;
    private final JwtService jwtService;

    public GmailController(
            FirebaseNotificationService firebaseNotificationService,
            GmailService gmailService,
            GmailConnectionService gmailConnectionService,
            GoogleCredentialService googleCredentialService,
            UserRepository userRepository,
            JwtService jwtService) {

        this.firebaseNotificationService = firebaseNotificationService;
        this.gmailService = gmailService;
        this.gmailConnectionService = gmailConnectionService;
        this.googleCredentialService = googleCredentialService;
        this.userRepository = userRepository;
        this.jwtService = jwtService;
    }

    /**
     * Browser OAuth flow (fallback): Google redirects here after consent.
     */
    @GetMapping("/gmail")
    public void gmail(
            @RegisteredOAuth2AuthorizedClient("google")
            OAuth2AuthorizedClient authorizedClient,
            OAuth2AuthenticationToken authenticationToken,
            HttpServletRequest request,
            HttpServletResponse response)
            throws Exception {

        String accessToken = authorizedClient.getAccessToken().getTokenValue();

        String refreshToken = authorizedClient.getRefreshToken() != null
                ? authorizedClient.getRefreshToken().getTokenValue()
                : null;

        OAuth2User googleUser = authenticationToken.getPrincipal();
        String gmailEmail = googleUser.getAttribute("email");

        String token = request.getParameter("token");
        if (token == null || token.isBlank()) {
            throw new RuntimeException("Missing JWT token");
        }

        User appUser = userRepository
                .findByPrimaryEmail(jwtService.extractEmail(token))
                .orElseThrow();

        gmailConnectionService.connect(
                appUser,
                gmailEmail,
                accessToken,
                refreshToken,
                authorizedClient.getAccessToken().getExpiresAt());

        response.sendRedirect("smartnotify://oauth-success");
    }

    /**
     * Server client ID the Android app passes to native Google Sign-In so it
     * can request a server auth code for this backend.
     */
    @GetMapping("/gmail/config")
    public Map<String, String> gmailConfig() {
        return Map.of("serverClientId", googleCredentialService.getClientId());
    }

    /**
     * Native Android flow: the app picks an account from the device's Google
     * accounts and sends us a one-time server auth code to exchange.
     */
    @PostMapping("/gmail/connect")
    public ConnectedAccountResponse connectNative(
            @RequestBody NativeGmailConnectRequest body) {

        if (body == null || body.getServerAuthCode() == null
                || body.getServerAuthCode().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "serverAuthCode is required");
        }

        String primaryEmail = SecurityContextHolder.getContext()
                .getAuthentication()
                .getName();

        User appUser = userRepository.findByPrimaryEmail(primaryEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));

        TokenResponse tokens;
        try {
            tokens = googleCredentialService.exchangeServerAuthCode(body.getServerAuthCode());
        } catch (Exception e) {
            log.warn("Server auth code exchange failed: {}", e.getMessage());
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Could not exchange Google auth code");
        }

        String gmailEmail = gmailService.getEmailAddress(tokens.getAccessToken());

        Instant expiresAt = tokens.getExpiresInSeconds() != null
                ? Instant.now().plusSeconds(tokens.getExpiresInSeconds())
                : null;

        ConnectedAccount account;
        try {
            account = gmailConnectionService.connect(
                    appUser,
                    gmailEmail,
                    tokens.getAccessToken(),
                    tokens.getRefreshToken(),
                    expiresAt);
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }

        return new ConnectedAccountResponse(
                account.getId(),
                account.getGmailEmail(),
                account.getDisplayName(),
                account.isActive(),
                account.getConnectedAt());
    }

    @GetMapping("/test-notification")
    public String testNotification() {

        try {

            firebaseNotificationService.sendNotification(
                    "YOUR_FCM_TOKEN",
                    "Test Sender",
                    "Smart Notification",
                    "Push notifications are working!",
                    "This is a test notification.",
                    "HIGH",
                    true,
                    "test@gmail.com");

            return "Notification sent successfully.";

        } catch (Exception e) {

            e.printStackTrace();

            return "Exception: " + e.getMessage();
        }
    }
}
