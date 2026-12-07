package vn.edu.usth.hanoilens.location;

import static org.junit.Assert.assertFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.Test;

/**
 * Guard for the "Location Memory-Only Rule" (SECURITY.md, Android PR checklist): device coordinates stay in memory
 * and are never logged or persisted. These are source checks, so a later edit that adds a Log call or a
 * SharedPreferences/Room write in the arrival code fails CI.
 */
public class LocationPrivacyTest {

    private static final String BASE = "src/main/java/vn/edu/usth/hanoilens/";

    private static List<Path> arrivalSources() throws IOException {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.list(Paths.get(BASE + "location"))) {
            stream.filter(p -> p.toString().endsWith(".java")).forEach(files::add);
        }
        files.add(Paths.get(BASE + "data/repository/ArrivalRepository.java"));
        files.add(Paths.get(BASE + "ui/explore/DirectionsFlow.java"));
        return files;
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    @Test
    public void arrivalCodeNeverLogs() throws IOException {
        for (Path path : arrivalSources()) {
            String source = read(path);
            assertFalse(path + " must not use android.util.Log", source.contains("android.util.Log"));
            assertFalse(path + " must not call Log.*", source.matches("(?s).*\\bLog\\.[a-z]\\(.*"));
            assertFalse(path + " must not print", source.contains("System.out") || source.contains("System.err"));
            assertFalse(path + " must not print stack traces", source.contains("printStackTrace"));
        }
    }

    @Test
    public void onlyGeofenceManagerPersistsAndOnlyPublicHeritageData() throws IOException {
        for (Path path : arrivalSources()) {
            if (path.getFileName().toString().equals("GeofenceManager.java")) {
                continue;
            }
            String source = read(path);
            assertFalse(path + " must not use SharedPreferences", source.contains("SharedPreferences"));
            assertFalse(path + " must not use Room", source.contains("androidx.room"));
        }
    }

    @Test
    public void geofenceManagerStoresNoDevicePositionKeys() throws IOException {
        String source = read(Paths.get(BASE + "location/GeofenceManager.java"));
        // The only stored coordinates are the heritage centre (KEY_LAT / KEY_LNG of the TrackingTarget).
        assertFalse(source.contains("lastKnown"));
        assertFalse(source.contains("getLastLocation"));
        assertFalse(source.contains("user_lat"));
        assertFalse(source.contains("device_lat"));
    }
}
