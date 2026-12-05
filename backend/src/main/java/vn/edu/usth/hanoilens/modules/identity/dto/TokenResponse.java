package vn.edu.usth.hanoilens.modules.identity.dto;

import java.time.Instant;

/** Matches TokenPair in openapi.yaml */
public record TokenResponse(String accessToken, Instant expiresAt, String refreshToken) {
}
