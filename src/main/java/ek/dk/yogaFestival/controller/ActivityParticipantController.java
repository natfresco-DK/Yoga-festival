package ek.dk.yogaFestival.controller;

import ek.dk.yogaFestival.dto.ActivityParticipantResponse;
import ek.dk.yogaFestival.service.ActivityRegistrationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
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

    @GetMapping("/api/activities/{activityId}/manual-pending-participants")
    public List<ActivityParticipantResponse> getManualPendingParticipants(@PathVariable Long activityId) {
        return registrationService.getManualPendingParticipants(activityId);
    }

    @PostMapping("/api/activities/{activityId}/waitlist/{registrationId}/manual-reservation")
    public void reserveWaitlistedParticipantManually(
            @PathVariable Long activityId,
            @PathVariable Long registrationId
    ) {
        registrationService.reserveWaitlistedParticipantManually(activityId, registrationId);
    }

    @PostMapping("/api/activities/{activityId}/participants/{registrationId}/manual-confirm")
    public void confirmManualAssignment(
            @PathVariable Long activityId,
            @PathVariable Long registrationId,
            @RequestParam boolean participantAccepted
    ) {
        registrationService.confirmManualAssignment(activityId, registrationId, participantAccepted);
    }

    @PostMapping("/api/activities/{activityId}/participants/{registrationId}/manual-release")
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
}
