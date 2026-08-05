package com.cvinsight.controllers;

import com.cvinsight.dtos.chat.*;
import com.cvinsight.entities.ChatConversation;
import com.cvinsight.entities.ChatMessage;
import com.cvinsight.entities.User;
import com.cvinsight.entities.enums.Role;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.ChatConversationRepository;
import com.cvinsight.respositories.ChatMessageRepository;
import com.cvinsight.respositories.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/chat")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class ChatController {

    private final ChatConversationRepository conversationRepository;
    private final ChatMessageRepository messageRepository;
    private final UserRepository userRepository;

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @GetMapping("/contacts")
    public ResponseEntity<List<ChatContactResponse>> contacts(Authentication authentication) {
        User me = currentUser(authentication);
        List<User> others;
        if (me.getRole() == Role.RECRUITER || me.getRole() == Role.ADMIN) {
            others = userRepository.findByRole(Role.CANDIDATE);
        } else {
            others = new ArrayList<>();
            others.addAll(userRepository.findByRole(Role.RECRUITER));
            others.addAll(userRepository.findByRole(Role.ADMIN));
        }
        return ResponseEntity.ok(others.stream()
                .filter(u -> !u.getEmail().equalsIgnoreCase(me.getEmail()))
                .filter(u -> !"Suspended".equalsIgnoreCase(u.getStatus()))
                .map(u -> ChatContactResponse.builder()
                        .email(u.getEmail())
                        .name(u.getUsername() == null || u.getUsername().isBlank() ? u.getEmail() : u.getUsername())
                        .role(u.getRole() == null ? Role.CANDIDATE.getLabel() : u.getRole().getLabel())
                        .build())
                .collect(Collectors.toList()));
    }

    @GetMapping("/conversations")
    public ResponseEntity<List<ConversationResponse>> conversations(Authentication authentication) {
        User me = currentUser(authentication);
        List<ChatConversation> list;
        if (me.getRole() == Role.CANDIDATE) {
            list = conversationRepository.findByCandidateEmailIgnoreCaseOrderByUpdatedAtDesc(me.getEmail());
        } else {
            list = conversationRepository.findByRecruiterEmailIgnoreCaseOrderByUpdatedAtDesc(me.getEmail());
        }
        return ResponseEntity.ok(list.stream().map(c -> toConversation(c, me.getEmail())).collect(Collectors.toList()));
    }

    @PostMapping("/conversations")
    public ResponseEntity<ConversationResponse> start(
            Authentication authentication,
            @RequestBody StartConversationRequest request
    ) {
        User me = currentUser(authentication);
        if (request.getOtherEmail() == null || request.getOtherEmail().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "otherEmail is required");
        }
        User other = userRepository.findByEmail(request.getOtherEmail().trim().toLowerCase(Locale.ROOT))
                .or(() -> userRepository.findByEmail(request.getOtherEmail().trim()))
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (other.getEmail().equalsIgnoreCase(me.getEmail())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot chat with yourself");
        }

        String recruiterEmail;
        String recruiterName;
        String candidateEmail;
        String candidateName;

        if (me.getRole() == Role.CANDIDATE) {
            if (other.getRole() != Role.RECRUITER && other.getRole() != Role.ADMIN) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Candidates can only chat with recruiters");
            }
            candidateEmail = me.getEmail();
            candidateName = displayName(me);
            recruiterEmail = other.getEmail();
            recruiterName = displayName(other);
        } else {
            if (other.getRole() != Role.CANDIDATE) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Recruiters can only chat with candidates");
            }
            recruiterEmail = me.getEmail();
            recruiterName = displayName(me);
            candidateEmail = other.getEmail();
            candidateName = displayName(other);
        }

        ChatConversation conversation = conversationRepository
                .findByRecruiterEmailIgnoreCaseAndCandidateEmailIgnoreCase(recruiterEmail, candidateEmail)
                .orElseGet(() -> conversationRepository.save(ChatConversation.builder()
                        .recruiterEmail(recruiterEmail)
                        .recruiterName(recruiterName)
                        .candidateEmail(candidateEmail)
                        .candidateName(candidateName)
                        .lastMessage("")
                        .createdAt(LocalDateTime.now())
                        .updatedAt(LocalDateTime.now())
                        .build()));

        return ResponseEntity.ok(toConversation(conversation, me.getEmail()));
    }

    @GetMapping("/conversations/{id}/messages")
    public ResponseEntity<List<MessageResponse>> messages(
            Authentication authentication,
            @PathVariable Long id
    ) {
        User me = currentUser(authentication);
        ChatConversation conversation = requireParticipant(id, me);
        return ResponseEntity.ok(
                messageRepository.findByConversationIdOrderByCreatedAtAsc(conversation.getId()).stream()
                        .map(m -> toMessage(m, me.getEmail()))
                        .collect(Collectors.toList())
        );
    }

    @PostMapping("/conversations/{id}/messages")
    public ResponseEntity<MessageResponse> send(
            Authentication authentication,
            @PathVariable Long id,
            @RequestBody SendMessageRequest request
    ) {
        User me = currentUser(authentication);
        ChatConversation conversation = requireParticipant(id, me);
        if (request.getBody() == null || request.getBody().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message body is required");
        }

        String body = request.getBody().trim();
        if (body.length() > 4000) {
            body = body.substring(0, 4000);
        }

        ChatMessage message = messageRepository.save(ChatMessage.builder()
                .conversationId(conversation.getId())
                .senderEmail(me.getEmail())
                .senderName(displayName(me))
                .senderRole(me.getRole() == null ? Role.CANDIDATE.getLabel() : me.getRole().getLabel())
                .body(body)
                .createdAt(LocalDateTime.now())
                .build());

        conversation.setLastMessage(body);
        conversation.setUpdatedAt(LocalDateTime.now());
        conversationRepository.save(conversation);

        return ResponseEntity.status(HttpStatus.CREATED).body(toMessage(message, me.getEmail()));
    }

    private ChatConversation requireParticipant(Long id, User me) {
        ChatConversation conversation = conversationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found"));
        boolean participant = conversation.getRecruiterEmail().equalsIgnoreCase(me.getEmail())
                || conversation.getCandidateEmail().equalsIgnoreCase(me.getEmail())
                || me.getRole() == Role.ADMIN;
        if (!participant) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not a participant in this conversation");
        }
        return conversation;
    }

    private ConversationResponse toConversation(ChatConversation c, String myEmail) {
        boolean iAmRecruiter = c.getRecruiterEmail().equalsIgnoreCase(myEmail);
        return ConversationResponse.builder()
                .id(c.getId())
                .recruiterEmail(c.getRecruiterEmail())
                .recruiterName(c.getRecruiterName())
                .candidateEmail(c.getCandidateEmail())
                .candidateName(c.getCandidateName())
                .otherEmail(iAmRecruiter ? c.getCandidateEmail() : c.getRecruiterEmail())
                .otherName(iAmRecruiter ? c.getCandidateName() : c.getRecruiterName())
                .lastMessage(c.getLastMessage() == null ? "" : c.getLastMessage())
                .updatedAt(c.getUpdatedAt() == null ? "" : c.getUpdatedAt().format(FMT))
                .build();
    }

    private MessageResponse toMessage(ChatMessage m, String myEmail) {
        return MessageResponse.builder()
                .id(m.getId())
                .conversationId(m.getConversationId())
                .senderEmail(m.getSenderEmail())
                .senderName(m.getSenderName())
                .senderRole(m.getSenderRole())
                .body(m.getBody())
                .createdAt(m.getCreatedAt() == null ? "" : m.getCreatedAt().format(FMT))
                .mine(m.getSenderEmail() != null && m.getSenderEmail().equalsIgnoreCase(myEmail))
                .build();
    }

    private String displayName(User user) {
        if (user.getUsername() != null && !user.getUsername().isBlank()) return user.getUsername();
        return user.getEmail();
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
