package ek.dk.yogaFestival.dto;

public record ActivityParticipantResponse(
        Long registrationId,
        String status,
        String name,
        String email,
        String phoneNumber
) {
}
