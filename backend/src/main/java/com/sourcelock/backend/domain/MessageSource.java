package com.sourcelock.backend.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "message_sources")
public class MessageSource {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "message_id", nullable = false)
    private ConversationMessage message;

    @Column(nullable = false, length = 255)
    private String document;

    @Column(nullable = false, length = 128)
    private String location;

    protected MessageSource() {
    }

    public MessageSource(ConversationMessage message, String document, String location) {
        this.message = message;
        this.document = document;
        this.location = location;
    }

    public Long getId() {
        return id;
    }

    public String getDocument() {
        return document;
    }

    public String getLocation() {
        return location;
    }
}
