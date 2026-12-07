package vn.edu.usth.hanoilens.data.model;

import com.google.gson.annotations.SerializedName;

/** {@code NamedRef} of openapi.yaml: an id with a display name. */
public class NamedRefDto {

    @SerializedName("id")
    private String id;

    @SerializedName("name")
    private String name;

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }
}
