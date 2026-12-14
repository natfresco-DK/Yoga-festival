package ek.dk.yogaFestival.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OfferExpiryScheduler {

    private final ActivityRegistrationService registrationService;

    public OfferExpiryScheduler(ActivityRegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    @Scheduled(fixedDelayString = "${offers.expiration.poll-interval-ms:60000}")
    public void processOfferDeadlines() {
        registrationService.processOfferDeadlines();
    }
}
