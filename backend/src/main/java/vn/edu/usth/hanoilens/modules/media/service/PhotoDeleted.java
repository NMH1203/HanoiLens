package vn.edu.usth.hanoilens.modules.media.service;

import java.util.List;
import java.util.UUID;

/**
 * Internal domain event published when a photo row is deleted from the database, triggering
 * best-effort S3 object cleanup after transaction commit (Task T47).
 */
record PhotoDeleted(UUID photoId, List<String> storageUris) {
}
