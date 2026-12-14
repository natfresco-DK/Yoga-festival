package ek.dk.yogaFestival.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "activity_registrations")
public class ActivityRegistration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "festival_registration_id", nullable = false)
    private FestivalRegistration festivalRegistration;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "activity_id", nullable = false)
    private Activity activity;

    @Column(nullable = false)
    private LocalDateTime registrationDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private RegistrationStatus status;

    @Enumerated(EnumType.STRING)
    @Column(length = 24)
    private OfferStatus offerStatus = OfferStatus.NONE;

    private LocalDateTime offerGivenAt;

    private LocalDateTime responseDeadline;

    protected ActivityRegistration() {
    }

    public ActivityRegistration(FestivalRegistration festivalRegistration, Activity activity) {
        this(festivalRegistration, activity, RegistrationStatus.CONFIRMED);
    }

    public ActivityRegistration(
            FestivalRegistration festivalRegistration,
            Activity activity,
            RegistrationStatus status
    ) {
        this.festivalRegistration = festivalRegistration;
        this.activity = activity;
        this.registrationDate = LocalDateTime.now();
        this.status = status;
    }

    public Long getId() {
        return id;
    }

    public FestivalRegistration getFestivalRegistration() {
        return festivalRegistration;
    }

    public Activity getActivity() {
        return activity;
    }

    public LocalDateTime getRegistrationDate() {
        return registrationDate;
    }

    public RegistrationStatus getStatus() {
        return status;
    }

    public OfferStatus getOfferStatus() {
        return offerStatus == null ? OfferStatus.NONE : offerStatus;
    }

    public LocalDateTime getOfferGivenAt() {
        return offerGivenAt;
    }

    public LocalDateTime getResponseDeadline() {
        return responseDeadline;
    }

    public void setStatus(RegistrationStatus status) {
        this.status = status;
    }

    public void reserveForOffer() {
        if (status != RegistrationStatus.WAITLISTED || getOfferStatus() != OfferStatus.NONE) {
            throw new IllegalStateException("Only an unreserved waitlisted registration can be reserved");
        }
        offerStatus = OfferStatus.AWAITING_CONTACT;
    }

    public void markOfferAsGiven(LocalDateTime offeredAt) {
        if (status != RegistrationStatus.WAITLISTED || getOfferStatus() != OfferStatus.AWAITING_CONTACT) {
            throw new IllegalStateException("Only a reservation awaiting contact can be marked as offered");
        }
        if (offeredAt == null) {
            throw new IllegalArgumentException("Offer time is required");
        }
        offerGivenAt = offeredAt;
        responseDeadline = offeredAt.plusHours(24);
        offerStatus = OfferStatus.AWAITING_RESPONSE;
    }

    public void revokeUncontactedOfferForManualOverride() {
        if (status != RegistrationStatus.WAITLISTED || getOfferStatus() != OfferStatus.AWAITING_CONTACT) {
            throw new IllegalStateException("Only an offer awaiting contact can be manually overridden");
        }
        clearUncontactedOffer();
    }

    public void acceptOffer() {
        requireAwaitingResponse();
        status = RegistrationStatus.CONFIRMED;
        offerStatus = OfferStatus.ACCEPTED;
    }

    public void declineOffer() {
        requireAwaitingResponse();
        offerStatus = OfferStatus.DECLINED;
    }

    public void expireOffer() {
        requireAwaitingResponse();
        offerStatus = OfferStatus.EXPIRED;
    }

    public void releaseUncontactedOfferForManualHandling() {
        if (status != RegistrationStatus.WAITLISTED || getOfferStatus() != OfferStatus.AWAITING_CONTACT) {
            throw new IllegalStateException("Only an offer awaiting contact can be released for manual handling");
        }
        clearUncontactedOffer();
    }

    private void requireAwaitingResponse() {
        if (status != RegistrationStatus.WAITLISTED || getOfferStatus() != OfferStatus.AWAITING_RESPONSE) {
            throw new IllegalStateException("Only an active offer can receive a response");
        }
    }

    private void clearUncontactedOffer() {
        offerStatus = OfferStatus.NONE;
        offerGivenAt = null;
        responseDeadline = null;
    }
}
