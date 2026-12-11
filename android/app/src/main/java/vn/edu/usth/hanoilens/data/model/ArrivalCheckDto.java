package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** Response of {@code POST /destinations/{id}/arrival-checks}. It never echoes the position that was sent. */
public class ArrivalCheckDto {

    public static final String STATUS_INSIDE = "INSIDE";

    @SerializedName("id")
    private String id;

    @SerializedName("destinationId")
    private String destinationId;

    @SerializedName("status")
    private String status;

    @SerializedName("canStartVisit")
    private boolean canStartVisit;

    public String getId() {
        return id;
    }

    public String getDestinationId() {
        return destinationId;
    }

    public String getStatus() {
        return status;
    }

    public boolean canStartVisit() {
        return canStartVisit;
    }

    /** True only for the one outcome that starts a visit: INSIDE with canStartVisit. */
    public boolean isArrival() {
        return STATUS_INSIDE.equals(status) && canStartVisit && id != null;
    }
}
