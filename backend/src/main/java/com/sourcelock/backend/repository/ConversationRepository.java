package com.sourcelock.backend.repository;

import com.sourcelock.backend.domain.Conversation;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    List<Conversation> findByUserUsernameOrderByCreatedAtDescIdDesc(String username);

    Optional<Conversation> findByIdAndUserUsername(Long id, String username);
}
