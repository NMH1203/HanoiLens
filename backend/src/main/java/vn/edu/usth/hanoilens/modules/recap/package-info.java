/**
 * Recaps, user-composed journey albums, and asynchronous album exports (Tasks T39 &amp; T49).
 * Owns tables: {@code recaps}, {@code recap_photos}, {@code albums}, {@code album_visits},
 * {@code album_photos}, {@code album_exports}. Serves private endpoints under {@code /v1/recaps},
 * {@code /v1/albums}, and the shared {@code /v1/exports/{exportId}} lookup.
 */
@ApplicationModule(displayName = "Recap")
package vn.edu.usth.hanoilens.modules.recap;

import org.springframework.modulith.ApplicationModule;
