package vn.edu.usth.hanoilens.modules.recap.service;

import java.util.List;
import java.util.UUID;

/** Internal event published after a {@code JOURNEY} album is deleted to clean up derived export objects (T49). */
public record AlbumDeleted(UUID albumId, List<String> derivedAssetUris) {
}
