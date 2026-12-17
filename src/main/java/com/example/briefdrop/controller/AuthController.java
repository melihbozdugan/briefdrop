package com.example.briefdrop.controller;

import com.example.briefdrop.config.CsrfSessionHelper;
import com.example.briefdrop.config.SmartLocaleResolver;
import com.example.briefdrop.entity.Subscription;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.PlanRepository;
import com.example.briefdrop.repository.SubscriptionRepository;
import com.example.briefdrop.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Locale;

@Controller
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SubscriptionRepository subscriptionRepository;
    private final PlanRepository planRepository;
    private final MessageSource messageSource;

    public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder,
                          SubscriptionRepository subscriptionRepository, PlanRepository planRepository,
                          MessageSource messageSource) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.subscriptionRepository = subscriptionRepository;
        this.planRepository = planRepository;
        this.messageSource = messageSource;
    }

    @GetMapping("/login")
    public String loginPage(HttpServletRequest request) {
        CsrfSessionHelper.ensureSessionAndCsrf(request);
        return "login";
    }

    @GetMapping("/register")
    public String registerPage(Model model, HttpServletRequest request) {
        CsrfSessionHelper.ensureSessionAndCsrf(request);
        model.addAttribute("form", new RegisterForm());
        return "register";
    }

    @PostMapping("/register")
    public String register(@Valid @ModelAttribute("form") RegisterForm form,
                           BindingResult result,
                           RedirectAttributes redirect) {
        if (form.email != null) {
            // E-mail addresses are case-insensitive: normalise before lookup and save.
            form.email = form.email.trim().toLowerCase(Locale.ROOT);
        }
        if (userRepository.existsByEmail(form.email)) {
            result.rejectValue("email", "duplicate",
                    messageSource.getMessage("auth.emailTaken", null, LocaleContextHolder.getLocale()));
        }

        if (result.hasErrors()) {
            return "register";
        }

        User user = new User(
            form.email,
            passwordEncoder.encode(form.password),
            form.fullName
        );
        user.setPhone(form.phone);
        user.setCompany(form.company);
        String preferredLanguage = SmartLocaleResolver.normalizeLanguage(
            LocaleContextHolder.getLocale().getLanguage());
        user.setPreferredLanguage(preferredLanguage != null ? preferredLanguage : "en");
        userRepository.save(user);

        planRepository.findByName("FREE").ifPresent(plan -> {
            Subscription sub = new Subscription();
            sub.setUser(user);
            sub.setPlan(plan);
            subscriptionRepository.save(sub);
        });

        redirect.addFlashAttribute("success",
                messageSource.getMessage("auth.created", null, LocaleContextHolder.getLocale()));
        return "redirect:/login";
    }

    public static class RegisterForm {
        @NotBlank private String fullName;
        @NotBlank @Email private String email;
        @NotBlank @Size(min = 8, message = "Password must be at least 8 characters") private String password;
        private String phone;
        private String company;

        public String getFullName() { return fullName; }
        public void setFullName(String fullName) { this.fullName = fullName; }
        public String getEmail() { return email; }
        public void setEmail(String email) {
            this.email = email == null ? null : email.trim().toLowerCase(Locale.ROOT);
        }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public String getPhone() { return phone; }
        public void setPhone(String phone) { this.phone = phone; }
        public String getCompany() { return company; }
        public void setCompany(String company) { this.company = company; }
    }
}
