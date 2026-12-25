package com.sourcelock.backend.config;

import com.sourcelock.backend.domain.AppUser;
import com.sourcelock.backend.domain.Group;
import com.sourcelock.backend.domain.Role;
import com.sourcelock.backend.repository.GroupRepository;
import com.sourcelock.backend.repository.UserRepository;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true", matchIfMissing = true)
public class DataSeeder implements ApplicationRunner {

    private final UserRepository userRepository;
    private final GroupRepository groupRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminPassword;
    private final String financePassword;
    private final String employeePassword;

    public DataSeeder(
            UserRepository userRepository,
            GroupRepository groupRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.seed.admin-password:}") String adminPassword,
            @Value("${app.seed.finance-password:}") String financePassword,
            @Value("${app.seed.employee-password:}") String employeePassword) {
        this.userRepository = userRepository;
        this.groupRepository = groupRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminPassword = adminPassword;
        this.financePassword = financePassword;
        this.employeePassword = employeePassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Group finance = getOrCreateGroup("finance");
        Group employee = getOrCreateGroup("employee");

        seedUser("admin", adminPassword, "ADMIN_PASSWORD", Role.ADMIN, Set.of(finance, employee));
        seedUser("finance", financePassword, "FINANCE_PASSWORD", Role.USER, Set.of(finance));
        seedUser("employee", employeePassword, "EMPLOYEE_PASSWORD", Role.USER, Set.of(employee));
    }

    private Group getOrCreateGroup(String name) {
        return groupRepository.findByName(name)
                .orElseGet(() -> groupRepository.save(new Group(name)));
    }

    private void seedUser(String username, String rawPassword, String envVarName, Role role, Set<Group> groups) {
        if (userRepository.existsByUsername(username)) {
            return;
        }
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalStateException(
                    "Missing required environment variable " + envVarName + " to seed user '" + username + "'");
        }
        String hash = passwordEncoder.encode(rawPassword);
        userRepository.save(new AppUser(username, hash, role, groups));
    }
}
