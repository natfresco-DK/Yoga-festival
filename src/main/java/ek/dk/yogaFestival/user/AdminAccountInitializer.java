package ek.dk.yogaFestival.user;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

@Component
public class AdminAccountInitializer implements ApplicationRunner {

    private final AdminAccountProperties properties;
    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminAccountInitializer(
            AdminAccountProperties properties,
            AppUserRepository userRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Set<String> configuredUsernames = new HashSet<>();
        for (AdminAccountProperties.Account account : properties.getAccounts()) {
            if (account.getUsername() == null || account.getUsername().isBlank()
                    || account.getPassword() == null || account.getPassword().isBlank()) {
                throw new IllegalStateException("Configured administrator usernames and passwords must not be blank.");
            }

            String username = account.getUsername().trim();
            if (!configuredUsernames.add(username.toLowerCase(Locale.ROOT))) {
                throw new IllegalStateException("Administrator usernames must be unique.");
            }

            AppUser user = userRepository.findByUsername(username).orElse(null);
            if (user == null) {
                user = new AppUser(username, passwordEncoder.encode(account.getPassword()), "ADMIN");
            } else if (!passwordEncoder.matches(account.getPassword(), user.getPassword())) {
                user.setPassword(passwordEncoder.encode(account.getPassword()));
            }
            if (!"ADMIN".equals(user.getRole())) {
                user.setRole("ADMIN");
            }
            userRepository.save(user);
        }
    }
}
