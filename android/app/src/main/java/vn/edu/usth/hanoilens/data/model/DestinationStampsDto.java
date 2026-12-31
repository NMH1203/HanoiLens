package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;

/** One element of GET /me/stamps: a destination with its heritage stamp and landmark stamps. */
public class DestinationStampsDto {
    @SerializedName("destination") private NamedRefDto destination;
    @SerializedName("heritageStamp") private CollectedStampDto heritageStamp;
    @SerializedName("landmarkStamps") private List<CollectedStampDto> landmarkStamps;

    public NamedRefDto getDestination() { return destination; }
    public CollectedStampDto getHeritageStamp() { return heritageStamp; }

    public List<CollectedStampDto> getLandmarkStamps() {
        return landmarkStamps == null ? new ArrayList<>() : landmarkStamps;
    }

    /** Stamps of this destination in total: the heritage stamp plus one per landmark. */
    public int total() {
        return (heritageStamp == null ? 0 : 1) + getLandmarkStamps().size();
    }

    public int collected() {
        int n = heritageStamp != null && heritageStamp.isCollected() ? 1 : 0;
        for (CollectedStampDto stamp : getLandmarkStamps()) {
            n += stamp.isCollected() ? 1 : 0;
        }
        return n;
    }
}
