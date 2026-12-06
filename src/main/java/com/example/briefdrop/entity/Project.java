package com.example.briefdrop.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "projects")
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "template_id", nullable = false)
    private Template template;

    @Column(nullable = false, length = 300)
    private String name;

    @Column(name = "client_name", length = 150)
    private String clientName;

    @Column(name = "client_email", length = 255)
    private String clientEmail;

    @Column(name = "client_note", columnDefinition = "TEXT")
    private String clientNote;

    @Column(name = "magic_token", nullable = false, unique = true, length = 64)
    private String magicToken;

    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    @Column(name = "auto_chase_email", nullable = false)
    private boolean autoChaseEmail = true;

    @Column(name = "ai_enabled", nullable = false)
    private boolean aiEnabled = true;

    @Column(name = "ai_brief_summary", columnDefinition = "TEXT")
    private String aiBriefSummary;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
        if (this.magicToken == null) {
            this.magicToken = java.util.UUID.randomUUID().toString().replace("-", "");
        }
    }

    @PreUpdate
    protected void onUpdate() { this.updatedAt = Instant.now(); }

    public Project() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public Template getTemplate() { return template; }
    public void setTemplate(Template template) { this.template = template; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getClientName() { return clientName; }
    public void setClientName(String clientName) { this.clientName = clientName; }
    public String getClientEmail() { return clientEmail; }
    public void setClientEmail(String clientEmail) { this.clientEmail = clientEmail; }
    public String getClientNote() { return clientNote; }
    public void setClientNote(String clientNote) { this.clientNote = clientNote; }
    public String getMagicToken() { return magicToken; }
    public void setMagicToken(String magicToken) { this.magicToken = magicToken; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public boolean isAutoChaseEmail() { return autoChaseEmail; }
    public void setAutoChaseEmail(boolean autoChaseEmail) { this.autoChaseEmail = autoChaseEmail; }
    public boolean isAiEnabled() { return aiEnabled; }
    public void setAiEnabled(boolean aiEnabled) { this.aiEnabled = aiEnabled; }
    public String getAiBriefSummary() { return aiBriefSummary; }
    public void setAiBriefSummary(String aiBriefSummary) { this.aiBriefSummary = aiBriefSummary; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
