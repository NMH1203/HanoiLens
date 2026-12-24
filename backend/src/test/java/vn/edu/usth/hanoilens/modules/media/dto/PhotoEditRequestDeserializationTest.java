package vn.edu.usth.hanoilens.modules.media.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import vn.edu.usth.hanoilens.modules.media.dto.MediaDtos.PhotoEditRequest;

class PhotoEditRequestDeserializationTest {

    /** Matches Spring Boot's default ObjectMapper where FAIL_ON_UNKNOWN_PROPERTIES is disabled globally. */
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    @Test
    void validRecipeDeserializesAndRoundTrips() throws Exception {
        String json = """
                {
                  "crop": {"x": 0.1, "y": 0.1, "width": 0.8, "height": 0.8},
                  "rotationDegrees": 90.0,
                  "adjustments": {"exposure": 0.2, "highlights": -0.1, "shadows": 0.1, "temperature": 0.05},
                  "colorPreset": "HANOI_FILM",
                  "stickers": [{"stickerId": "stk_date", "x": 0.2, "y": 0.8, "scale": 1.0, "text": "24/12"}],
                  "captions": [{"text": "Hà Nội", "fontId": "fnt_sans_clean", "color": "#FFFFFF", "x": 0.5, "y": 0.5}]
                }
                """;
        PhotoEditRequest parsed = mapper.readValue(json, PhotoEditRequest.class);
        assertThat(parsed.colorPreset()).isEqualTo("HANOI_FILM");
        assertThat(parsed.stickers()).hasSize(1);
        assertThat(parsed.captions()).hasSize(1);

        String serialized = mapper.writeValueAsString(parsed);
        PhotoEditRequest reparsed = mapper.readValue(serialized, PhotoEditRequest.class);
        assertThat(reparsed).isEqualTo(parsed);
    }

    @Test
    void unknownPropertiesRejectedEvenWhenFailOnUnknownDisabledGlobally() {
        assertThatThrownBy(() -> mapper.readValue(
                "{\"colorPreset\":\"HANOI_FILM\",\"unexpectedFlag\":true}", PhotoEditRequest.class))
                .isInstanceOf(JsonMappingException.class);

        assertThatThrownBy(() -> mapper.readValue(
                "{\"crop\":{\"x\":0.0,\"y\":0.0,\"width\":0.5,\"height\":0.5,\"extra\":1}}", PhotoEditRequest.class))
                .isInstanceOf(JsonMappingException.class);

        assertThatThrownBy(() -> mapper.readValue(
                "{\"adjustments\":{\"exposure\":0.1,\"contrast\":0.5}}", PhotoEditRequest.class))
                .isInstanceOf(JsonMappingException.class);

        assertThatThrownBy(() -> mapper.readValue(
                "{\"stickers\":[{\"stickerId\":\"stk_date\",\"x\":0.2,\"y\":0.2,\"bad\":true}]}", PhotoEditRequest.class))
                .isInstanceOf(JsonMappingException.class);

        assertThatThrownBy(() -> mapper.readValue(
                "{\"captions\":[{\"text\":\"Hi\",\"fontId\":\"fnt_sans_clean\",\"x\":0.2,\"y\":0.2,\"bad\":true}]}", PhotoEditRequest.class))
                .isInstanceOf(JsonMappingException.class);
    }
}
