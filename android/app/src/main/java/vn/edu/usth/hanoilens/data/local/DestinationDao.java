package vn.edu.usth.hanoilens.data.local;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import java.util.List;

@Dao
public interface DestinationDao {

    @Query("SELECT * FROM destinations ORDER BY isFeatured DESC, name ASC")
    LiveData<List<DestinationEntity>> getAllDestinations();

    @Query("SELECT * FROM destinations WHERE id = :id LIMIT 1")
    LiveData<DestinationEntity> getDestinationById(String id);

    /** Offline fallback for search and the heritage list. {@code area} may be null. */
    @Query("SELECT * FROM destinations WHERE (:area IS NULL OR area = :area) "
            + "ORDER BY isFeatured DESC, name ASC")
    List<DestinationEntity> getCachedByArea(String area);

    /** Offline fallback for search and the heritage list. {@code pattern} is a LIKE pattern or null; {@code area} may be null. */
    @Query("SELECT * FROM destinations WHERE (:area IS NULL OR area = :area) "
            + "AND (:pattern IS NULL OR name LIKE :pattern ESCAPE '\\' OR summary LIKE :pattern ESCAPE '\\') "
            + "ORDER BY isFeatured DESC, name ASC")
    List<DestinationEntity> findCached(String area, String pattern);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<DestinationEntity> destinations);

    /**
     * Removes cached rows older than {@code cutoff} (epoch millis). {@code insertAll} only adds or replaces, so
     * without this a destination that was hidden or removed on the server stayed on Home forever.
     */
    @Query("DELETE FROM destinations WHERE cachedAt < :cutoff")
    int deleteCachedBefore(long cutoff);

}
