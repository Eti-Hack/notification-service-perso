package com.example.notificationservice.api;

import com.example.notificationservice.domain.Notification;
import com.example.notificationservice.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationRepository repository;

    @GetMapping("/{userId}")
    public List<Notification> getByUser(
            @PathVariable String userId,
            @RequestHeader(value = "X-User-Id", required = false) String authUserId,
            @RequestHeader(value = "X-User-Role", required = false) String role) {

        boolean isAdmin = "ROLE_ADMIN".equals(role);
        boolean isOwner = authUserId != null && authUserId.equals(userId);

        // Autorisation fine (défense en profondeur) : seul le propriétaire ou un ADMIN
        // peut consulter les notifications d'un utilisateur. L'identité vient de la gateway
        // (en-tête X-User-Id dérivé du JWT validé), jamais du client.
        if (!isAdmin && !isOwner) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Vous ne pouvez consulter que vos propres notifications.");
        }

        return repository.findByUserIdOrderByCreatedAtDesc(userId);
    }
}