package vn.edu.usth.hanoilens.modules.destination.controller;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.destination.dto.DestinationDtos.DestinationDetail;
import vn.edu.usth.hanoilens.modules.destination.service.DestinationAdminService;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.Ids;
import vn.edu.usth.hanoilens.shared.Principals;

/**
 * ADMIN-only destination content management (SecurityConfig: {@code /v1/admin/**} needs ROLE_ADMIN, so a USER
 * gets 403 before reaching this class; the audit record is written in the service). The body is read as a tree
 * so "field absent" and "field set to null" stay distinguishable on PATCH.
 */
@RestController
@RequestMapping("/v1/admin/destinations")
class AdminDestinationController {

    private final DestinationAdminService admin;

    AdminDestinationController(DestinationAdminService admin) {
        this.admin = admin;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<DestinationDetail> create(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) {
        return ApiResponse.of(admin.create(Principals.userId(jwt), body));
    }

    @PatchMapping("/{id}")
    ApiResponse<DestinationDetail> update(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
            @RequestBody JsonNode body) {
        return ApiResponse.of(admin.update(Principals.userId(jwt), Ids.parseOrNotFound(id), body));
    }

    @PostMapping("/{id}/publish")
    ApiResponse<DestinationDetail> publish(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ApiResponse.of(admin.publish(Principals.userId(jwt), Ids.parseOrNotFound(id)));
    }

    @PostMapping("/{id}/unpublish")
    ApiResponse<DestinationDetail> unpublish(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ApiResponse.of(admin.unpublish(Principals.userId(jwt), Ids.parseOrNotFound(id)));
    }
}
