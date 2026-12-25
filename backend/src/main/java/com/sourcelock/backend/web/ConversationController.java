package com.sourcelock.backend.web;

import com.sourcelock.backend.domain.Conversation;
import com.sourcelock.backend.domain.ConversationMessage;
import com.sourcelock.backend.domain.FeedbackRating;
import com.sourcelock.backend.domain.MessageSource;
import com.sourcelock.backend.repository.ConversationRepository;
import com.sourcelock.backend.repository.MessageRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ConversationController {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;

    public ConversationController(
            ConversationRepository conversationRepository,
            MessageRepository messageRepository) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
    }

    @GetMapping("/conversations")
    @Transactional(readOnly = true)
    public List<ConversationSummary> listConversations(Authentication authentication) {
        return conversationRepository.findByUserUsernameOrderByCreatedAtDescIdDesc(authentication.getName())
                .stream()
                .map(c -> new ConversationSummary(c.getId(), c.getTitle(), c.getCreatedAt(), c.getMessages().size()))
                .toList();
    }

    @GetMapping("/conversations/{id}")
    @Transactional(readOnly = true)
    public ConversationDetail getConversation(@PathVariable Long id, Authentication authentication) {
        Conversation conversation = conversationRepository.findByIdAndUserUsername(id, authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Conversation not found"));

        List<MessageDetail> messages = conversation.getMessages().stream()
                .map(this::toMessageDetail)
                .toList();

        return new ConversationDetail(conversation.getId(), conversation.getTitle(), conversation.getCreatedAt(), messages);
    }

    @PostMapping("/messages/{messageId}/feedback")
    @Transactional
    public FeedbackResponse rateMessage(
            @PathVariable Long messageId,
            @Valid @RequestBody FeedbackRequest request,
            Authentication authentication) {
        ConversationMessage message = messageRepository
                .findByIdAndConversationUserUsername(messageId, authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Message not found"));

        message.applyFeedback(request.rating(), request.comment());
        message = messageRepository.save(message);

        return new FeedbackResponse(
                message.getId(),
                message.getRating(),
                message.getFeedbackComment(),
                message.getRatedAt());
    }

    private MessageDetail toMessageDetail(ConversationMessage m) {
        List<SourceDetail> sources = m.getSources().stream()
                .map(this::toSourceDetail)
                .toList();
        return new MessageDetail(
                m.getId(),
                m.getQuestion(),
                m.getAnswer(),
                sources,
                m.getRating(),
                m.getFeedbackComment(),
                m.getRatedAt(),
                m.getCreatedAt());
    }

    private SourceDetail toSourceDetail(MessageSource s) {
        return new SourceDetail(s.getDocument(), s.getLocation());
    }

    public record ConversationSummary(Long id, String title, Instant createdAt, int messageCount) {
    }

    public record ConversationDetail(Long id, String title, Instant createdAt, List<MessageDetail> messages) {
    }

    public record MessageDetail(
            Long id,
            String question,
            String answer,
            List<SourceDetail> sources,
            FeedbackRating rating,
            String feedbackComment,
            Instant ratedAt,
            Instant createdAt) {
    }

    public record SourceDetail(String document, String location) {
    }

    public record FeedbackRequest(@NotNull FeedbackRating rating, String comment) {
    }

    public record FeedbackResponse(Long messageId, FeedbackRating rating, String comment, Instant ratedAt) {
    }
}
