package com.example.briefdrop.controller;

import com.example.briefdrop.entity.Notification;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.NotificationRepository;
import com.example.briefdrop.repository.UserRepository;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.List;

/**
 * Adds the global notification menu data for signed-in users.
 * Anonymous visitors (landing, login, portal) get empty data without touching the database.
 */
@ControllerAdvice
public class NotificationModelAdvice {

    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;

    public NotificationModelAdvice(UserRepository userRepository,
                                   NotificationRepository notificationRepository) {
        this.userRepository = userRepository;
        this.notificationRepository = notificationRepository;
    }

    @ModelAttribute
    public void addNotificationMenu(Model model, Authentication authentication) {
        long unreadCount = 0;
        List<Notification> recent = List.of();

        if (isSignedIn(authentication)) {
            User user = userRepository.findByEmail(authentication.getName()).orElse(null);
            if (user != null) {
                unreadCount = notificationRepository.countByUserIdAndReadFalse(user.getId());
                recent = notificationRepository.findTop15ByUserIdOrderByCreatedAtDesc(user.getId());
            }
        }

        model.addAttribute("unreadNotificationCount", unreadCount);
        model.addAttribute("recentNotifications", recent);
    }

    private boolean isSignedIn(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }
}
