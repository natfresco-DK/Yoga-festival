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

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
public class ActivityRegistrationService {

    private final FestivalRegistrationRepo festivalRegistrationRepo;
    private final ActivityRepo activityRepo;
    private final ActivityRegistrationRepo activityRegistrationRepo;
    private final Clock clock;

    public ActivityRegistrationService(
            FestivalRegistrationRepo festivalRegistrationRepo,
            ActivityRepo activityRepo,
            ActivityRegistrationRepo activityRegistrationRepo,
            Clock clock
    ) {
        this.festivalRegistrationRepo = festivalRegistrationRepo;
        this.activityRepo = activityRepo;
        this.activityRegistrationRepo = activityRegistrationRepo;
        this.clock = clock;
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
                    List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.WAITLISTED, RegistrationStatus.MANUAL_RESERVED)
            )) {
                throw new IllegalArgumentException(
                        "Participant is already registered for activity " + activityId
                );
            }

            long confirmedRegistrations = activityRegistrationRepo.countByActivityIdAndStatus(
                    activityId,
                    RegistrationStatus.CONFIRMED
            );
            long manuallyReservedPlaces = activityRegistrationRepo.countByActivityIdAndStatus(
                    activityId,
                    RegistrationStatus.MANUAL_RESERVED
            );
            long waitlistedRegistrations = activityRegistrationRepo.countByActivityIdAndStatus(activityId, RegistrationStatus.WAITLISTED);
            long activeReservations = activityRegistrationRepo.countByActivityIdAndOfferStatusIn(
                    activityId,
                    List.of(OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
            );
            RegistrationStatus status = confirmedRegistrations + manuallyReservedPlaces + activeReservations >= activity.getCapacity()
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
                .findAllByActivity_IdAndStatusAndOfferStatusInOrderByRegistrationDateAscIdAsc(
                        activityId,
                        RegistrationStatus.WAITLISTED,
                        List.of(OfferStatus.NONE, OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
                )
                .stream()
                .map(this::toParticipantResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ActivityParticipantResponse> getOfferHistory(Long activityId) {
        if (!activityRepo.existsById(activityId)) {
            throw new IllegalArgumentException("Activity with id " + activityId + " does not exist");
        }

        return activityRegistrationRepo
                .findAllByActivity_IdAndOfferStatusInOrderByOfferGivenAtDescIdDesc(
                        activityId,
                        List.of(OfferStatus.ACCEPTED, OfferStatus.DECLINED, OfferStatus.EXPIRED)
                )
                .stream()
                .map(this::toParticipantResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ActivityParticipantResponse> getManualReservations(Long activityId) {
        if (!activityRepo.existsById(activityId)) {
            throw new IllegalArgumentException("Activity with id " + activityId + " does not exist");
        }

        return activityRegistrationRepo
                .findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                        activityId,
                        RegistrationStatus.MANUAL_RESERVED
                )
                .stream()
                .map(this::toParticipantResponse)
                .toList();
    }

    @Transactional
    public void manuallyReserveWaitlistedPlace(Long activityId, Long registrationId) {
        Activity activity = lockActivity(activityId);
        ActivityRegistration registration = findRegistration(activityId, registrationId, activity);
        if (registration.getStatus() != RegistrationStatus.WAITLISTED) {
            throw new IllegalArgumentException("Only a waitlisted participant can be manually assigned");
        }
        boolean overridingUncontactedOffer = registration.getOfferStatus() == OfferStatus.AWAITING_CONTACT;
        if (registration.getOfferStatus() != OfferStatus.NONE && !overridingUncontactedOffer) {
            throw new IllegalArgumentException("A participant with an active offer cannot be manually assigned");
        }

        long occupiedPlaces = countByStatus(activityId, RegistrationStatus.CONFIRMED)
                + countByStatus(activityId, RegistrationStatus.MANUAL_RESERVED)
                + countActiveOffers(activityId);
        if (occupiedPlaces - (overridingUncontactedOffer ? 1 : 0) >= activity.getCapacity()) {
            throw new IllegalArgumentException("No unreserved place is available for this activity");
        }

        if (overridingUncontactedOffer) {
            registration.revokeUncontactedOfferForManualOverride();
        }
        registration.setStatus(RegistrationStatus.MANUAL_RESERVED);
    }

    @Transactional
    public void confirmManualReservation(Long activityId, Long registrationId) {
        Activity activity = lockActivity(activityId);
        ActivityRegistration registration = findRegistration(activityId, registrationId, activity);
        if (registration.getStatus() != RegistrationStatus.MANUAL_RESERVED) {
            throw new IllegalArgumentException("Only a manually reserved place can be confirmed");
        }

        registration.setStatus(RegistrationStatus.CONFIRMED);
    }

    @Transactional
    public void releaseManualReservation(Long activityId, Long registrationId) {
        Activity activity = lockActivity(activityId);
        ActivityRegistration registration = findRegistration(activityId, registrationId, activity);
        if (registration.getStatus() != RegistrationStatus.MANUAL_RESERVED) {
            throw new IllegalArgumentException("Only a manually reserved place can be released");
        }

        registration.setStatus(RegistrationStatus.WAITLISTED);
        reserveNextEligibleWaitlistedParticipant(activity);
    }

    private Activity lockActivity(Long activityId) {
        if (activityId == null) {
            throw new IllegalArgumentException("Activity ID is required");
        }
        return activityRepo.findByIdForUpdate(activityId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity with id " + activityId + " does not exist"
                ));
    }

    private ActivityRegistration findRegistration(Long activityId, Long registrationId, Activity activity) {
        if (registrationId == null) {
            throw new IllegalArgumentException("Registration ID is required");
        }
        if (activityId == null) {
            throw new IllegalArgumentException("Activity ID is required");
        }
        ActivityRegistration registration = activityRegistrationRepo.findById(registrationId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity registration with id " + registrationId + " does not exist"
                ));
        if (!registration.getActivity().getId().equals(activityId)
                || !registration.getActivity().getId().equals(activity.getId())) {
            throw new IllegalArgumentException(
                    "Activity registration " + registrationId + " does not belong to activity " + activityId
            );
        }
        return registration;
    }

    private long countByStatus(Long activityId, RegistrationStatus status) {
        return activityRegistrationRepo.countByActivityIdAndStatus(activityId, status);
    }

    private long countActiveOffers(Long activityId) {
        return activityRegistrationRepo.countByActivityIdAndOfferStatusIn(
                activityId,
                List.of(OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
        );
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
        if (activity.getStartTime().isBefore(LocalDateTime.now(clock).plusHours(24))) {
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
    public boolean markOfferAsGiven(Long activityId, Long registrationId) {
        if (activityId == null || registrationId == null) {
            throw new IllegalArgumentException("Activity ID and registration ID are required");
        }

        Activity activity = activityRepo.findByIdForUpdate(activityId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Activity with id " + activityId + " does not exist"
                ));
        ActivityRegistration registration = findRegistration(activityId, registrationId, activity);
        if (registration.getStatus() != RegistrationStatus.WAITLISTED
                || registration.getOfferStatus() != OfferStatus.AWAITING_CONTACT) {
            throw new IllegalArgumentException("Only a reservation awaiting contact can be marked as offered");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (activity.getStartTime().isBefore(now.plusHours(24))) {
            registration.releaseUncontactedOfferForManualHandling();
            return false;
        }
        registration.markOfferAsGiven(now);
        return true;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean acceptOffer(Long activityId, Long registrationId) {
        Activity activity = lockActivity(activityId);
        ActivityRegistration registration = findRegistration(activityId, registrationId, activity);
        LocalDateTime now = LocalDateTime.now(clock);
        if (registration.getStatus() == RegistrationStatus.WAITLISTED
                && registration.getOfferStatus() == OfferStatus.EXPIRED) {
            return false;
        }
        if (!isAwaitingResponse(registration)) {
            throw new IllegalArgumentException("Only an active offer can be accepted");
        }
        if (isPastDeadline(registration, now)) {
            expireOffer(registration, activity);
            return false;
        }

        registration.acceptOffer();
        return true;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean declineOffer(Long activityId, Long registrationId) {
        Activity activity = lockActivity(activityId);
        ActivityRegistration registration = findRegistration(activityId, registrationId, activity);
        LocalDateTime now = LocalDateTime.now(clock);
        if (registration.getStatus() == RegistrationStatus.WAITLISTED
                && registration.getOfferStatus() == OfferStatus.EXPIRED) {
            return false;
        }
        if (!isAwaitingResponse(registration)) {
            throw new IllegalArgumentException("Only an active offer can be declined");
        }
        if (isPastDeadline(registration, now)) {
            expireOffer(registration, activity);
            return false;
        }

        registration.declineOffer();
        reserveNextEligibleWaitlistedParticipant(activity);
        return true;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int processOfferDeadlines() {
        LocalDateTime now = LocalDateTime.now(clock);
        int processed = 0;
        List<ActivityRegistration> expiredCandidates =
                activityRegistrationRepo.findAllByOfferStatusAndResponseDeadlineLessThanEqualOrderByResponseDeadlineAscIdAsc(
                        OfferStatus.AWAITING_RESPONSE,
                        now
                );
        for (ActivityRegistration candidate : expiredCandidates) {
            Activity activity = activityRepo.findByIdForUpdate(candidate.getActivity().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Activity no longer exists"));
            ActivityRegistration registration = findRegistration(activity.getId(), candidate.getId(), activity);
            if (isAwaitingResponse(registration) && isPastDeadline(registration, now)) {
                expireOffer(registration, activity);
                processed++;
            }
        }

        List<ActivityRegistration> awaitingContactCandidates =
                activityRegistrationRepo.findAllByOfferStatus(OfferStatus.AWAITING_CONTACT);
        for (ActivityRegistration candidate : awaitingContactCandidates) {
            Activity activity = activityRepo.findByIdForUpdate(candidate.getActivity().getId())
                    .orElseThrow(() -> new IllegalArgumentException("Activity no longer exists"));
            ActivityRegistration registration = findRegistration(activity.getId(), candidate.getId(), activity);
            if (registration.getStatus() == RegistrationStatus.WAITLISTED
                    && registration.getOfferStatus() == OfferStatus.AWAITING_CONTACT
                    && activity.getStartTime().isBefore(now.plusHours(24))) {
                registration.releaseUncontactedOfferForManualHandling();
                processed++;
            }
        }
        return processed;
    }

    private Optional<ActivityRegistration> reserveNextEligibleWaitlistedParticipant(Activity activity) {
        Long activityId = activity.getId();
        if (activity.getStartTime().isBefore(LocalDateTime.now(clock).plusHours(24))) {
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
        long manuallyReservedPlaces = countByStatus(activity.getId(), RegistrationStatus.MANUAL_RESERVED);
        return confirmedRegistrations + activeReservations + manuallyReservedPlaces < activity.getCapacity();
    }

    private boolean isAwaitingResponse(ActivityRegistration registration) {
        return registration.getStatus() == RegistrationStatus.WAITLISTED
                && registration.getOfferStatus() == OfferStatus.AWAITING_RESPONSE;
    }

    private boolean isPastDeadline(ActivityRegistration registration, LocalDateTime now) {
        return registration.getResponseDeadline() == null
                || !now.isBefore(registration.getResponseDeadline());
    }

    private void expireOffer(ActivityRegistration registration, Activity activity) {
        registration.expireOffer();
        reserveNextEligibleWaitlistedParticipant(activity);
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
