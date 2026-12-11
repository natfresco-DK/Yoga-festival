package ek.dk.yogaFestival.service;

import ek.dk.yogaFestival.dto.ActivityRegistrationRequest;
import ek.dk.yogaFestival.model.Activity;
import ek.dk.yogaFestival.model.ActivityRegistration;
import ek.dk.yogaFestival.model.Festival;
import ek.dk.yogaFestival.model.FestivalRegistration;
import ek.dk.yogaFestival.model.OfferStatus;
import ek.dk.yogaFestival.model.Participant;
import ek.dk.yogaFestival.model.RegistrationStatus;
import ek.dk.yogaFestival.repository.ActivityRegistrationRepo;
import ek.dk.yogaFestival.repository.ActivityRepo;
import ek.dk.yogaFestival.repository.FestivalRegistrationRepo;
import ek.dk.yogaFestival.repository.FestivalRepo;
import ek.dk.yogaFestival.repository.ParticipantRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:activity-registration-concurrency;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000;NON_KEYWORDS=YEAR",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class ConcurrentActivityRegistrationIntegrationTest {

    @Autowired
    private ActivityRegistrationService activityRegistrationService;

    @Autowired
    private ActivityService activityService;

    @Autowired
    private ActivityRegistrationRepo activityRegistrationRepo;

    @Autowired
    private ActivityRepo activityRepo;

    @Autowired
    private FestivalRegistrationRepo festivalRegistrationRepo;

    @Autowired
    private FestivalRepo festivalRepo;

    @Autowired
    private ParticipantRepo participantRepo;

    @Test
    void confirmedRegistrationReducesAvailablePlacesByOne() {
        Festival festival = festivalRepo.save(new Festival("Availability Festival", 2026));
        FestivalRegistration festivalRegistration = createFestivalRegistration(festival, "availability");

        Activity activity = new Activity(
                null,
                "Available Yoga",
                "Availability check",
                "Instructor",
                "Room 1",
                LocalDateTime.of(2026, 6, 1, 9, 0),
                LocalDateTime.of(2026, 6, 1, 10, 0),
                2,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);

        assertEquals(2, activityService.getAvailablePlaces(activity));

        activityRegistrationService.register(
                new ActivityRegistrationRequest(festivalRegistration.getId(), List.of(activity.getId()))
        );

        assertEquals(1, activityService.getAvailablePlaces(activity));
    }

    @Test
    void cancellationReleasesSeatWhenThereIsNoWaitlistAndLeavesOtherActivityAlone() {
        Festival festival = festivalRepo.save(new Festival("Cancellation Festival", 2026));
        FestivalRegistration participant = createFestivalRegistration(festival, "cancel-one");
        FestivalRegistration nextParticipant = createFestivalRegistration(festival, "cancel-next");
        Activity cancelledActivity = createActivity(festival, "Cancelled Yoga", 1);
        Activity otherActivity = createActivity(festival, "Other Yoga", 1);

        activityRegistrationService.register(new ActivityRegistrationRequest(
                participant.getId(),
                List.of(cancelledActivity.getId(), otherActivity.getId())
        ));
        ActivityRegistration cancelledRegistration =
                activityRegistrationRepo.findAllByActivity_IdAndStatusOrderByFestivalRegistration_Participant_NameAsc(
                        cancelledActivity.getId(),
                        RegistrationStatus.CONFIRMED
                ).getFirst();

        activityRegistrationService.cancel(cancelledActivity.getId(), cancelledRegistration.getId());

        assertEquals(0L, activityRegistrationRepo.countByActivityIdAndStatus(
                cancelledActivity.getId(),
                RegistrationStatus.CONFIRMED
        ));
        assertEquals(1L, activityRegistrationRepo.countByActivityIdAndStatus(
                cancelledActivity.getId(),
                RegistrationStatus.CANCELLED
        ));
        assertEquals(1, activityService.getAvailablePlaces(cancelledActivity));
        assertEquals(1L, activityRegistrationRepo.countByActivityIdAndStatus(
                otherActivity.getId(),
                RegistrationStatus.CONFIRMED
        ));
        var next = activityRegistrationService.register(
                new ActivityRegistrationRequest(nextParticipant.getId(), List.of(cancelledActivity.getId()))
        );
        assertEquals(RegistrationStatus.CONFIRMED, next.getFirst().getStatus());
    }

    @Test
    void repeatedCancellationDoesNotReleasePlaceAheadOfExistingWaitlist() {
        Festival festival = festivalRepo.save(new Festival("Cancellation Waitlist Festival", 2026));
        FestivalRegistration confirmedParticipant = createFestivalRegistration(festival, "cancel-confirmed");
        FestivalRegistration waitingParticipant = createFestivalRegistration(festival, "cancel-waiting");
        FestivalRegistration newParticipant = createFestivalRegistration(festival, "cancel-new");
        Activity activity = createActivity(festival, "Cancellation Waitlist Yoga", 1);

        activityRegistrationService.register(
                new ActivityRegistrationRequest(confirmedParticipant.getId(), List.of(activity.getId()))
        );
        activityRegistrationService.register(
                new ActivityRegistrationRequest(waitingParticipant.getId(), List.of(activity.getId()))
        );
        ActivityRegistration confirmed =
                activityRegistrationRepo.findAllByActivity_IdAndStatusOrderByFestivalRegistration_Participant_NameAsc(
                        activity.getId(),
                        RegistrationStatus.CONFIRMED
                ).getFirst();

        activityRegistrationService.cancel(activity.getId(), confirmed.getId());
        activityRegistrationService.cancel(activity.getId(), confirmed.getId());
        var newRegistration = activityRegistrationService.register(
                new ActivityRegistrationRequest(newParticipant.getId(), List.of(activity.getId()))
        );

        assertEquals(1L, activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(),
                RegistrationStatus.CANCELLED
        ));
        assertEquals(0, activityService.getAvailablePlaces(activity));
        assertEquals(RegistrationStatus.WAITLISTED, newRegistration.getFirst().getStatus());
        assertEquals(
                List.of("cancel-waiting@example.com", "cancel-new@example.com"),
                activityRegistrationService.getWaitlistedParticipants(activity.getId())
                        .stream().map(participant -> participant.email()).toList()
        );
    }

    @Test
    void waitlistedRegistrationHasPriorityOverAnyPubliclyAvailablePlace() {
        Festival festival = festivalRepo.save(new Festival("Waitlist Capacity Festival", 2026));
        FestivalRegistration confirmedRegistration = createFestivalRegistration(festival, "confirmed");
        FestivalRegistration waitlistedRegistration = createFestivalRegistration(festival, "waitlisted");

        Activity activity = new Activity(
                null,
                "Waitlist Capacity Yoga",
                "Waitlist capacity check",
                "Instructor",
                "Room 1",
                LocalDateTime.of(2026, 6, 1, 9, 0),
                LocalDateTime.of(2026, 6, 1, 10, 0),
                3,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);
        activityRegistrationRepo.save(new ActivityRegistration(
                confirmedRegistration,
                activity,
                RegistrationStatus.CONFIRMED
        ));
        activityRegistrationRepo.save(new ActivityRegistration(
                waitlistedRegistration,
                activity,
                RegistrationStatus.WAITLISTED
        ));

        assertEquals(1L, activityService.getConfirmedRegistrationCount(activity.getId()));
        assertEquals(0, activityService.getAvailablePlaces(activity));
        assertEquals(
                List.of("confirmed@example.com"),
                activityRegistrationService.getConfirmedParticipants(activity.getId())
                        .stream().map(participant -> participant.email()).toList()
        );
        assertEquals(
                List.of("waitlisted@example.com"),
                activityRegistrationService.getWaitlistedParticipants(activity.getId())
                        .stream().map(participant -> participant.email()).toList()
        );
    }

    @Test
    void participantCannotJoinSameWaitlistMoreThanOnce() {
        Festival festival = festivalRepo.save(new Festival("Waitlist Duplicate Festival", 2026));
        FestivalRegistration confirmedRegistration = createFestivalRegistration(festival, "duplicate-confirmed");
        FestivalRegistration waitlistedRegistration = createFestivalRegistration(festival, "duplicate-waitlisted");

        Activity activity = new Activity(
                null,
                "Waitlist Duplicate Yoga",
                "Waitlist duplicate check",
                "Instructor",
                "Room 1",
                LocalDateTime.of(2026, 6, 1, 9, 0),
                LocalDateTime.of(2026, 6, 1, 10, 0),
                1,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);
        Long activityId = activity.getId();

        activityRegistrationService.register(
                new ActivityRegistrationRequest(confirmedRegistration.getId(), List.of(activityId))
        );
        activityRegistrationService.register(
                new ActivityRegistrationRequest(waitlistedRegistration.getId(), List.of(activityId))
        );

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> activityRegistrationService.register(
                        new ActivityRegistrationRequest(waitlistedRegistration.getId(), List.of(activityId))
                )
        );

        assertEquals(
                "Participant is already registered for activity " + activityId,
                exception.getMessage()
        );
        assertEquals(1L, activityRegistrationRepo.countByActivityIdAndStatus(
                activityId,
                RegistrationStatus.WAITLISTED
        ));
    }

    @Test
    void simultaneousRegistrationsConfirmOneAndWaitlistTheOther() throws Exception {
        Festival festival = festivalRepo.save(new Festival("Concurrency Festival", 2026));
        FestivalRegistration firstRegistration = createFestivalRegistration(festival, "first");
        FestivalRegistration secondRegistration = createFestivalRegistration(festival, "second");

        Activity activity = new Activity(
                null,
                "Limited Yoga",
                "One place only",
                "Instructor",
                "Room 1",
                LocalDateTime.of(2026, 6, 1, 9, 0),
                LocalDateTime.of(2026, 6, 1, 10, 0),
                1,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);

        CyclicBarrier startTogether = new CyclicBarrier(2);
        Long activityId = activity.getId();
        Callable<Boolean> firstAttempt = attemptRegistration(startTogether, firstRegistration.getId(), activityId);
        Callable<Boolean> secondAttempt = attemptRegistration(startTogether, secondRegistration.getId(), activityId);

        var executor = Executors.newFixedThreadPool(2);
        try {
            var firstResult = executor.submit(firstAttempt);
            var secondResult = executor.submit(secondAttempt);

            int successfulRegistrations =
                    (firstResult.get(15, TimeUnit.SECONDS) ? 1 : 0)
                            + (secondResult.get(15, TimeUnit.SECONDS) ? 1 : 0);

            assertEquals(2, successfulRegistrations);
            assertEquals(1L, activityRegistrationRepo.countByActivityIdAndStatus(
                    activityId,
                    RegistrationStatus.CONFIRMED
            ));
            assertEquals(1L, activityRegistrationRepo.countByActivityIdAndStatus(
                    activityId,
                    RegistrationStatus.WAITLISTED
            ));
            var waitlistedRegistrations =
                    activityRegistrationRepo
                            .findAllByActivity_IdAndStatusOrderByFestivalRegistration_Participant_NameAsc(
                                    activityId,
                                    RegistrationStatus.WAITLISTED
                            );
            assertEquals(1, waitlistedRegistrations.size());
            assertEquals(RegistrationStatus.WAITLISTED, waitlistedRegistrations.get(0).getStatus());
            var waitlist = activityRegistrationService.getWaitlistedParticipants(activityId);
            assertEquals(1, waitlist.size());
            assertTrue(
                    List.of("first@example.com", "second@example.com").contains(waitlist.get(0).email())
            );
            assertEquals(0, activityService.getAvailablePlaces(activity));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void waitlistedParticipantsAreReturnedInRegistrationOrder() {
        Festival festival = festivalRepo.save(new Festival("Ordered Waitlist Festival", 2026));
        FestivalRegistration firstRegistration = createFestivalRegistration(festival, "ordered-first");
        FestivalRegistration secondRegistration = createFestivalRegistration(festival, "ordered-second");
        FestivalRegistration thirdRegistration = createFestivalRegistration(festival, "ordered-third");

        Activity activity = new Activity(
                null,
                "Ordered Waitlist Yoga",
                "Waitlist order check",
                "Instructor",
                "Room 1",
                LocalDateTime.of(2026, 6, 1, 9, 0),
                LocalDateTime.of(2026, 6, 1, 10, 0),
                1,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);

        activityRegistrationService.register(
                new ActivityRegistrationRequest(firstRegistration.getId(), List.of(activity.getId()))
        );
        activityRegistrationService.register(
                new ActivityRegistrationRequest(secondRegistration.getId(), List.of(activity.getId()))
        );
        activityRegistrationService.register(
                new ActivityRegistrationRequest(thirdRegistration.getId(), List.of(activity.getId()))
        );

        var waitlist = activityRegistrationService.getWaitlistedParticipants(activity.getId());

        assertEquals(
                List.of("ordered-second@example.com", "ordered-third@example.com"),
                waitlist.stream().map(participant -> participant.email()).toList()
        );
    }

    @Test
    void shortNoticeManualAssignmentHoldsPlaceUntilParticipantAccepts() {
        Festival festival = festivalRepo.save(new Festival("Short Notice Festival", 2026));
        FestivalRegistration confirmedParticipant = createFestivalRegistration(festival, "short-confirmed");
        FestivalRegistration waitingParticipant = createFestivalRegistration(festival, "short-waiting");
        Activity activity = createActivity(festival, "Short Notice Yoga", 1);
        activity.setStartTime(LocalDateTime.now().plusHours(12));
        activity.setEndTime(LocalDateTime.now().plusHours(13));
        activity = activityRepo.save(activity);

        activityRegistrationService.register(new ActivityRegistrationRequest(
                confirmedParticipant.getId(), List.of(activity.getId())
        ));
        ActivityRegistration confirmed = activityRegistrationRepo
                .findAllByActivity_IdAndStatusOrderByFestivalRegistration_Participant_NameAsc(
                        activity.getId(), RegistrationStatus.CONFIRMED
                ).getFirst();
        activityRegistrationService.register(new ActivityRegistrationRequest(
                waitingParticipant.getId(), List.of(activity.getId())
        ));
        ActivityRegistration waiting = activityRegistrationRepo
                .findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                        activity.getId(), RegistrationStatus.WAITLISTED
                ).getFirst();
        activityRegistrationService.cancel(activity.getId(), confirmed.getId());

        activityRegistrationService.manuallyReserveWaitlistedPlace(activity.getId(), waiting.getId());

        assertEquals(RegistrationStatus.MANUAL_RESERVED,
                activityRegistrationRepo.findById(waiting.getId()).orElseThrow().getStatus());
        assertEquals(0, activityService.getAvailablePlaces(activity));
        assertEquals(1L, activityRegistrationService.getManualReservations(activity.getId()).size());
        assertEquals(0L, activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(), RegistrationStatus.CONFIRMED
        ));

        activityRegistrationService.confirmManualReservation(activity.getId(), waiting.getId());

        assertEquals(RegistrationStatus.CONFIRMED,
                activityRegistrationRepo.findById(waiting.getId()).orElseThrow().getStatus());
        assertEquals(0L, activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(), RegistrationStatus.MANUAL_RESERVED
        ));
        assertEquals(1L, activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(), RegistrationStatus.CONFIRMED
        ));
    }

    @Test
    void fullCapacityAndConflictingManualReservationsCannotExceedCapacity() {
        Festival festival = festivalRepo.save(new Festival("Manual Reservation Capacity Festival", 2026));
        FestivalRegistration confirmedParticipant = createFestivalRegistration(festival, "manual-confirmed");
        FestivalRegistration firstWaitingParticipant = createFestivalRegistration(festival, "manual-waiting-one");
        FestivalRegistration secondWaitingParticipant = createFestivalRegistration(festival, "manual-waiting-two");
        FestivalRegistration ordinaryParticipant = createFestivalRegistration(festival, "manual-ordinary");
        Activity activity = createActivity(festival, "Manual Reservation Capacity Yoga", 2);

        activityRegistrationRepo.save(new ActivityRegistration(
                confirmedParticipant, activity, RegistrationStatus.CONFIRMED
        ));
        ActivityRegistration firstWaiting = activityRegistrationRepo.save(new ActivityRegistration(
                firstWaitingParticipant, activity, RegistrationStatus.WAITLISTED
        ));
        ActivityRegistration secondWaiting = activityRegistrationRepo.save(new ActivityRegistration(
                secondWaitingParticipant, activity, RegistrationStatus.WAITLISTED
        ));
        activityRegistrationService.manuallyReserveWaitlistedPlace(activity.getId(), firstWaiting.getId());

        assertThrows(IllegalArgumentException.class, () ->
                activityRegistrationService.manuallyReserveWaitlistedPlace(activity.getId(), secondWaiting.getId()));
        assertEquals(1L, activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(), RegistrationStatus.MANUAL_RESERVED
        ));

        ActivityRegistration ordinary = activityRegistrationService.register(new ActivityRegistrationRequest(
                ordinaryParticipant.getId(), List.of(activity.getId())
        )).getFirst();
        assertEquals(RegistrationStatus.WAITLISTED, ordinary.getStatus());
        assertEquals(0, activityService.getAvailablePlaces(activity));
        assertThrows(IllegalArgumentException.class, () ->
                activityRegistrationService.manuallyReserveWaitlistedPlace(activity.getId(), firstWaiting.getId()));
    }

    @Test
    void releasingManualReservationReturnsParticipantToWaitlistAndFreesHeldPlace() {
        Festival festival = festivalRepo.save(new Festival("Manual Release Festival", 2026));
        FestivalRegistration participant = createFestivalRegistration(festival, "manual-release");
        Activity activity = createActivity(festival, "Manual Release Yoga", 1);
        ActivityRegistration waiting = activityRegistrationRepo.save(new ActivityRegistration(
                participant, activity, RegistrationStatus.WAITLISTED
        ));

        activityRegistrationService.manuallyReserveWaitlistedPlace(activity.getId(), waiting.getId());
        activityRegistrationService.releaseManualReservation(activity.getId(), waiting.getId());

        assertEquals(RegistrationStatus.WAITLISTED,
                activityRegistrationRepo.findById(waiting.getId()).orElseThrow().getStatus());
        assertEquals(0L, activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(), RegistrationStatus.MANUAL_RESERVED
        ));
        assertEquals(1L, activityRegistrationService.getWaitlistedParticipants(activity.getId()).size());
    }

    @Test
    void manualOverrideReplacesUncontactedStandardReservationWithoutFreeingCapacity() {
        Festival festival = festivalRepo.save(new Festival("Manual Override Festival", 2026));
        FestivalRegistration waitingParticipant = createFestivalRegistration(festival, "override-waiting");
        FestivalRegistration publicParticipant = createFestivalRegistration(festival, "override-public");
        Activity activity = createActivity(festival, "Manual Override Yoga", 1);
        activity.setStartTime(LocalDateTime.now().plusDays(2));
        activity.setEndTime(LocalDateTime.now().plusDays(2).plusHours(1));
        activity = activityRepo.save(activity);

        ActivityRegistration offered = new ActivityRegistration(
                waitingParticipant,
                activity,
                RegistrationStatus.WAITLISTED
        );
        offered.reserveForOffer();
        offered = activityRegistrationRepo.save(offered);

        activityRegistrationService.manuallyReserveWaitlistedPlace(activity.getId(), offered.getId());

        ActivityRegistration manualReservation =
                activityRegistrationRepo.findById(offered.getId()).orElseThrow();
        assertEquals(RegistrationStatus.MANUAL_RESERVED, manualReservation.getStatus());
        assertEquals(OfferStatus.NONE, manualReservation.getOfferStatus());
        assertEquals(1L, activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(), RegistrationStatus.MANUAL_RESERVED
        ));
        assertEquals(0, activityService.getAvailablePlaces(activity));

        ActivityRegistration publicRegistration = activityRegistrationService.register(
                new ActivityRegistrationRequest(publicParticipant.getId(), List.of(activity.getId()))
        ).getFirst();
        assertEquals(RegistrationStatus.WAITLISTED, publicRegistration.getStatus());

        activityRegistrationService.confirmManualReservation(activity.getId(), offered.getId());
        assertEquals(1L, activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(), RegistrationStatus.CONFIRMED
        ));
        assertEquals(0L, activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(), RegistrationStatus.MANUAL_RESERVED
        ));
        assertEquals(0L, activityRegistrationRepo.countByActivityIdAndOfferStatusIn(
                activity.getId(),
                List.of(OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
        ));
    }

    @Test
    void reservingNextWaitlistedParticipantClaimsOneFreedPlace() {
        Festival festival = festivalRepo.save(new Festival("Reservation Festival", 2026));
        FestivalRegistration confirmed = createFestivalRegistration(festival, "reservation-confirmed");
        FestivalRegistration firstWaitlisted = createFestivalRegistration(festival, "reservation-first");
        FestivalRegistration secondWaitlisted = createFestivalRegistration(festival, "reservation-second");
        FestivalRegistration publicRegistrant = createFestivalRegistration(festival, "reservation-public");
        Activity activity = new Activity(
                null,
                "Reservation Yoga",
                "Reservation test",
                "Instructor",
                "Room 1",
                LocalDateTime.now().plusDays(2),
                LocalDateTime.now().plusDays(2).plusHours(1),
                1,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);

        activityRegistrationService.register(new ActivityRegistrationRequest(
                confirmed.getId(),
                List.of(activity.getId())
        ));
        ActivityRegistration expectedFirst = activityRegistrationService.register(new ActivityRegistrationRequest(
                firstWaitlisted.getId(),
                List.of(activity.getId())
        )).getFirst();
        activityRegistrationService.register(new ActivityRegistrationRequest(
                secondWaitlisted.getId(),
                List.of(activity.getId())
        ));
        ActivityRegistration confirmedRegistration =
                activityRegistrationRepo.findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                        activity.getId(),
                        RegistrationStatus.CONFIRMED
                ).getFirst();
        activityRegistrationService.cancel(activity.getId(), confirmedRegistration.getId());

        var publicRegistration = activityRegistrationService.register(new ActivityRegistrationRequest(
                publicRegistrant.getId(),
                List.of(activity.getId())
        )).getFirst();
        ActivityRegistration reservation =
                activityRegistrationRepo.findById(expectedFirst.getId()).orElseThrow();

        assertEquals(RegistrationStatus.WAITLISTED, publicRegistration.getStatus());
        assertEquals(OfferStatus.AWAITING_CONTACT, reservation.getOfferStatus());
        assertEquals(expectedFirst.getId(), reservation.getId());
        long activeReservations = activityRegistrationRepo.countByActivityIdAndOfferStatusIn(
                activity.getId(),
                List.of(OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
        );
        long confirmedRegistrations = activityRegistrationRepo.countByActivityIdAndStatus(
                activity.getId(),
                RegistrationStatus.CONFIRMED
        );
        assertEquals(1L, activeReservations);
        assertTrue(confirmedRegistrations + activeReservations <= activity.getCapacity());
        assertEquals(0, activityService.getAvailablePlaces(activity));
        assertTrue(activityRegistrationService
                .reserveNextEligibleWaitlistedParticipant(activity.getId()).isEmpty());
    }

    @Test
    void simultaneousReservationsCannotClaimTheSameFreedPlace() throws Exception {
        Festival festival = festivalRepo.save(new Festival("Concurrent Reservation Festival", 2026));
        FestivalRegistration confirmed = createFestivalRegistration(festival, "concurrent-reservation-confirmed");
        FestivalRegistration firstWaitlisted = createFestivalRegistration(festival, "concurrent-reservation-first");
        FestivalRegistration secondWaitlisted = createFestivalRegistration(festival, "concurrent-reservation-second");
        Activity activity = new Activity(
                null,
                "Concurrent Reservation Yoga",
                "Concurrent reservation test",
                "Instructor",
                "Room 1",
                LocalDateTime.now().plusDays(2),
                LocalDateTime.now().plusDays(2).plusHours(1),
                2,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);
        Long activityId = activity.getId();

        activityRegistrationRepo.save(new ActivityRegistration(confirmed, activity, RegistrationStatus.CONFIRMED));
        activityRegistrationRepo.save(new ActivityRegistration(firstWaitlisted, activity, RegistrationStatus.WAITLISTED));
        activityRegistrationRepo.save(new ActivityRegistration(secondWaitlisted, activity, RegistrationStatus.WAITLISTED));
        var waitlistBeforeReservation =
                activityRegistrationRepo.findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                        activityId,
                        RegistrationStatus.WAITLISTED
                );

        CyclicBarrier startTogether = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var firstAttempt = executor.submit(attemptReservation(startTogether, activityId));
            var secondAttempt = executor.submit(attemptReservation(startTogether, activityId));

            int successfulReservations =
                    (firstAttempt.get(15, TimeUnit.SECONDS) ? 1 : 0)
                            + (secondAttempt.get(15, TimeUnit.SECONDS) ? 1 : 0);

            assertEquals(1, successfulReservations);
            assertEquals(1L, activityRegistrationRepo.countByActivityIdAndOfferStatusIn(
                    activityId,
                    List.of(OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
            ));
            var waitlistAfterReservation =
                    activityRegistrationRepo.findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                            activityId,
                            RegistrationStatus.WAITLISTED
                    );
            assertEquals(OfferStatus.AWAITING_CONTACT, waitlistAfterReservation.getFirst().getOfferStatus());
            assertEquals(OfferStatus.NONE, waitlistAfterReservation.get(1).getOfferStatus());
            assertEquals(waitlistBeforeReservation.getFirst().getId(), waitlistAfterReservation.getFirst().getId());
        } finally {
            executor.shutdownNow();
        }
    }

    private FestivalRegistration createFestivalRegistration(Festival festival, String suffix) {
        Participant participant = participantRepo.save(new Participant(
                "Participant " + suffix,
                suffix + "@example.com",
                null
        ));
        return festivalRegistrationRepo.save(new FestivalRegistration(participant, festival));
    }

    private Activity createActivity(Festival festival, String name, int capacity) {
        Activity activity = new Activity(
                null,
                name,
                "Cancellation test",
                "Instructor",
                "Room 1",
                LocalDateTime.of(2026, 6, 1, 9, 0),
                LocalDateTime.of(2026, 6, 1, 10, 0),
                capacity,
                null
        );
        activity.setFestival(festival);
        return activityRepo.save(activity);
    }

    private Callable<Boolean> attemptRegistration(
            CyclicBarrier startTogether,
            Long festivalRegistrationId,
            Long activityId
    ) {
        return () -> {
            startTogether.await(10, TimeUnit.SECONDS);
            try {
                activityRegistrationService.register(
                        new ActivityRegistrationRequest(festivalRegistrationId, List.of(activityId))
                );
                return true;
            } catch (IllegalArgumentException exception) {
                return false;
            }
        };
    }

    private Callable<Boolean> attemptReservation(CyclicBarrier startTogether, Long activityId) {
        return () -> {
            startTogether.await(10, TimeUnit.SECONDS);
            return activityRegistrationService
                    .reserveNextEligibleWaitlistedParticipant(activityId)
                    .isPresent();
        };
    }
}
