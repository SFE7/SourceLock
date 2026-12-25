package com.sourcelock.backend.web;

import com.sourcelock.backend.client.AiServiceClient;
import com.sourcelock.backend.client.AiServiceClient.AskResult;
import com.sourcelock.backend.client.AiServiceClient.SourceItem;
import com.sourcelock.backend.domain.AppUser;
import com.sourcelock.backend.domain.Conversation;
import com.sourcelock.backend.domain.ConversationMessage;
import com.sourcelock.backend.repository.ConversationRepository;
import com.sourcelock.backend.repository.MessageRepository;
import com.sourcelock.backend.repository.UserRepository;
import com.sourcelock.backend.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class AskController {

    private static final int MAX_TITLE_LENGTH = 200;

    private final AiServiceClient aiServiceClient;
    private final UserRepository userRepository;
    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;

    public AskController(
            AiServiceClient aiServiceClient,
            UserRepository userRepository,
            ConversationRepository conversationRepository,
            MessageRepository messageRepository) {
        this.aiServiceClient = aiServiceClient;
        this.userRepository = userRepository;
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
    }

    @PostMapping("/ask")
    @Transactional
    public AskResponse ask(@Valid @RequestBody AskRequest request, Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser authUser)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }

        Conversation conversation;
        if (request.conversationId() != null) {
            conversation = conversationRepository.findByIdAndUserUsername(request.conversationId(), authUser.username())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Conversation not found"));
        } else {
            AppUser user = userRepository.findByUsername(authUser.username())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
            conversation = conversationRepository.save(new Conversation(user, toTitle(request.question())));
        }

        String mode = normalizeMode(request.mode());
        List<String> groups = authUser.groups();
        AskResult result = aiServiceClient.ask(request.question(), groups, mode);
        String answer = (result != null && result.answer() != null) ? result.answer() : "";
        List<SourceItem> sources = (result != null && result.sources() != null) ? result.sources() : List.of();

        ConversationMessage message = new ConversationMessage(conversation, request.question(), answer);
        for (SourceItem source : sources) {
            message.addSource(source.document(), source.location());
        }
        message = messageRepository.save(message);

        return new AskResponse(conversation.getId(), message.getId(), answer, sources);
    }

    private String normalizeMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return "hybrid";
        }
        String normalized = mode.trim().toLowerCase(java.util.Locale.ROOT);
        if (!normalized.equals("semantic") && !normalized.equals("hybrid")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mode must be 'semantic' or 'hybrid'");
        }
        return normalized;
    }

    private String toTitle(String question) {
        String trimmed = question.trim();
        return trimmed.length() <= MAX_TITLE_LENGTH ? trimmed : trimmed.substring(0, MAX_TITLE_LENGTH);
    }

    public record AskRequest(@NotBlank String question, Long conversationId, String mode) {
    }

    public record AskResponse(Long conversationId, Long messageId, String answer, List<SourceItem> sources) {
    }
}
