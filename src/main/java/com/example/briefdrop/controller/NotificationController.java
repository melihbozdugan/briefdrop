package com.example.briefdrop.controller;

import com.example.briefdrop.entity.Notification;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.NotificationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

import java.net.URI;

@Controller
@RequestMapping("/app/notifications")
public class NotificationController {

    private static final String DASHBOARD = "/app/dashboard";

    private final NotificationService notificationService;
    private final UserRepository userRepository;

    public NotificationController(NotificationService notificationService, UserRepository userRepository) {
        this.notificationService = notificationService;
        this.userRepository = userRepository;
    }

    @PostMapping("/{id}/read")
    public String markRead(@PathVariable Long id,
                           @AuthenticationPrincipal UserDetails principal) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        String target = notificationService.markRead(id, user.getId())
                .map(Notification::getLinkUrl)
                .orElse(null);
        return "redirect:" + safeRelativePath(target, DASHBOARD);
    }

    @PostMapping("/read-all")
    public String markAllRead(@AuthenticationPrincipal UserDetails principal,
                              @RequestHeader(value = "Referer", required = false) String referer) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        notificationService.markAllRead(user.getId());
        return "redirect:" + safeRelativePath(pathOf(referer), DASHBOARD);
    }

    private String pathOf(String referer) {
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(referer.trim());
            return uri.getPath();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String safeRelativePath(String candidate, String fallback) {
        if (candidate == null) {
            return fallback;
        }
        String path = candidate.trim();
        if (!path.startsWith("/") || path.startsWith("//") || path.contains("\\")
                || path.contains("://") || path.contains("\r") || path.contains("\n")) {
            return fallback;
        }
        return path;
    }
}
