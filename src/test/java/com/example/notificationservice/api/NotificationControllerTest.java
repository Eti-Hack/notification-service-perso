package com.example.notificationservice.api;

import com.example.notificationservice.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationControllerTest {

    @Mock
    NotificationRepository repository;

    @InjectMocks
    NotificationController controller;

    @Test
    void le_proprietaire_voit_ses_notifications() {
        when(repository.findByUserIdOrderByCreatedAtDesc("user-42")).thenReturn(List.of());
        var result = controller.getByUser("user-42", "user-42", "ROLE_USER");
        assertThat(result).isNotNull();
    }

    @Test
    void un_admin_voit_les_notifications_d_un_autre() {
        when(repository.findByUserIdOrderByCreatedAtDesc("user-42")).thenReturn(List.of());
        var result = controller.getByUser("user-42", "admin-1", "ROLE_ADMIN");
        assertThat(result).isNotNull();
    }

    @Test
    void un_autre_utilisateur_recoit_403() {
        assertThatThrownBy(() -> controller.getByUser("user-42", "user-99", "ROLE_USER"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void sans_identite_recoit_403() {
        assertThatThrownBy(() -> controller.getByUser("user-42", null, null))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }
}