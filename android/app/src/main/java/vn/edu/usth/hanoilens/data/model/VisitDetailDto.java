package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** openapi.yaml schema VisitDetail: the Visit fields plus the landmarks unlocked on this visit. */
public class VisitDetailDto extends VisitDto {
    @SerializedName("landmarks") private List<VisitLandmarkDto> landmarks;

    public List<VisitLandmarkDto> getLandmarks() {
        return landmarks == null ? new ArrayList<>() : landmarks;
    }

    public Set<String> unlockedLandmarkIds() {
        Set<String> ids = new HashSet<>();
        for (VisitLandmarkDto landmark : getLandmarks()) {
            ids.add(landmark.getLandmarkId());
        }
        return ids;
    }
}
