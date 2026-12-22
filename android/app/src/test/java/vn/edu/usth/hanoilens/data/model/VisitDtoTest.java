package vn.edu.usth.hanoilens.data.model;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import org.junit.Test;

public class VisitDtoTest {

    private final Gson gson = new Gson();

    private VisitDto visit(String status) {
        return gson.fromJson("{\"id\":\"visit-1\",\"status\":\"" + status
                + "\",\"destination\":{\"id\":\"site-1\"}}", VisitDto.class);
    }

    @Test
    public void onlyOpenVisitsForTheDisplayedSiteCanBeEnded() {
        assertTrue(visit(VisitDto.ACTIVE).isOpenForDestination("site-1"));
        assertTrue(visit(VisitDto.PAUSED).isOpenForDestination("site-1"));
        assertFalse(visit(VisitDto.ENDED).isOpenForDestination("site-1"));
        assertFalse(visit(VisitDto.ACTIVE).isOpenForDestination("site-2"));
        assertFalse(visit(VisitDto.ACTIVE).isOpenForDestination(null));
    }

    @Test
    public void incompleteVisitsCannotBeEnded() {
        VisitDto missingId = gson.fromJson(
                "{\"status\":\"ACTIVE\",\"destination\":{\"id\":\"site-1\"}}", VisitDto.class);
        VisitDto missingSite = gson.fromJson("{\"id\":\"visit-1\",\"status\":\"ACTIVE\"}", VisitDto.class);
        assertFalse(missingId.isOpenForDestination("site-1"));
        assertFalse(missingSite.isOpenForDestination("site-1"));
    }
}
