package com.example.briefdrop.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "plans")
public class Plan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String name;

    @Column(name = "max_projects", nullable = false)
    private int maxProjects;

    @Column(name = "max_storage_mb", nullable = false)
    private long maxStorageMb;

    @Column(name = "price_usd", nullable = false)
    private BigDecimal priceUsd;

    @Column(name = "price_try", nullable = false)
    private BigDecimal priceTry;

    @Column(name = "has_reminders", nullable = false)
    private boolean hasReminders;

    @Column(name = "has_white_label", nullable = false)
    private boolean hasWhiteLabel;

    @Column(name = "has_custom_domain", nullable = false)
    private boolean hasCustomDomain;

    @Column(name = "is_lifetime", nullable = false)
    private boolean isLifetime;

    public Long getId() { return id; }
    public String getName() { return name; }
    public int getMaxProjects() { return maxProjects; }
    public long getMaxStorageMb() { return maxStorageMb; }
    public BigDecimal getPriceUsd() { return priceUsd; }
    public BigDecimal getPriceTry() { return priceTry; }
    public boolean isHasReminders() { return hasReminders; }
    public boolean isHasWhiteLabel() { return hasWhiteLabel; }
    public boolean isHasCustomDomain() { return hasCustomDomain; }
    public boolean isIsLifetime() { return isLifetime; }
}
