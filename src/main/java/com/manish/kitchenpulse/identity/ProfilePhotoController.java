package com.manish.kitchenpulse.identity;

import com.manish.kitchenpulse.common.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users/me/photo")
@PreAuthorize("isAuthenticated()")
public class ProfilePhotoController {
    private final ProfilePhotoService service;

    ProfilePhotoController(ProfilePhotoService service) {
        this.service = service;
    }

    public record PhotoResponse(String dataUrl) {}
    public record PhotoRequest(@NotBlank @Size(max = 700000) String dataUrl) {}

    @GetMapping
    public ResponseEntity<PhotoResponse> get(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new PhotoResponse(service.get(actor.id())));
    }

    @PutMapping
    public ResponseEntity<PhotoResponse> save(@AuthenticationPrincipal AuthenticatedUser actor,
                                              @Valid @RequestBody PhotoRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new PhotoResponse(service.save(actor.id(), request.dataUrl())));
    }

    @DeleteMapping
    public ResponseEntity<Void> remove(@AuthenticationPrincipal AuthenticatedUser actor) {
        service.remove(actor.id());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
