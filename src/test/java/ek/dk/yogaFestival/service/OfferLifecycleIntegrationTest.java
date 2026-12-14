package ek.dk.yogaFestival.service;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:offer-lifecycle;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000;NON_KEYWORDS=YEAR",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false",
        "offers.expiration.poll-interval-ms=3600000"
})
@Import(OfferLifecycleIntegrationTest.TestClockConfiguration.class)
@AutoConfigureMockMvc
class OfferLifecycleIntegrationTest {

    private static final Instant INITIAL_INSTANT = Instant.parse("2026-06-01T10:00:00Z");

    @Autowired
    private MutableClock clock;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ActivityRegistrationService registrationService;

    @Autowired
    private ActivityRegistrationRepo registrationRepo;

    @Autowired
    private ActivityRepo activityRepo;

    @Autowired
    private FestivalRegistrationRepo festivalRegistrationRepo;

    @Autowired
    private FestivalRepo festivalRepo;

    @Autowired
    private ParticipantRepo participantRepo;

    @BeforeEach
    void resetClock() {
        clock.setInstant(INITIAL_INSTANT);
    }

    @Test
    void expirationReleasesReservationAndPreparesNextParticipantIdempotently() {
        Activity activity = createActivity(1);
        List<ActivityRegistration> registrations = createWaitlist(activity, 2);
        startOffer(registrations.getFirst(), LocalDateTime.now(clock).minusHours(24));

        assertEquals(1, registrationService.processOfferDeadlines());

        ActivityRegistration expired = reload(registrations.getFirst());
        ActivityRegistration next = reload(registrations.get(1));
        assertEquals(OfferStatus.EXPIRED, expired.getOfferStatus());
        assertEquals(RegistrationStatus.WAITLISTED, expired.getStatus());
        assertEquals(OfferStatus.AWAITING_CONTACT, next.getOfferStatus());
        assertNull(next.getResponseDeadline());
        assertEquals(1L, registrationRepo.countByActivityIdAndOfferStatusIn(
                activity.getId(),
                List.of(OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
        ));

        assertEquals(0, registrationService.processOfferDeadlines());
        assertEquals(OfferStatus.AWAITING_CONTACT, reload(registrations.get(1)).getOfferStatus());
    }

    @Test
    void timelyAcceptanceConfirmsParticipantAndDeclinePreparesNextContact() {
        Activity acceptActivity = createActivity(2);
        ActivityRegistration accepted = createWaitlist(acceptActivity, 1).getFirst();
        startOffer(accepted, LocalDateTime.now(clock));

        assertTrue(registrationService.acceptOffer(acceptActivity.getId(), accepted.getId()));
        assertEquals(RegistrationStatus.CONFIRMED, reload(accepted).getStatus());
        assertEquals(OfferStatus.ACCEPTED, reload(accepted).getOfferStatus());
        assertEquals(1L, registrationRepo.countByActivityIdAndStatus(
                acceptActivity.getId(),
                RegistrationStatus.CONFIRMED
        ));

        Activity declineActivity = createActivity(2);
        List<ActivityRegistration> declineRegistrations = createWaitlist(declineActivity, 2);
        startOffer(declineRegistrations.getFirst(), LocalDateTime.now(clock));

        assertTrue(registrationService.declineOffer(
                declineActivity.getId(),
                declineRegistrations.getFirst().getId()
        ));
        assertEquals(OfferStatus.DECLINED, reload(declineRegistrations.getFirst()).getOfferStatus());
        assertEquals(OfferStatus.AWAITING_CONTACT, reload(declineRegistrations.get(1)).getOfferStatus());
        assertNull(reload(declineRegistrations.get(1)).getResponseDeadline());
    }

    @Test
    void lateAcceptanceExpiresOfferAndCannotConfirmIt() {
        Activity activity = createActivity(2);
        List<ActivityRegistration> registrations = createWaitlist(activity, 2);
        startOffer(registrations.getFirst(), LocalDateTime.now(clock).minusHours(24));

        assertFalse(registrationService.acceptOffer(activity.getId(), registrations.getFirst().getId()));

        assertEquals(OfferStatus.EXPIRED, reload(registrations.getFirst()).getOfferStatus());
        assertEquals(RegistrationStatus.WAITLISTED, reload(registrations.getFirst()).getStatus());
        assertEquals(OfferStatus.AWAITING_CONTACT, reload(registrations.get(1)).getOfferStatus());
    }

    @Test
    void declinedOfferWithin24HoursLeavesNextPlaceForManualHandling() {
        Activity activity = createActivity(1);
        activity.setStartTime(LocalDateTime.now(clock).plusHours(23));
        activityRepo.save(activity);
        List<ActivityRegistration> registrations = createWaitlist(activity, 2);
        startOffer(registrations.getFirst(), LocalDateTime.now(clock));

        assertTrue(registrationService.declineOffer(activity.getId(), registrations.getFirst().getId()));

        assertEquals(OfferStatus.DECLINED, reload(registrations.getFirst()).getOfferStatus());
        assertEquals(OfferStatus.NONE, reload(registrations.get(1)).getOfferStatus());
        assertEquals(RegistrationStatus.WAITLISTED, reload(registrations.get(1)).getStatus());
        registrationService.manuallyReserveWaitlistedPlace(activity.getId(), registrations.get(1).getId());
        assertEquals(RegistrationStatus.MANUAL_RESERVED, reload(registrations.get(1)).getStatus());
    }

    @Test
    void anUncontactedReservationBecomesManualWhenTheActivityIsWithin24Hours() {
        Activity activity = createActivity(1);
        activity.setStartTime(LocalDateTime.now(clock).plusHours(23));
        activityRepo.save(activity);
        ActivityRegistration registration = createWaitlist(activity, 1).getFirst();
        registration.reserveForOffer();
        registrationRepo.save(registration);

        assertFalse(registrationService.markOfferAsGiven(activity.getId(), registration.getId()));

        ActivityRegistration released = reload(registration);
        assertEquals(OfferStatus.NONE, released.getOfferStatus());
        assertNull(released.getOfferGivenAt());
        assertNull(released.getResponseDeadline());
    }

    @Test
    void adminCanAcceptAnOfferAndSeeItInOfferHistory() throws Exception {
        Activity activity = createActivity(1);
        ActivityRegistration registration = createWaitlist(activity, 1).getFirst();
        startOffer(registration, LocalDateTime.now(clock));

        mockMvc.perform(post(
                        "/api/activities/{activityId}/participants/{registrationId}/offer/accept",
                        activity.getId(),
                        registration.getId()
                )
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/activities/{activityId}/offers/history", activity.getId())
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].offerStatus").value("ACCEPTED"))
                .andExpect(jsonPath("$[0].name").value("Offer participant 0"));
    }

    @Test
    void simultaneousAcceptanceAtDeadlineAndExpiryCannotDoubleBook() throws Exception {
        Activity activity = createActivity(1);
        List<ActivityRegistration> registrations = createWaitlist(activity, 2);
        startOffer(registrations.getFirst(), LocalDateTime.now(clock));
        clock.setInstant(INITIAL_INSTANT.plusSeconds(24 * 60 * 60));
        CyclicBarrier barrier = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var accept = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return registrationService.acceptOffer(activity.getId(), registrations.getFirst().getId());
            });
            var expire = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return registrationService.processOfferDeadlines();
            });

            assertFalse(accept.get(10, TimeUnit.SECONDS));
            expire.get(10, TimeUnit.SECONDS);
        }

        assertEquals(OfferStatus.EXPIRED, reload(registrations.getFirst()).getOfferStatus());
        assertEquals(RegistrationStatus.WAITLISTED, reload(registrations.getFirst()).getStatus());
        assertEquals(OfferStatus.AWAITING_CONTACT, reload(registrations.get(1)).getOfferStatus());
        assertTrue(registrationRepo.countByActivityIdAndStatus(activity.getId(), RegistrationStatus.CONFIRMED)
                + registrationRepo.countByActivityIdAndOfferStatusIn(
                        activity.getId(),
                        List.of(OfferStatus.AWAITING_CONTACT, OfferStatus.AWAITING_RESPONSE)
                ) <= activity.getCapacity());
    }

    private Activity createActivity(int capacity) {
        Festival festival = festivalRepo.save(new Festival("Offer lifecycle " + UUID.randomUUID(), 2026));
        Activity activity = new Activity(
                null,
                "Offer lifecycle " + UUID.randomUUID(),
                "Test activity",
                "Instructor",
                "Room",
                LocalDateTime.now(clock).plusDays(2),
                LocalDateTime.now(clock).plusDays(2).plusHours(1),
                capacity,
                null
        );
        activity.setFestival(festival);
        return activityRepo.save(activity);
    }

    private List<ActivityRegistration> createWaitlist(Activity activity, int count) {
        List<ActivityRegistration> registrations = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            String suffix = UUID.randomUUID().toString();
            Participant participant = participantRepo.save(new Participant(
                    "Offer participant " + index,
                    suffix + "@example.com",
                    null
            ));
            FestivalRegistration festivalRegistration = festivalRegistrationRepo.save(
                    new FestivalRegistration(participant, activity.getFestival())
            );
            registrations.add(registrationRepo.save(new ActivityRegistration(
                    festivalRegistration,
                    activity,
                    RegistrationStatus.WAITLISTED
            )));
        }
        return registrations;
    }

    private void startOffer(ActivityRegistration registration, LocalDateTime offeredAt) {
        registration.reserveForOffer();
        registration.markOfferAsGiven(offeredAt);
        registrationRepo.save(registration);
    }

    private ActivityRegistration reload(ActivityRegistration registration) {
        return registrationRepo.findById(registration.getId()).orElseThrow();
    }

    @TestConfiguration
    static class TestClockConfiguration {
        @Bean
        @Primary
        MutableClock offerTestClock() {
            return new MutableClock(INITIAL_INSTANT);
        }
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> instant;
        private final ZoneId zone;

        MutableClock(Instant initialInstant) {
            this(new AtomicReference<>(initialInstant), ZoneOffset.UTC);
        }

        private MutableClock(AtomicReference<Instant> instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        void setInstant(Instant value) {
            instant.set(value);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant.get();
        }
    }
}
