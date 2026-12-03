package com.example.briefdrop.controller;

import com.example.briefdrop.entity.Plan;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.PlanRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.LimitService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

@Controller
public class BillingController {

    private final PlanRepository planRepository;
    private final UserRepository userRepository;
    private final LimitService limitService;

    public BillingController(PlanRepository planRepository, UserRepository userRepository, LimitService limitService) {
        this.planRepository = planRepository;
        this.userRepository = userRepository;
        this.limitService = limitService;
    }

    @GetMapping("/app/billing")
    public String billing(@AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Plan currentPlan = limitService.getUserPlan(user);
        List<Plan> plans = planRepository.findAll();

        model.addAttribute("currentPlan", currentPlan);
        model.addAttribute("plans", plans);
        model.addAttribute("user", user);
        return "billing";
    }
}
