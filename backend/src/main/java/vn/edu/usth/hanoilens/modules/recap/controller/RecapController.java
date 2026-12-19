package vn.edu.usth.hanoilens.modules.recap.controller;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.RecapView;
import vn.edu.usth.hanoilens.modules.recap.dto.RecapDtos.UpdateRecapRequest;
import vn.edu.usth.hanoilens.modules.recap.service.RecapService;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.IdempotencyService;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.PagedResponse;
import vn.edu.usth.hanoilens.shared.Principals;

/**
 * Authenticated private recap management endpoints (docs/API.md &amp; openapi.yaml, Task T39).
 */
@RestController
@RequestMapping("/v1/recaps")
public class RecapController {

    private final RecapService recaps;
    private final IdempotencyService idempotency;

    public RecapController(RecapService recaps, IdempotencyService idempotency) {
        this.recaps = recaps;
        this.idempotency = idempotency;
    }

    @GetMapping
    public PagedResponse<RecapView> listRecaps(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        UUID userId = Principals.userId(jwt);
        return recaps.listRecaps(userId, type, status, cursor, limit);
    }

    @GetMapping("/{recapId}")
    public ApiResponse<RecapView> getRecap(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String recapId) {
        UUID userId = Principals.userId(jwt);
        return ApiResponse.of(recaps.getRecap(userId, Ids.parseOrNotFound(recapId)));
    }

    @PatchMapping("/{recapId}")
    public ApiResponse<RecapView> updateRecap(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String recapId,
            @Valid @RequestBody UpdateRecapRequest body) {
        UUID userId = Principals.userId(jwt);
        return ApiResponse.of(recaps.updateRecap(userId, Ids.parseOrNotFound(recapId), body));
    }

    @PostMapping("/{recapId}/regenerate")
    public ResponseEntity<JsonNode> regenerateRecap(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String recapId,
            @RequestHeader(value = IdempotencyService.HEADER, required = false) String idempotencyKey) {
        UUID userId = Principals.userId(jwt);
        UUID id = Ids.parseOrNotFound(recapId);
        return idempotency.execute(
                userId,
                idempotencyKey,
                "POST",
                "/v1/recaps/" + id + "/regenerate",
                null,
                () -> new IdempotencyService.Result(202, ApiResponse.of(recaps.regenerateRecap(userId, id)))
        ).toResponseEntity();
    }
}
