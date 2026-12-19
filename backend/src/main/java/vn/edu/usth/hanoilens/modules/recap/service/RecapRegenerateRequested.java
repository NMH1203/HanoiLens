package vn.edu.usth.hanoilens.modules.recap.service;

import java.util.UUID;

/**
 * Internal domain event requesting asynchronous regeneration of an existing journey recap.
 */
public record RecapRegenerateRequested(UUID userId, UUID visitId, UUID recapId) {
}
