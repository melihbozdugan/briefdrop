package com.example.briefdrop.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Exposes feature flags to every Thymeleaf view so navigation and page sections
 * can be hidden without removing the underlying billing code.
 */
@ControllerAdvice
public class FeatureFlagModelAdvice {

    private final boolean pricingVisible;

    public FeatureFlagModelAdvice(
            @Value("${briefdrop.features.pricing-visible:false}") boolean pricingVisible) {
        this.pricingVisible = pricingVisible;
    }

    @ModelAttribute
    public void addFeatureFlags(Model model) {
        model.addAttribute("pricingVisible", pricingVisible);
    }
}
