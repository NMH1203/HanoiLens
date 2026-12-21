/**
 * Recaps and auto journey albums (Task T39). Owns tables: {@code recaps}, {@code recap_photos}.
 * Reacts to {@link vn.edu.usth.hanoilens.modules.visit.VisitEnded} by creating a {@code PENDING}
 * recap synchronously in the visit-end transaction, then asynchronously generates the journey
 * recap ({@code PENDING -> PROCESSING -> READY / FAILED}) on {@code recapTaskExecutor} in an
 * isolated transaction, and serves private read, edit, and idempotent regenerate endpoints under
 * {@code /v1/recaps}.
 */
@ApplicationModule(displayName = "Recap")
package vn.edu.usth.hanoilens.modules.recap;

import org.springframework.modulith.ApplicationModule;
