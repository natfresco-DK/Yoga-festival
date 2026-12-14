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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class ActivityRegistrationServiceTest {

    @Mock
    private FestivalRegistrationRepo festivalRegistrationRepo;

    @Mock
    private ActivityRepo activityRepo;

    @Mock
    private ActivityRegistrationRepo activityRegistrationRepo;

    @Mock
    private Clock clock;

    @InjectMocks
    private ActivityRegistrationService registrationService;

    @BeforeEach
    void setClock() {
        lenient().when(clock.getZone()).thenReturn(ZoneId.systemDefault());
        lenient().when(clock.instant()).thenAnswer(invocation -> Instant.now());
    }

    @Test
    void selectsFirstUnreservedWaitlistedRegistrationInRegistrationOrder() {
        Activity activity = mock(Activity.class);
        ActivityRegistration first = new ActivityRegistration(null, activity, RegistrationStatus.WAITLISTED);
        ActivityRegistration second = new ActivityRegistration(null, activity, RegistrationStatus.WAITLISTED);
        when(activityRepo.findById(10L)).thenReturn(Optional.of(activity));
        when(activity.getStartTime()).thenReturn(LocalDateTime.now().plusHours(25));
        when(activity.getId()).thenReturn(10L);
        when(activity.getCapacity()).thenReturn(1);
        when(activityRegistrationRepo.findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                10L, RegistrationStatus.WAITLISTED
        )).thenReturn(List.of(first, second));

        var next = registrationService.findNextEligibleWaitlistedParticipant(10L);

        assertEquals(Optional.of(first), next);
    }

    @Test
    void doesNotSelectAnotherParticipantWhileAnOfferIsActive() {
        Activity activity = mock(Activity.class);
        ActivityRegistration reserved = new ActivityRegistration(null, activity, RegistrationStatus.WAITLISTED);
        reserved.reserveForOffer();
        ActivityRegistration next = new ActivityRegistration(null, activity, RegistrationStatus.WAITLISTED);
        when(activityRepo.findById(10L)).thenReturn(Optional.of(activity));
        when(activity.getStartTime()).thenReturn(LocalDateTime.now().plusHours(25));
        when(activity.getId()).thenReturn(10L);
        when(activity.getCapacity()).thenReturn(1);
        when(activityRegistrationRepo.findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                10L, RegistrationStatus.WAITLISTED
        )).thenReturn(List.of(reserved, next));

        assertEquals(Optional.empty(), registrationService.findNextEligibleWaitlistedParticipant(10L));
    }

    @Test
    void doesNotSelectWaitlistedParticipantWhenActivityStartsWithin24Hours() {
        Activity activity = mock(Activity.class);
        when(activityRepo.findById(10L)).thenReturn(Optional.of(activity));
        when(activity.getStartTime()).thenReturn(LocalDateTime.now().plusHours(23));

        assertEquals(Optional.empty(), registrationService.findNextEligibleWaitlistedParticipant(10L));
        verifyNoInteractions(activityRegistrationRepo);
    }

    @Test
    void doesNotSelectWaitlistedParticipantWhenCapacityIsOccupied() {
        Activity activity = mock(Activity.class);
        when(activityRepo.findById(10L)).thenReturn(Optional.of(activity));
        when(activity.getStartTime()).thenReturn(LocalDateTime.now().plusHours(25));
        when(activity.getId()).thenReturn(10L);
        when(activity.getCapacity()).thenReturn(1);
        when(activityRegistrationRepo.countByActivityIdAndStatus(10L, RegistrationStatus.CONFIRMED))
                .thenReturn(1L);

        assertEquals(Optional.empty(), registrationService.findNextEligibleWaitlistedParticipant(10L));
        verify(activityRegistrationRepo, never())
                .findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                        10L,
                        RegistrationStatus.WAITLISTED
                );
    }

    @Test
    void doesNotReserveWhenThereIsNoFreeCapacity() {
        Activity activity = mock(Activity.class);
        when(activityRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(activity));
        when(activity.getId()).thenReturn(10L);
        when(activity.getStartTime()).thenReturn(LocalDateTime.now().plusHours(25));
        when(activity.getCapacity()).thenReturn(1);
        when(activityRegistrationRepo.countByActivityIdAndStatus(10L, RegistrationStatus.CONFIRMED))
                .thenReturn(1L);

        assertEquals(Optional.empty(), registrationService.reserveNextEligibleWaitlistedParticipant(10L));
        verify(activityRegistrationRepo, never())
                .findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
                        10L,
                        RegistrationStatus.WAITLISTED
                );
    }

    @Test
    void shouldAllowRegistrationForLastAvailablePlace() {
        Festival festival = mock(Festival.class);
        FestivalRegistration festivalRegistration = mock(FestivalRegistration.class);
        Activity activity = mock(Activity.class);
        prepareRegistration(festival, festivalRegistration, activity, 5L, 10L);

        when(activityRegistrationRepo.countByActivityIdAndStatus(
                10L, RegistrationStatus.CONFIRMED
        )).thenReturn(1L);
        when(activityRegistrationRepo.countByActivityIdAndStatus(
                10L, RegistrationStatus.MANUAL_RESERVED
        )).thenReturn(0L);
        when(activityRegistrationRepo.existsByFestivalRegistration_Participant_IdAndActivity_IdAndStatusIn(
                15L,                 10L, java.util.List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.WAITLISTED, RegistrationStatus.MANUAL_RESERVED)
        )).thenReturn(false);
        when(activity.getCapacity()).thenReturn(2);
        when(activityRegistrationRepo.save(any(ActivityRegistration.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var saved = registrationService.register(
                new ActivityRegistrationRequest(5L, java.util.List.of(10L))
        );

        assertEquals(1, saved.size());
        assertEquals(RegistrationStatus.CONFIRMED, saved.get(0).getStatus());
        verify(activityRegistrationRepo).save(any(ActivityRegistration.class));
    }

    @Test
    void shouldWaitlistRegistrationWhenActivityIsFull() {
        Festival festival = mock(Festival.class);
        FestivalRegistration festivalRegistration = mock(FestivalRegistration.class);
        Activity activity = mock(Activity.class);
        prepareRegistration(festival, festivalRegistration, activity, 5L, 10L);

        when(activityRegistrationRepo.countByActivityIdAndStatus(
                10L, RegistrationStatus.CONFIRMED
        )).thenReturn(2L);
        when(activityRegistrationRepo.countByActivityIdAndStatus(
                10L, RegistrationStatus.MANUAL_RESERVED
        )).thenReturn(0L);
        when(activityRegistrationRepo.existsByFestivalRegistration_Participant_IdAndActivity_IdAndStatusIn(
                15L,                 10L, java.util.List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.WAITLISTED, RegistrationStatus.MANUAL_RESERVED)
        )).thenReturn(false);
        when(activity.getCapacity()).thenReturn(2);
        when(activityRegistrationRepo.save(any(ActivityRegistration.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var saved = registrationService.register(
                new ActivityRegistrationRequest(5L, java.util.List.of(10L))
        );

        assertEquals(1, saved.size());
        assertEquals(RegistrationStatus.WAITLISTED, saved.get(0).getStatus());
        verify(activityRegistrationRepo).save(any(ActivityRegistration.class));
    }

    @Test
    void shouldWaitlistPublicRegistrationWhenActiveReservationOccupiesLastPlace() {
        Festival festival = mock(Festival.class);
        FestivalRegistration festivalRegistration = mock(FestivalRegistration.class);
        Activity activity = mock(Activity.class);
        prepareRegistration(festival, festivalRegistration, activity, 5L, 10L);

        when(activityRegistrationRepo.countByActivityIdAndStatus(10L, RegistrationStatus.CONFIRMED))
                .thenReturn(1L);
        when(activityRegistrationRepo.countByActivityIdAndStatus(10L, RegistrationStatus.MANUAL_RESERVED))
                .thenReturn(0L);
        when(activityRegistrationRepo.countByActivityIdAndOfferStatusIn(
                10L,
                java.util.List.of(OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
        )).thenReturn(1L);
        when(activityRegistrationRepo.countByActivityIdAndStatus(10L, RegistrationStatus.WAITLISTED))
                .thenReturn(0L);
        when(activityRegistrationRepo.existsByFestivalRegistration_Participant_IdAndActivity_IdAndStatusIn(
                15L,
                10L,
                java.util.List.of(
                        RegistrationStatus.CONFIRMED,
                        RegistrationStatus.WAITLISTED,
                        RegistrationStatus.MANUAL_RESERVED
                )
        )).thenReturn(false);
        when(activity.getCapacity()).thenReturn(2);
        when(activityRegistrationRepo.save(any(ActivityRegistration.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var saved = registrationService.register(
                new ActivityRegistrationRequest(5L, java.util.List.of(10L))
        );

        assertEquals(RegistrationStatus.WAITLISTED, saved.getFirst().getStatus());
    }

    @Test
    void shouldKeepNewRegistrationBehindExistingWaitlistWhenCapacityOpens() {
        Festival festival = mock(Festival.class);
        FestivalRegistration festivalRegistration = mock(FestivalRegistration.class);
        Activity activity = mock(Activity.class);
        prepareRegistration(festival, festivalRegistration, activity, 5L, 10L);

        when(activityRegistrationRepo.countByActivityIdAndStatus(
                10L, RegistrationStatus.CONFIRMED
        )).thenReturn(1L);
        when(activityRegistrationRepo.countByActivityIdAndStatus(
                10L, RegistrationStatus.MANUAL_RESERVED
        )).thenReturn(0L);
        when(activityRegistrationRepo.countByActivityIdAndStatus(
                10L, RegistrationStatus.WAITLISTED
        )).thenReturn(1L);
        when(activityRegistrationRepo.existsByFestivalRegistration_Participant_IdAndActivity_IdAndStatusIn(
                15L,                 10L, java.util.List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.WAITLISTED, RegistrationStatus.MANUAL_RESERVED)
        )).thenReturn(false);
        when(activity.getCapacity()).thenReturn(2);
        when(activityRegistrationRepo.save(any(ActivityRegistration.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var saved = registrationService.register(
                new ActivityRegistrationRequest(5L, java.util.List.of(10L))
        );

        assertEquals(RegistrationStatus.WAITLISTED, saved.get(0).getStatus());
    }

    @Test
    void shouldCancelConfirmedRegistration() {
        Activity activity = mock(Activity.class);
        ActivityRegistration registration = mock(ActivityRegistration.class);
        when(activity.getId()).thenReturn(10L);
        when(activity.getStartTime()).thenReturn(LocalDateTime.now());
        when(activityRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(activity));
        when(activityRegistrationRepo.findById(20L)).thenReturn(Optional.of(registration));
        when(registration.getActivity()).thenReturn(activity);
        when(registration.getStatus()).thenReturn(RegistrationStatus.CONFIRMED);

        registrationService.cancel(10L, 20L);

        verify(registration).setStatus(RegistrationStatus.CANCELLED);
    }

    @Test
    void repeatedCancellationDoesNotChangeStatusAgain() {
        Activity activity = mock(Activity.class);
        ActivityRegistration registration = mock(ActivityRegistration.class);
        when(activity.getId()).thenReturn(10L);
        when(activityRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(activity));
        when(activityRegistrationRepo.findById(20L)).thenReturn(Optional.of(registration));
        when(registration.getActivity()).thenReturn(activity);
        when(registration.getStatus()).thenReturn(RegistrationStatus.CANCELLED);

        registrationService.cancel(10L, 20L);

        verify(registration, never()).setStatus(any());
    }

    @Test
    void shouldRejectCancellationForDifferentActivity() {
        Activity activity = mock(Activity.class);
        Activity otherActivity = mock(Activity.class);
        ActivityRegistration registration = mock(ActivityRegistration.class);
        when(activity.getId()).thenReturn(10L);
        when(otherActivity.getId()).thenReturn(11L);
        when(activityRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(activity));
        when(activityRegistrationRepo.findById(20L)).thenReturn(Optional.of(registration));
        when(registration.getActivity()).thenReturn(otherActivity);

        assertThrows(IllegalArgumentException.class, () -> registrationService.cancel(10L, 20L));

        verify(registration, never()).setStatus(any());
    }

    @Test
    void shouldRejectCancellationOfWaitlistedRegistration() {
        Activity activity = mock(Activity.class);
        ActivityRegistration registration = mock(ActivityRegistration.class);
        when(activity.getId()).thenReturn(10L);
        when(activityRepo.findByIdForUpdate(10L)).thenReturn(Optional.of(activity));
        when(activityRegistrationRepo.findById(20L)).thenReturn(Optional.of(registration));
        when(registration.getActivity()).thenReturn(activity);
        when(registration.getStatus()).thenReturn(RegistrationStatus.WAITLISTED);

        assertThrows(IllegalArgumentException.class, () -> registrationService.cancel(10L, 20L));

        verify(registration, never()).setStatus(any());
    }

    @Test
    void shouldRejectParticipantAlreadyOnWaitlistThroughAnotherFestivalRegistration() {
        Festival festival = mock(Festival.class);
        FestivalRegistration festivalRegistration = mock(FestivalRegistration.class);
        Activity activity = mock(Activity.class);
        prepareRegistration(festival, festivalRegistration, activity, 5L, 10L);
        when(activityRegistrationRepo.existsByFestivalRegistration_Participant_IdAndActivity_IdAndStatusIn(
                15L,                 10L, java.util.List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.WAITLISTED, RegistrationStatus.MANUAL_RESERVED)
        )).thenReturn(true);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> registrationService.register(
                        new ActivityRegistrationRequest(5L, java.util.List.of(10L))
                )
        );

        assertEquals(
                "Participant is already registered for activity 10",
                exception.getMessage()
        );
        verify(activityRegistrationRepo)
                .existsByFestivalRegistration_Participant_IdAndActivity_IdAndStatusIn(
                        15L,
                        10L,
                        java.util.List.of(RegistrationStatus.CONFIRMED, RegistrationStatus.WAITLISTED, RegistrationStatus.MANUAL_RESERVED)
                );
        verify(activityRegistrationRepo, never()).save(any(ActivityRegistration.class));
    }

    @Test
    void shouldRejectDuplicateActivityIdsInSameRequest() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> registrationService.register(
                        new ActivityRegistrationRequest(5L, java.util.List.of(10L, 10L))
                )
        );

        assertEquals("Duplicate activity IDs are not allowed", exception.getMessage());
        verifyNoInteractions(
                festivalRegistrationRepo,
                activityRepo,
                activityRegistrationRepo
        );
    }

    private void prepareRegistration(
            Festival festival,
            FestivalRegistration festivalRegistration,
            Activity activity,
            Long festivalRegistrationId,
            Long activityId
    ) {
            when(festival.getId()).thenReturn(1L);
            when(festivalRegistration.getFestival()).thenReturn(festival);
        Participant participant = mock(Participant.class);
        when(festivalRegistration.getParticipant()).thenReturn(participant);
        when(participant.getId()).thenReturn(15L);
        when(activity.getFestival()).thenReturn(festival);
        when(festivalRegistrationRepo.findById(festivalRegistrationId))
                .thenReturn(Optional.of(festivalRegistration));
        when(activityRepo.findByIdForUpdate(activityId)).thenReturn(Optional.of(activity));
    }
}
