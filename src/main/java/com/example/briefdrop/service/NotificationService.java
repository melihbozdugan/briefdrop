package com.example.briefdrop.service;

import com.example.briefdrop.entity.Notification;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Creates in-app notifications for the agency owner and manages their read state.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;

    public NotificationService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    public Notification notify(User user, Project project, String type, String title, String message, String linkUrl) {
        if (user == null) {
            return null;
        }

        Notification notification = new Notification();
        notification.setUser(user);
        notification.setProject(project);
        notification.setType(type);
        notification.setTitle(title);
        notification.setMessage(message);
        notification.setLinkUrl(linkUrl);
        notification.setRead(false);

        Notification saved = notificationRepository.save(notification);
        log.info("Notification created for user {} ({}): {}", user.getId(), type, title);
        return saved;
    }

    @Transactional
    public Optional<Notification> markRead(Long notificationId, Long userId) {
        Optional<Notification> found = notificationRepository.findByIdAndUserId(notificationId, userId);
        found.ifPresent(notification -> {
            if (!notification.isRead()) {
                notification.setRead(true);
                notificationRepository.save(notification);
            }
        });
        return found;
    }

    @Transactional
    public void markAllRead(Long userId) {
        List<Notification> unread = notificationRepository.findByUserIdAndReadFalse(userId);
        if (unread.isEmpty()) {
            return;
        }
        for (Notification notification : unread) {
            notification.setRead(true);
        }
        notificationRepository.saveAll(unread);
    }
}
