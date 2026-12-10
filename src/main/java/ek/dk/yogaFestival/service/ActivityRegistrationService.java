package ek.dk.yogaFestival.service;

import ek.dk.yogaFestival.dto.ActivityParticipantResponse;
import ek.dk.yogaFestival.dto.ActivityRegistrationRequest;
import ek.dk.yogaFestival.model.Activity;
import ek.dk.yogaFestival.model.ActivityRegistration;
import ek.dk.yogaFestival.model.FestivalRegistration;
import ek.dk.yogaFestival.model.RegistrationStatus;
import ek.dk.yogaFestival.repository.ActivityRegistrationRepo;
import ek.dk.yogaFestival.repository.ActivityRepo;
import ek.dk.yogaFestival.repository.FestivalRegistrationRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class ActivityRegistrationService {

    private final FestivalRegistrationRepo festivalRegistrationRepo;
    private final ActivityRepo activityRepo;
    private final ActivityRegistrationRepo activityRegistrationRepo;

    public ActivityRegistrationService(FestivalRegistrationRepo festivalRegistrationRepo, ActivityRepo activityRepo, ActivityRegistrationRepo activityRegistrationRepo) {
        this.festivalRegistrationRepo = festivalRegistrationRepo;
        this.activityRepo = activityRepo;
        this.activityRegistrationRepo = activityRegistrationRepo;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<ActivityRegistration> register(ActivityRegistrationRequest request) {
        validate(request);

        FestivalRegistration festivalRegistration = festivalRegistrationRepo
                .findById(request.festivalRegistrationId())
                .orElseThrow(() -> new IllegalArgumentException("Festival registration with id "
                        + request.festivalRegistrationId() + " does not exist"));
        List<ActivityRegistration> registrations = new ArrayList<>();

        for (Long activityId : request.activityIds().stream().sorted().toList()) {
            Activity activity = activityRepo.findByIdForUpdate(activityId)
                    .orElseThrow(() -> new IllegalArgumentException("Activity with id " + activityId + " does not exist"));

            if (!activity.getFestival().getId().equals(festivalRegistration.getFestival().getId())) {
                throw new IllegalArgumentException("Activity " + activityId + " does not belong to the registered festival");
            }

            if (activityRegistrationRepo.existsByFestivalRegistration_Participant_IdAndActivity_IdAndStatusIn(
                    festivalRegistration.getParticipant().getId(),
                    activityId,
                    List.of(
                            RegistrationStatus.CONFIRMED,
                            RegistrationStatus.WAITLISTED,
                            RegistrationStatus.MANUAL_PENDING
                    )
            )) {
                throw new IllegalArgumentException(
                        "Participant is already registered for activity " + activityId
                );
            }

            long confirmedAndManualPending = activityRegistrationRepo.countByActivityIdAndStatusIn(
                    activityId,
                    List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.MANUAL_PENDING)
            );
            long waitlistedRegistrations = activityRegistrationRepo.countByActivityIdAndStatus(activityId, RegistrationStatus.WAITLISTED);
            RegistrationStatus status = confirmedAndManualPending >= activity.getCapacity()
                    || waitlistedRegistrations > 0
                    ? RegistrationStatus.WAITLISTED
                    : RegistrationStatus.CONFIRMED;
            registrations.add(activityRegistrationRepo.save(
                    new ActivityRegistration(festivalRegistration, activity, status)
            ));
        }
        return registrations;
    }

    @Transactional(readOnly = true)
    public List<ActivityParticipantResponse> getConfirmedParticipants(Long activityId) {
        return getParticipantsByStatus(activityId, RegistrationStatus.CONFIRMED);
    }

    @Transactional(readOnly = true)
    public List<ActivityParticipantResponse> getCancelledParticipants(Long activityId) {
        return getParticipantsByStatus(activityId, RegistrationStatus.CANCELLED);
    }

    private List<ActivityParticipantResponse> getParticipantsByStatus(Long activityId, RegistrationStatus status) {
        if (!activityRepo.existsById(activityId)) {
            throw new IllegalArgumentException("Activity with id " + activityId + " does not exist");
        }

        return activityRegistrationRepo
                .findAllByActivity_IdAndStatusOrderByFestivalRegistration_Participant_NameAsc(
                        activityId,
                        status
                )
                .stream()
                .map(this::toParticipantResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ActivityParticipantResponse> getWaitlistedParticipants(Long activityId) {
        if (!activityRepo.existsById(activityId)) {
            throw new IllegalArgumentException("Activity with id " + activityId + " does not exist");
        }

        return activityRegistrationRepo
                .findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                        activityId,
                        RegistrationStatus.WAITLISTED
                )
                .stream()
                .map(this::toParticipantResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ActivityParticipantResponse> getManualPendingParticipants(Long activityId) {
        if (!activityRepo.existsById(activityId)) {
            throw new IllegalArgumentException("Activity with id " + activityId + " does not exist");
        }

        return activityRegistrationRepo
                .findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                        activityId,
                        RegistrationStatus.MANUAL_PENDING
                )
                .stream()
                .map(this::toParticipantResponse)
                .toList();
    }

    @Transactional
    public void reserveWaitlistedParticipantManually(Long activityId, Long registrationId) {
        Activity activity = getLockedActivity(activityId);
        ActivityRegistration registration = getRegistrationForActivity(activity, registrationId);
        if (registration.getStatus() != RegistrationStatus.WAITLISTED) {
            throw new IllegalArgumentException("Only waitlisted registrations can be manually reserved");
        }

        long occupiedPlaces = countConfirmedAndManualPending(activityId);
        if (occupiedPlaces >= activity.getCapacity()) {
            throw new IllegalArgumentException("No places are available for a manual reservation");
        }

        registration.setStatus(RegistrationStatus.MANUAL_PENDING);
    }

    @Transactional
    public void confirmManualAssignment(Long activityId, Long registrationId, boolean participantAccepted) {
        if (!participantAccepted) {
            throw new IllegalArgumentException("Participant acceptance is required before confirming a manual assignment");
        }
        Activity activity = getLockedActivity(activityId);
        ActivityRegistration registration = getRegistrationForActivity(activity, registrationId);
        if (registration.getStatus() != RegistrationStatus.MANUAL_PENDING) {
            throw new IllegalArgumentException("Only manually reserved registrations can be confirmed");
        }

        registration.setStatus(RegistrationStatus.CONFIRMED);
    }

    @Transactional
    public void releaseManualReservation(Long activityId, Long registrationId) {
        Activity activity = getLockedActivity(activityId);
        ActivityRegistration registration = getRegistrationForActivity(activity, registrationId);
        if (registration.getStatus() != RegistrationStatus.MANUAL_PENDING) {
            throw new IllegalArgumentException("Only manually reserved registrations can be released");
        }

        registration.setStatus(RegistrationStatus.WAITLISTED);
    }

    @Transactional
    public void cancel(Long activityId, Long registrationId) {
        if (activityId == null || registrationId == null) {
            throw new IllegalArgumentException("Activity ID and registration ID are required");
        }

        Activity activity = getLockedActivity(activityId);
        ActivityRegistration registration = getRegistrationForActivity(activity, registrationId);
        if (registration.getStatus() == RegistrationStatus.CANCELLED) {
            return;
        }
        if (registration.getStatus() != RegistrationStatus.CONFIRMED) {
            throw new IllegalArgumentException("Only confirmed registrations can be cancelled");
        }

        registration.setStatus(RegistrationStatus.CANCELLED);
    }

    private ActivityParticipantResponse toParticipantResponse(ActivityRegistration registration) {
        var participant = registration.getFestivalRegistration().getParticipant();
        return new ActivityParticipantResponse(
                registration.getId(),
                registration.getStatus().name(),
                participant.getName(),
                participant.getEmail(),
                participant.getPhoneNumber()
        );
    }

    private Activity getLockedActivity(Long activityId) {
        if (activityId == null) {
            throw new IllegalArgumentException("Activity ID is required");
        }
        return activityRepo.findByIdForUpdate(activityId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity with id " + activityId + " does not exist"
                ));
    }

    private ActivityRegistration getRegistrationForActivity(Activity activity, Long registrationId) {
        if (registrationId == null) {
            throw new IllegalArgumentException("Registration ID is required");
        }
        ActivityRegistration registration = activityRegistrationRepo.findById(registrationId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity registration with id " + registrationId + " does not exist"
                ));
        if (!registration.getActivity().getId().equals(activity.getId())) {
            throw new IllegalArgumentException(
                    "Activity registration " + registrationId + " does not belong to activity " + activity.getId()
            );
        }
        return registration;
    }

    private long countConfirmedAndManualPending(Long activityId) {
        return activityRegistrationRepo.countByActivityIdAndStatusIn(
                activityId,
                List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.MANUAL_PENDING)
        );
    }

    private void validate(ActivityRegistrationRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Activity registration request is required");
        }
        if (request.festivalRegistrationId() == null) {
            throw new IllegalArgumentException("Festival registration ID is required");
        }
        if (request.activityIds() == null || request.activityIds().isEmpty()) {
            throw new IllegalArgumentException("At least one activity must be selected");
        }
        Set<Long> uniqueActivityIds = new HashSet<>(request.activityIds());
        if (uniqueActivityIds.size() != request.activityIds().size()) {
            throw new IllegalArgumentException("Duplicate activity IDs are not allowed");
        }
    }
}
