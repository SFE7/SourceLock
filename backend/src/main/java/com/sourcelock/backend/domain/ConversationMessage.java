package com.sourcelock.backend.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Entity
@Table(name = "messages")
public class ConversationMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private Conversation conversation;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String question;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String answer;

    @Enumerated(EnumType.STRING)
    @Column(length = 8)
    private FeedbackRating rating;

    @Column(name = "feedback_comment", columnDefinition = "TEXT")
    private String feedbackComment;

    @Column(name = "rated_at")
    private Instant ratedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @OneToMany(mappedBy = "message", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<MessageSource> sources = new ArrayList<>();

    protected ConversationMessage() {
    }

    public ConversationMessage(Conversation conversation, String question, String answer) {
        this.conversation = conversation;
        this.question = question;
        this.answer = answer;
    }

    public void addSource(String document, String location) {
        this.sources.add(new MessageSource(this, document, location));
    }

    public void applyFeedback(FeedbackRating rating, String comment) {
        this.rating = rating;
        this.feedbackComment = (comment == null || comment.isBlank()) ? null : comment.trim();
        this.ratedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Conversation getConversation() {
        return conversation;
    }

    public String getQuestion() {
        return question;
    }

    public String getAnswer() {
        return answer;
    }

    public FeedbackRating getRating() {
        return rating;
    }

    public String getFeedbackComment() {
        return feedbackComment;
    }

    public Instant getRatedAt() {
        return ratedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<MessageSource> getSources() {
        return Collections.unmodifiableList(sources);
    }
}
