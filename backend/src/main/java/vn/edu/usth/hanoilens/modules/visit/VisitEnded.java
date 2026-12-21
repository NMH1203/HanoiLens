package vn.edu.usth.hanoilens.modules.visit;

import java.time.Instant;
import java.util.UUID;

/** Published synchronously when a visit ends. The recap listener records successful creation. */
public final class VisitEnded {

    private final UUID userId;
    private final UUID visitId;
    private final UUID recapId;
    private final Instant endedAt;
    private boolean recapCreated;

    public VisitEnded(UUID userId, UUID visitId, UUID recapId, Instant endedAt) {
        this.userId = userId;
        this.visitId = visitId;
        this.recapId = recapId;
        this.endedAt = endedAt;
    }

    public UUID userId() { return userId; }
    public UUID visitId() { return visitId; }
    public UUID recapId() { return recapId; }
    public Instant endedAt() { return endedAt; }
    public boolean recapCreated() { return recapCreated; }

    public void markRecapCreated() {
        recapCreated = true;
    }
}
