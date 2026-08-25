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
        List<User> others = new ArrayList<>();
        if (me.getRole() == Role.CANDIDATE) {
            others.addAll(userRepository.findByRole(Role.RECRUITER));
            others.addAll(userRepository.findByRole(Role.ADMIN));
        } else if (me.getRole() == Role.RECRUITER) {
            others.addAll(userRepository.findByRole(Role.CANDIDATE));
            others.addAll(userRepository.findByRole(Role.ADMIN));
        } else {
            // Admin can message candidates and recruiters
            others.addAll(userRepository.findByRole(Role.CANDIDATE));
            others.addAll(userRepository.findByRole(Role.RECRUITER));
        }
        return ResponseEntity.ok(others.stream()
                .filter(u -> !u.getEmail().equalsIgnoreCase(me.getEmail()))
                .filter(u -> !"Suspended".equalsIgnoreCase(u.getStatus()))
                .filter(u -> !isCaptureAccount(u.getEmail()))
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
        // Include threads where the user sits in either participant slot
        // (needed for recruiter ↔ admin chats).
        List<ChatConversation> list = new ArrayList<>();
        list.addAll(conversationRepository.findByRecruiterEmailIgnoreCaseOrderByUpdatedAtDesc(me.getEmail()));
        list.addAll(conversationRepository.findByCandidateEmailIgnoreCaseOrderByUpdatedAtDesc(me.getEmail()));
        list = list.stream()
                .collect(Collectors.toMap(ChatConversation::getId, c -> c, (a, b) -> a))
                .values()
                .stream()
                .sorted((a, b) -> {
                    LocalDateTime left = a.getUpdatedAt() == null ? LocalDateTime.MIN : a.getUpdatedAt();
                    LocalDateTime right = b.getUpdatedAt() == null ? LocalDateTime.MIN : b.getUpdatedAt();
                    return right.compareTo(left);
                })
                .toList();
        return ResponseEntity.ok(list.stream()
                .filter(c -> !isCaptureAccount(c.getRecruiterEmail()) && !isCaptureAccount(c.getCandidateEmail()))
                // Hide threads where nobody has written a message yet.
                .filter(c -> c.getLastMessage() != null && !c.getLastMessage().isBlank())
                .map(c -> toConversation(c, me.getEmail()))
                .collect(Collectors.toList()));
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

        if (isCaptureAccount(other.getEmail())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot chat with this account");
        }

        if (other.getEmail().equalsIgnoreCase(me.getEmail())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot chat with yourself");
        }

        if (!canChat(me.getRole(), other.getRole())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot chat with this user");
        }

        ParticipantPair pair = pairParticipants(me, other);

        ChatConversation conversation = conversationRepository
                .findByRecruiterEmailIgnoreCaseAndCandidateEmailIgnoreCase(pair.staffEmail(), pair.otherEmail())
                .orElseGet(() -> conversationRepository.save(ChatConversation.builder()
                        .recruiterEmail(pair.staffEmail())
                        .recruiterName(pair.staffName())
                        .candidateEmail(pair.otherEmail())
                        .candidateName(pair.otherName())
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
        markConversationRead(conversation, me.getEmail());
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
        // Recipient should see an unread badge until they open the thread.
        if (conversation.getRecruiterEmail().equalsIgnoreCase(me.getEmail())) {
            conversation.setCandidateUnreadCount(conversation.getCandidateUnreadCount() + 1);
        } else if (conversation.getCandidateEmail().equalsIgnoreCase(me.getEmail())) {
            conversation.setRecruiterUnreadCount(conversation.getRecruiterUnreadCount() + 1);
        } else if (me.getRole() == Role.ADMIN) {
            // Admin messaging from outside the pair: notify the candidate side by default.
            conversation.setCandidateUnreadCount(conversation.getCandidateUnreadCount() + 1);
        }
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
                .unreadCount(unreadFor(c, myEmail))
                .build();
    }

    private int unreadFor(ChatConversation c, String myEmail) {
        if (c.getRecruiterEmail() != null && c.getRecruiterEmail().equalsIgnoreCase(myEmail)) {
            return Math.max(0, c.getRecruiterUnreadCount());
        }
        if (c.getCandidateEmail() != null && c.getCandidateEmail().equalsIgnoreCase(myEmail)) {
            return Math.max(0, c.getCandidateUnreadCount());
        }
        return 0;
    }

    private void markConversationRead(ChatConversation conversation, String myEmail) {
        boolean changed = false;
        if (conversation.getRecruiterEmail() != null
                && conversation.getRecruiterEmail().equalsIgnoreCase(myEmail)
                && conversation.getRecruiterUnreadCount() != 0) {
            conversation.setRecruiterUnreadCount(0);
            changed = true;
        }
        if (conversation.getCandidateEmail() != null
                && conversation.getCandidateEmail().equalsIgnoreCase(myEmail)
                && conversation.getCandidateUnreadCount() != 0) {
            conversation.setCandidateUnreadCount(0);
            changed = true;
        }
        if (changed) {
            conversationRepository.save(conversation);
        }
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

    /** Allowed pairs: candidate↔recruiter, candidate↔admin, recruiter↔admin. */
    private boolean canChat(Role a, Role b) {
        if (a == null || b == null || a == b) return false;
        if (a == Role.CANDIDATE) return b == Role.RECRUITER || b == Role.ADMIN;
        if (b == Role.CANDIDATE) return a == Role.RECRUITER || a == Role.ADMIN;
        return (a == Role.RECRUITER && b == Role.ADMIN) || (a == Role.ADMIN && b == Role.RECRUITER);
    }

    /**
     * Map a pair into the existing recruiter/candidate columns.
     * Staff (admin preferred, else recruiter) goes in recruiterEmail;
     * the other participant goes in candidateEmail.
     */
    private ParticipantPair pairParticipants(User me, User other) {
        User staff;
        User peer;
        if (me.getRole() == Role.CANDIDATE) {
            peer = me;
            staff = other;
        } else if (other.getRole() == Role.CANDIDATE) {
            staff = me;
            peer = other;
        } else if (me.getRole() == Role.ADMIN) {
            staff = me;
            peer = other;
        } else if (other.getRole() == Role.ADMIN) {
            staff = other;
            peer = me;
        } else {
            staff = me;
            peer = other;
        }
        return new ParticipantPair(
                staff.getEmail(),
                displayName(staff),
                peer.getEmail(),
                displayName(peer)
        );
    }

    private record ParticipantPair(String staffEmail, String staffName, String otherEmail, String otherName) {}

    /** Figma/dev capture accounts — hide from chat UI. */
    private boolean isCaptureAccount(String email) {
        if (email == null || email.isBlank()) return false;
        String value = email.trim().toLowerCase(Locale.ROOT);
        return value.endsWith("@cvinsight.local") || value.startsWith("capture.");
    }
}
