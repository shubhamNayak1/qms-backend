package com.qms.module.notification.controller;

import com.qms.common.response.ApiResponse;
import com.qms.module.notification.entity.InAppNotification;
import com.qms.module.notification.service.InAppNotificationService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/inapp-notify")
@RequiredArgsConstructor
@Tag(name = "Notifications · In-App")
@SecurityRequirement(name = "bearerAuth")
public class InAppNotificationController {

    private final InAppNotificationService service;

    @GetMapping("/unread-count")
    public ResponseEntity<ApiResponse<Map<String, Long>>> unreadCount() {
        return ApiResponse.ok(Map.of("count", service.myUnreadCount()));
    }

    @GetMapping("/unread")
    public ResponseEntity<ApiResponse<List<InAppNotification>>> unread() {
        return ApiResponse.ok(service.myUnread());
    }

    @GetMapping
    public ResponseEntity<ApiResponse<Page<InAppNotification>>> all(Pageable pageable) {
        return ApiResponse.ok(service.myAll(pageable));
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<ApiResponse<InAppNotification>> markRead(@PathVariable Long id) {
        return ApiResponse.ok("Marked read", service.markRead(id));
    }

    @PostMapping("/read-all")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> markAllRead() {
        return ApiResponse.ok(Map.of("marked", service.markAllMineRead()));
    }
}
