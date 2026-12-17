package vn.edu.usth.hanoilens.modules.ai.controller;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.usth.hanoilens.modules.ai.dto.AiDtos.QaAnswer;
import vn.edu.usth.hanoilens.modules.ai.dto.AiDtos.QaRequest;
import vn.edu.usth.hanoilens.modules.ai.service.QaService;
import vn.edu.usth.hanoilens.shared.ApiResponse;
import vn.edu.usth.hanoilens.shared.Principals;

@RestController
@RequestMapping("/v1/ai")
class AiController {

    private final QaService qa;

    AiController(QaService qa) {
        this.qa = qa;
    }

    @PostMapping("/qa")
    ApiResponse<QaAnswer> ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody QaRequest body) {
        return ApiResponse.of(qa.ask(Principals.userId(jwt), body));
    }
}
