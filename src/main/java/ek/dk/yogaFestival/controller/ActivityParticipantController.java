package ek.dk.yogaFestival.controller;

import ek.dk.yogaFestival.dto.ActivityParticipantResponse;
import ek.dk.yogaFestival.service.ActivityRegistrationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class ActivityParticipantController {

    private final ActivityRegistrationService registrationService;

    public ActivityParticipantController(ActivityRegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    @GetMapping("/api/activities/{activityId}/participants")
    public List<ActivityParticipantResponse> getConfirmedParticipants(@PathVariable Long activityId) {
        return registrationService.getConfirmedParticipants(activityId);
    }

    @GetMapping("/api/activities/{activityId}/cancelled-participants")
    public List<ActivityParticipantResponse> getCancelledParticipants(@PathVariable Long activityId) {
        return registrationService.getCancelledParticipants(activityId);
    }

    @GetMapping("/api/activities/{activityId}/waitlist")
    public List<ActivityParticipantResponse> getWaitlistedParticipants(@PathVariable Long activityId) {
        return registrationService.getWaitlistedParticipants(activityId);
    }

    @GetMapping("/api/activities/{activityId}/manual-reservations")
    public List<ActivityParticipantResponse> getManualReservations(@PathVariable Long activityId) {
        return registrationService.getManualReservations(activityId);
    }

    @GetMapping("/api/activities/{activityId}/offers/history")
    public List<ActivityParticipantResponse> getOfferHistory(@PathVariable Long activityId) {
        return registrationService.getOfferHistory(activityId);
    }

    @PostMapping("/api/activities/{activityId}/waitlist/{registrationId}/manual-reserve")
    public void manuallyReserveWaitlistedPlace(
            @PathVariable Long activityId,
            @PathVariable Long registrationId
    ) {
        registrationService.manuallyReserveWaitlistedPlace(activityId, registrationId);
    }

    @PostMapping("/api/activities/{activityId}/manual-reservations/{registrationId}/accept")
    public void confirmManualReservation(
            @PathVariable Long activityId,
            @PathVariable Long registrationId
    ) {
        registrationService.confirmManualReservation(activityId, registrationId);
    }

    @PostMapping("/api/activities/{activityId}/manual-reservations/{registrationId}/release")
    public void releaseManualReservation(
            @PathVariable Long activityId,
            @PathVariable Long registrationId
    ) {
        registrationService.releaseManualReservation(activityId, registrationId);
    }

    @PostMapping("/api/activities/{activityId}/participants/{registrationId}/cancel")
    public void cancelRegistration(
            @PathVariable Long activityId,
            @PathVariable Long registrationId
    ) {
        registrationService.cancel(activityId, registrationId);
    }

    @PostMapping("/api/activities/{activityId}/participants/{registrationId}/offer-given")
    public ResponseEntity<Void> markOfferAsGiven(
            @PathVariable Long activityId,
            @PathVariable Long registrationId
    ) {
        return registrationService.markOfferAsGiven(activityId, registrationId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.status(HttpStatus.CONFLICT).build();
    }

    @PostMapping("/api/activities/{activityId}/participants/{registrationId}/offer/accept")
    public ResponseEntity<Void> acceptOffer(
            @PathVariable Long activityId,
            @PathVariable Long registrationId
    ) {
        return registrationService.acceptOffer(activityId, registrationId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.status(HttpStatus.CONFLICT).build();
    }

    @PostMapping("/api/activities/{activityId}/participants/{registrationId}/offer/decline")
    public ResponseEntity<Void> declineOffer(
            @PathVariable Long activityId,
            @PathVariable Long registrationId
    ) {
        return registrationService.declineOffer(activityId, registrationId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.status(HttpStatus.CONFLICT).build();
    }
}
