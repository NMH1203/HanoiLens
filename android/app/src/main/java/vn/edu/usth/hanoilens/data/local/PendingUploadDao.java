package vn.edu.usth.hanoilens.data.local;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;
import java.util.List;

/**
 * Room DAO for managing the offline photo upload queue (T55).
 */
@Dao
public interface PendingUploadDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(PendingUploadEntity entity);

    @Update
    void update(PendingUploadEntity entity);

    // UPLOADING rows can remain after the process is killed during a request.
    @Query("SELECT * FROM pending_uploads WHERE status IN ('QUEUED', 'UPLOADING') ORDER BY createdAtMs ASC")
    List<PendingUploadEntity> listResumableFifo();

    @Query("SELECT * FROM pending_uploads WHERE localId = :localId LIMIT 1")
    PendingUploadEntity findById(String localId);

    @Query("SELECT * FROM pending_uploads WHERE visitId = :visitId ORDER BY createdAtMs DESC")
    LiveData<List<PendingUploadEntity>> observeByVisit(String visitId);

    @Query("SELECT * FROM pending_uploads ORDER BY createdAtMs DESC")
    LiveData<List<PendingUploadEntity>> observeAll();

    @Query("DELETE FROM pending_uploads WHERE localId = :localId")
    void deleteById(String localId);

    @Query("DELETE FROM pending_uploads WHERE status = 'READY'")
    void deleteCompleted();
}
