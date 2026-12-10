package ek.dk.yogaFestival.dto;

import java.time.LocalDateTime;

public record ActivityParticipantResponse(
        Long registrationId,
        String status,
        String name,
        String email,
        String phoneNumber,
        String offerStatus,
        LocalDateTime offerGivenAt,
        LocalDateTime responseDeadline
) {
}
