package com.example.briefdrop.dto;

import java.time.LocalDate;

/**
 * Read-only view model for one project row in the dashboard/projects lists.
 * Carries everything the template needs without touching lazy associations.
 */
public class ProjectProgress {

    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_NEEDS_REVISION = "needsRevision";
    public static final String STATUS_AWAITING_CLIENT = "awaitingClient";
    public static final String STATUS_DRAFT = "draft";

    private final Long id;
    private final String name;
    private final String clientName;
    private final String clientEmail;
    private final LocalDate dueDate;
    private final String statusKey;
    private final long completedItems;
    private final long totalItems;
    private final int percent;

    public ProjectProgress(Long id, String name, String clientName, String clientEmail,
                           LocalDate dueDate, String statusKey,
                           long completedItems, long totalItems, int percent) {
        this.id = id;
        this.name = name;
        this.clientName = clientName;
        this.clientEmail = clientEmail;
        this.dueDate = dueDate;
        this.statusKey = statusKey;
        this.completedItems = completedItems;
        this.totalItems = totalItems;
        this.percent = percent;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getClientName() { return clientName; }
    public String getClientEmail() { return clientEmail; }
    public LocalDate getDueDate() { return dueDate; }
    public String getStatusKey() { return statusKey; }
    public long getCompletedItems() { return completedItems; }
    public long getTotalItems() { return totalItems; }
    public int getPercent() { return percent; }
}
