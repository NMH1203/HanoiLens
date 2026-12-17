/**
 * Destinations, landmarks, reference images and geofence arrival checks.
 * Owns tables: destinations, landmarks, artifacts, reference_images, arrival_checks, stamps (the catalogue).
 * Other modules use {@link vn.edu.usth.hanoilens.modules.destination.DestinationApi} and
 * {@link vn.edu.usth.hanoilens.modules.destination.StampCatalogueApi}.
 */
@ApplicationModule(displayName = "Destination")
package vn.edu.usth.hanoilens.modules.destination;

import org.springframework.modulith.ApplicationModule;
