package vn.edu.usth.hanoilens.modules.visit.controller;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.visit.dto.VisitDtos.DestinationStampsView;
import vn.edu.usth.hanoilens.modules.visit.service.VisitService;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.Principals;

/** The caller's own stamp collection. The user comes from the token, never from the URL, so there is no id to tamper with. */
@RestController
@RequestMapping("/v1/me")
class MeStampsController {

    private final VisitService visits;

    MeStampsController(VisitService visits) {
        this.visits = visits;
    }

    @GetMapping("/stamps")
    ApiResponse<List<DestinationStampsView>> stamps(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.of(visits.stampCollection(Principals.userId(jwt)));
    }
}
