package com.manish.kitchenpulse.assistant;

import com.manish.kitchenpulse.common.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/assistant")
@PreAuthorize("isAuthenticated()")
public class AssistantController {
    private final AssistantIntentRouter router;
    private final AssistantService service;
    AssistantController(AssistantIntentRouter router,AssistantService service){this.router=router;this.service=service;}
    @GetMapping("/capabilities")
    public Map<String,Object> capabilities(){return Map.of("readOnly",true,"geminiIntentEnabled",router.enabled(),"deliveredTrackingAvailable",false);}
    @PostMapping("/ask")
    public AssistantAnswer ask(@Valid @RequestBody AssistantQuestion question,@AuthenticationPrincipal AuthenticatedUser user){
        return service.answer(question,router.route(question.question(),user.id(),question.previousQuestion()),user);
    }
}
