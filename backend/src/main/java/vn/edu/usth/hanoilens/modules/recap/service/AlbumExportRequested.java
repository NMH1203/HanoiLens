package vn.edu.usth.hanoilens.modules.recap.service;

import java.util.UUID;

/** Internal event requesting asynchronous rendering of a {@code JPEG_ZIP} or {@code PDF} album export (T49). */
public record AlbumExportRequested(UUID exportId, UUID userId) {
}
