package vn.edu.usth.hanoilens.modules.identity;

import java.time.Instant;
import java.util.UUID;
import vn.edu.usth.hanoilens.shared.LocationPrecision;

/** Read model of a user; never contains the password hash or internal roles. */
public record UserView(UUID id, String displayName, String email, String locale,
                       LocationPrecision defaultLocationPrecision, boolean autoJourneyAlbum, Instant createdAt) {
}
