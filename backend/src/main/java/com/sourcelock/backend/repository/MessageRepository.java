package com.sourcelock.backend.repository;

import com.sourcelock.backend.domain.ConversationMessage;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MessageRepository extends JpaRepository<ConversationMessage, Long> {
    Optional<ConversationMessage> findByIdAndConversationUserUsername(Long id, String username);
}
