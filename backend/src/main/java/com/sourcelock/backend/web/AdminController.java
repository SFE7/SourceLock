package com.sourcelock.backend.web;

import com.sourcelock.backend.domain.AppUser;
import com.sourcelock.backend.domain.Group;
import com.sourcelock.backend.repository.UserRepository;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin")
public class AdminController {

    private final UserRepository userRepository;

    public AdminController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping("/users")
    public List<UserSummary> listUsers() {
        return userRepository.findAll().stream()
                .map(this::toSummary)
                .toList();
    }

    private UserSummary toSummary(AppUser user) {
        List<String> groups = user.getGroups().stream()
                .map(Group::getName)
                .sorted()
                .toList();
        return new UserSummary(user.getId(), user.getUsername(), user.getRole().name(), user.isEnabled(), groups);
    }

    public record UserSummary(Long id, String username, String role, boolean enabled, List<String> groups) {
    }
}
