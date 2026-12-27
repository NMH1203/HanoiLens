package vn.edu.usth.hanoilens.modules.recap.service;

import java.util.UUID;

/** Internal event requesting asynchronous composition/recomposition of a {@code JOURNEY} album (T49). */
public record AlbumComposeRequested(UUID albumId, UUID userId) {
}
