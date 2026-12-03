package com.example.briefdrop.config;

import com.example.briefdrop.entity.Subscription;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.PlanRepository;
import com.example.briefdrop.repository.SubscriptionRepository;
import com.example.briefdrop.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final PlanRepository planRepository;
    private final SubscriptionRepository subscriptionRepository;

    public DataInitializer(UserRepository userRepository, PasswordEncoder passwordEncoder,
                           PlanRepository planRepository, SubscriptionRepository subscriptionRepository) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.planRepository = planRepository;
        this.subscriptionRepository = subscriptionRepository;
    }

    @Override
    public void run(String... args) {
        if (!userRepository.existsByEmail("admin@briefdrop.co")) {
            User admin = new User(
                "admin@briefdrop.co",
                passwordEncoder.encode("admin123"),
                "Demo Admin"
            );
            userRepository.save(admin);

            planRepository.findByName("PRO").ifPresent(plan -> {
                Subscription sub = new Subscription();
                sub.setUser(admin);
                sub.setPlan(plan);
                subscriptionRepository.save(sub);
            });

            log.info("Default admin created: admin@briefdrop.co / admin123");
        }
    }
}
