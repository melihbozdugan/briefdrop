package com.example.briefdrop.config;

import com.example.briefdrop.entity.Subscription;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.PlanRepository;
import com.example.briefdrop.repository.SubscriptionRepository;
import com.example.briefdrop.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Seeds a local demo admin account.
 *
 * <p>Only active on the {@code local} profile and only when explicitly enabled:
 * {@code briefdrop.demo.seed-enabled=${DEMO_SEED_ENABLED:false}}. Production
 * deployments therefore never create a well-known admin/admin123 account unless
 * the operator opts in.</p>
 */
@Component
@Profile("local")
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final PlanRepository planRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final boolean seedEnabled;

    public DataInitializer(UserRepository userRepository, PasswordEncoder passwordEncoder,
                           PlanRepository planRepository, SubscriptionRepository subscriptionRepository,
                           @Value("${briefdrop.demo.seed-enabled:false}") boolean seedEnabled) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.planRepository = planRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.seedEnabled = seedEnabled;
    }

    @Override
    public void run(String... args) {
        if (!seedEnabled) {
            log.info("Demo admin seeding is disabled (set DEMO_SEED_ENABLED=true to enable locally).");
            return;
        }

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

            log.info("Demo admin created because DEMO_SEED_ENABLED=true.");
        }
    }
}
