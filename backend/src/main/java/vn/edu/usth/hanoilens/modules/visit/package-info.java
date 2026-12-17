/**
 * Visits: lifecycle, landmark check-ins and stamps.
 * Owns tables: visits, visit_landmarks, user_stamps (the stamp catalogue belongs to the destination module).
 * Publishes {@link vn.edu.usth.hanoilens.modules.visit.VisitEnded}.
 */
@ApplicationModule(displayName = "Visit")
package vn.edu.usth.hanoilens.modules.visit;

import org.springframework.modulith.ApplicationModule;
