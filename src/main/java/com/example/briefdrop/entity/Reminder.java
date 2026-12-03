package com.example.briefdrop.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "reminders")
public class Reminder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(name = "interval_hours", nullable = false)
    private int intervalHours = 24;

    @Column(name = "last_sent_at")
    private Instant lastSentAt;

    @Column(name = "next_send_at")
    private Instant nextSendAt;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
        if (this.nextSendAt == null) {
            this.nextSendAt = Instant.now().plusSeconds(intervalHours * 3600L);
        }
    }

    public Reminder() {}

    public Long getId() { return id; }
    public Project getProject() { return project; }
    public void setProject(Project project) { this.project = project; }
    public int getIntervalHours() { return intervalHours; }
    public void setIntervalHours(int intervalHours) { this.intervalHours = intervalHours; }
    public Instant getLastSentAt() { return lastSentAt; }
    public void setLastSentAt(Instant lastSentAt) { this.lastSentAt = lastSentAt; }
    public Instant getNextSendAt() { return nextSendAt; }
    public void setNextSendAt(Instant nextSendAt) { this.nextSendAt = nextSendAt; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
}
