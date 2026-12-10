package ek.dk.yogaFestival.service;

import ek.dk.yogaFestival.dto.ActivityParticipantResponse;
import ek.dk.yogaFestival.dto.ActivityRegistrationRequest;
import ek.dk.yogaFestival.model.Activity;
import ek.dk.yogaFestival.model.ActivityRegistration;
import ek.dk.yogaFestival.model.FestivalRegistration;
import ek.dk.yogaFestival.model.OfferStatus;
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
import java.time.LocalDateTime;
import java.util.Optional;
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
                    List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.WAITLISTED)
            )) {
                throw new IllegalArgumentException(
                        "Participant is already registered for activity " + activityId
                );
            }

            long confirmedRegistrations = activityRegistrationRepo.countByActivityIdAndStatus(
                    activityId,
                    RegistrationStatus.CONFIRMED
            );
            long activeReservations = activityRegistrationRepo.countByActivityIdAndOfferStatusIn(
                    activityId,
                    List.of(OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
            );
            long waitlistedRegistrations = activityRegistrationRepo.countByActivityIdAndStatus(activityId, RegistrationStatus.WAITLISTED);
            RegistrationStatus status = confirmedRegistrations + activeReservations >= activity.getCapacity()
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
    public Optional<ActivityRegistration> findNextEligibleWaitlistedParticipant(Long activityId) {
        if (activityId == null) {
            throw new IllegalArgumentException("Activity ID is required");
        }

        Activity activity = activityRepo.findById(activityId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity with id " + activityId + " does not exist"
                ));
        if (activity.getStartTime().isBefore(LocalDateTime.now().plusHours(24))) {
            return Optional.empty();
        }
        if (!hasAvailableCapacity(activity)) {
            return Optional.empty();
        }

        List<ActivityRegistration> waitlist =
                activityRegistrationRepo.findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                        activityId,
                        RegistrationStatus.WAITLISTED
                );
        if (hasActiveOffer(waitlist)) {
            return Optional.empty();
        }

        return findNextUnreserved(waitlist);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<ActivityRegistration> reserveNextEligibleWaitlistedParticipant(Long activityId) {
        if (activityId == null) {
            throw new IllegalArgumentException("Activity ID is required");
        }

        Activity activity = activityRepo.findByIdForUpdate(activityId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity with id " + activityId + " does not exist"
                ));
        return reserveNextEligibleWaitlistedParticipant(activity);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void markOfferAsGiven(Long activityId, Long registrationId) {
        if (activityId == null || registrationId == null) {
            throw new IllegalArgumentException("Activity ID and registration ID are required");
        }

        Activity activity = activityRepo.findByIdForUpdate(activityId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity with id " + activityId + " does not exist"
                ));
        ActivityRegistration registration = activityRegistrationRepo.findById(registrationId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity registration with id " + registrationId + " does not exist"
                ));
        if (!registration.getActivity().getId().equals(activity.getId())) {
            throw new IllegalArgumentException(
                    "Activity registration " + registrationId + " does not belong to activity " + activityId
            );
        }
        if (registration.getStatus() != RegistrationStatus.WAITLISTED
                || registration.getOfferStatus() != OfferStatus.AWAITING_CONTACT) {
            throw new IllegalArgumentException("Only a reservation awaiting contact can be marked as offered");
        }

        registration.markOfferAsGiven(LocalDateTime.now());
    }

    private Optional<ActivityRegistration> reserveNextEligibleWaitlistedParticipant(Activity activity) {
        Long activityId = activity.getId();
        if (activity.getStartTime().isBefore(LocalDateTime.now().plusHours(24))) {
            return Optional.empty();
        }
        if (!hasAvailableCapacity(activity)) {
            return Optional.empty();
        }

        List<ActivityRegistration> waitlist =
                activityRegistrationRepo.findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                        activityId,
                        RegistrationStatus.WAITLISTED
                );
        if (hasActiveOffer(waitlist)) {
            return Optional.empty();
        }

        Optional<ActivityRegistration> next = findNextUnreserved(waitlist);
        next.ifPresent(ActivityRegistration::reserveForOffer);
        return next.map(activityRegistrationRepo::save);
    }

    private boolean hasAvailableCapacity(Activity activity) {
        long confirmedRegistrations = activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(),
                RegistrationStatus.CONFIRMED
        );
        long activeReservations = activityRegistrationRepo.countByActivityIdAndOfferStatusIn(
                activity.getId(),
                List.of(OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
        );
        return confirmedRegistrations + activeReservations < activity.getCapacity();
    }

    @Transactional
    public void cancel(Long activityId, Long registrationId) {
        if (activityId == null || registrationId == null) {
            throw new IllegalArgumentException("Activity ID and registration ID are required");
        }

        Activity activity = activityRepo.findByIdForUpdate(activityId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity with id " + activityId + " does not exist"
                ));
        ActivityRegistration registration = activityRegistrationRepo.findById(registrationId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity registration with id " + registrationId + " does not exist"
                ));

        if (!registration.getActivity().getId().equals(activity.getId())) {
            throw new IllegalArgumentException(
                    "Activity registration " + registrationId + " does not belong to activity " + activityId
            );
        }
        if (registration.getStatus() == RegistrationStatus.CANCELLED) {
            return;
        }
        if (registration.getStatus() != RegistrationStatus.CONFIRMED) {
            throw new IllegalArgumentException("Only confirmed registrations can be cancelled");
        }

        registration.setStatus(RegistrationStatus.CANCELLED);
        reserveNextEligibleWaitlistedParticipant(activity);
    }

    private ActivityParticipantResponse toParticipantResponse(ActivityRegistration registration) {
        var participant = registration.getFestivalRegistration().getParticipant();
        return new ActivityParticipantResponse(
                registration.getId(),
                registration.getStatus().name(),
                participant.getName(),
                participant.getEmail(),
                participant.getPhoneNumber(),
                registration.getOfferStatus().name(),
                registration.getOfferGivenAt(),
                registration.getResponseDeadline()
        );
    }

    private boolean hasActiveOffer(List<ActivityRegistration> waitlist) {
        return waitlist.stream()
                .anyMatch(registration -> registration.getOfferStatus() == OfferStatus.AWAITING_CONTACT
                        || registration.getOfferStatus() == OfferStatus.AWAITING_RESPONSE);
    }

    private Optional<ActivityRegistration> findNextUnreserved(List<ActivityRegistration> waitlist) {
        return waitlist.stream()
                .filter(registration -> registration.getOfferStatus() == OfferStatus.NONE)
                .findFirst();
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
