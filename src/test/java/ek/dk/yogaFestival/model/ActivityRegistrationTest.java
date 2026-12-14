package ek.dk.yogaFestival.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ActivityRegistrationTest {

    @Test
    void reservationWaitsForContactBeforeStartingResponseDeadline() {
        ActivityRegistration registration = new ActivityRegistration(
                null,
                null,
                RegistrationStatus.WAITLISTED
        );

        registration.reserveForOffer();

        assertEquals(OfferStatus.AWAITING_CONTACT, registration.getOfferStatus());
        assertNull(registration.getOfferGivenAt());
        assertNull(registration.getResponseDeadline());

        LocalDateTime offeredAt = LocalDateTime.of(2026, 12, 9, 14, 0);
        registration.markOfferAsGiven(offeredAt);

        assertEquals(OfferStatus.AWAITING_RESPONSE, registration.getOfferStatus());
        assertEquals(offeredAt, registration.getOfferGivenAt());
        assertEquals(offeredAt.plusHours(24), registration.getResponseDeadline());
    }

    @Test
    void onlyUnreservedWaitlistedRegistrationsCanBeReserved() {
        ActivityRegistration registration = new ActivityRegistration(
                null,
                null,
                RegistrationStatus.CONFIRMED
        );

        assertThrows(IllegalStateException.class, registration::reserveForOffer);
        assertThrows(IllegalStateException.class, () -> registration.markOfferAsGiven(
                LocalDateTime.of(2026, 12, 9, 14, 0)
        ));
    }

    @Test
    void manualOverrideClearsAnOfferThatHasNotBeenGiven() {
        ActivityRegistration registration = new ActivityRegistration(
                null,
                null,
                RegistrationStatus.WAITLISTED
        );
        registration.reserveForOffer();

        registration.revokeUncontactedOfferForManualOverride();

        assertEquals(OfferStatus.NONE, registration.getOfferStatus());
        assertNull(registration.getOfferGivenAt());
        assertNull(registration.getResponseDeadline());
    }

    @Test
    void manuallyOverridingAnOfferAfterContactIsRejected() {
        ActivityRegistration registration = new ActivityRegistration(
                null,
                null,
                RegistrationStatus.WAITLISTED
        );
        registration.reserveForOffer();
        registration.markOfferAsGiven(LocalDateTime.of(2026, 12, 9, 14, 0));

        assertThrows(IllegalStateException.class, registration::revokeUncontactedOfferForManualOverride);
    }

    @Test
    void acceptingOfferConfirmsRegistrationAndDecliningOrExpiringKeepsWaitlistStatus() {
        ActivityRegistration accepted = offeredRegistration();
        accepted.acceptOffer();
        assertEquals(RegistrationStatus.CONFIRMED, accepted.getStatus());
        assertEquals(OfferStatus.ACCEPTED, accepted.getOfferStatus());

        ActivityRegistration declined = offeredRegistration();
        declined.declineOffer();
        assertEquals(RegistrationStatus.WAITLISTED, declined.getStatus());
        assertEquals(OfferStatus.DECLINED, declined.getOfferStatus());

        ActivityRegistration expired = offeredRegistration();
        expired.expireOffer();
        assertEquals(RegistrationStatus.WAITLISTED, expired.getStatus());
        assertEquals(OfferStatus.EXPIRED, expired.getOfferStatus());
    }

    @Test
    void terminalOfferCannotReceiveAnotherResponse() {
        ActivityRegistration registration = offeredRegistration();
        registration.declineOffer();

        assertThrows(IllegalStateException.class, registration::acceptOffer);
        assertThrows(IllegalStateException.class, registration::declineOffer);
        assertThrows(IllegalStateException.class, registration::expireOffer);
    }

    private ActivityRegistration offeredRegistration() {
        ActivityRegistration registration = new ActivityRegistration(
                null,
                null,
                RegistrationStatus.WAITLISTED
        );
        registration.reserveForOffer();
        registration.markOfferAsGiven(LocalDateTime.of(2026, 12, 9, 14, 0));
        return registration;
    }
}
