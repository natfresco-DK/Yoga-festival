package ek.dk.yogaFestival.controller;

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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.mock.web.MockHttpSession;

import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:activity-participant-security;DB_CLOSE_DELAY=-1;NON_KEYWORDS=YEAR",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
@AutoConfigureMockMvc
class ActivityParticipantSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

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
    void anonymousUserCannotAccessActivitiesPage() throws Exception {
        mockMvc.perform(get("/activities"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    void publicPagesDoNotShowLinksToAdminPages() throws Exception {
        mockMvc.perform(get("/registration"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("href=\"/activities\"")
                )))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("href=\"/organizer\"")
                )));

        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("href=\"/activities\"")
                )))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("href=\"/organizer\"")
                )));
    }

    @Test
    void adminRemainsLoggedInAndSeesAdminNavigationOnRegistrationPage() throws Exception {
        mockMvc.perform(get("/registration").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/activities\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/organizer\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("action=\"/api/logout\"")));
    }

    @Test
    void anonymousUserCannotCancelRegistration() throws Exception {
        mockMvc.perform(post("/api/activities/1/participants/1/cancel").with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void nonAdminCannotCancelRegistration() throws Exception {
        mockMvc.perform(post("/api/activities/1/participants/1/cancel")
                        .with(user("participant").roles("USER"))
                        .with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousUserCannotMarkOfferAsGiven() throws Exception {
        mockMvc.perform(post("/api/activities/1/participants/1/offer-given").with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void nonAdminCannotMarkOfferAsGiven() throws Exception {
        mockMvc.perform(post("/api/activities/1/participants/1/offer-given")
                        .with(user("participant").roles("USER"))
                        .with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void organizerPageExposesCsrfTokenForCancellationRequests() throws Exception {
        mockMvc.perform(get("/organizer").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")));
    }

    @Test
    void organizerPageRendersAccessibleConfirmationModalForActions() throws Exception {
        mockMvc.perform(get("/organizer").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "<dialog id=\"organizer-confirmation-dialog\""
                )))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "aria-labelledby=\"organizer-confirmation-heading\""
                )))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "id=\"organizer-confirmation-cancel\""
                )))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "id=\"organizer-confirmation-accept\""
                )));
    }

    @Test
    void adminCanCreateActivityUsingSpaCsrfRequestParameter() throws Exception {
        Festival festival = festivalRepo.save(new Festival("Activity Creation Festival", 2026));
        MvcResult activitiesPage = mockMvc.perform(get("/activities").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andReturn();
        Matcher csrfTokenMatcher = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"")
                .matcher(activitiesPage.getResponse().getContentAsString());
        assertTrue(csrfTokenMatcher.find());

        mockMvc.perform(post("/api/activities")
                        .with(user("admin").roles("ADMIN"))
                        .session((MockHttpSession) activitiesPage.getRequest().getSession(false))
                        .param("_csrf", csrfTokenMatcher.group(1))
                        .contentType("application/json")
                        .content("""
                                {
                                  "name": "CSRF test activity",
                                  "description": "Activity creation security test",
                                  "instructor": "Instructor",
                                  "room": "Room 1",
                                  "itemsToBring": null,
                                  "startTime": "2026-12-11T09:00:00",
                                  "endTime": "2026-12-11T10:00:00",
                                  "capacity": 13,
                                  "festivalId": %d
                                }
                                """.formatted(festival.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("CSRF test activity"));
    }

    @Test
    void adminCanCancelAndSeeCancelledParticipant() throws Exception {
        Festival festival = festivalRepo.save(new Festival("Security Festival", 2026));
        Participant participant = participantRepo.save(new Participant(
                "Admin cancellation test",
                "admin-cancellation@example.com",
                null
        ));
        FestivalRegistration festivalRegistration =
                festivalRegistrationRepo.save(new FestivalRegistration(participant, festival));
        Activity activity = new Activity(
                null,
                "Admin cancellation yoga",
                "Security check",
                "Instructor",
                "Room 1",
                LocalDateTime.of(2026, 6, 1, 9, 0),
                LocalDateTime.of(2026, 6, 1, 10, 0),
                1,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);
        ActivityRegistration registration = activityRegistrationRepo.save(
                new ActivityRegistration(festivalRegistration, activity, RegistrationStatus.CONFIRMED)
        );

        MvcResult organizerPage = mockMvc.perform(get("/organizer").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andReturn();
        Matcher csrfTokenMatcher = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"")
                .matcher(organizerPage.getResponse().getContentAsString());
        assertTrue(csrfTokenMatcher.find());

        mockMvc.perform(post("/api/activities/{activityId}/participants/{registrationId}/cancel",
                        activity.getId(), registration.getId())
                        .with(user("admin").roles("ADMIN"))
                        .session((MockHttpSession) organizerPage.getRequest().getSession(false))
                        .param("_csrf", csrfTokenMatcher.group(1)))
                .andExpect(status().isOk());

        assertEquals(
                RegistrationStatus.CANCELLED,
                activityRegistrationRepo.findById(registration.getId()).orElseThrow().getStatus()
        );
        mockMvc.perform(get("/api/activities/{activityId}/cancelled-participants", activity.getId())
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].registrationId").value(registration.getId()))
                .andExpect(jsonPath("$[0].status").value("CANCELLED"))
                .andExpect(jsonPath("$[0].name").value("Admin cancellation test"));
    }

    @Test
    void adminCanManuallyReserveAndConfirmOnlyAfterAcceptance() throws Exception {
        Festival festival = festivalRepo.save(new Festival("Manual reservation API festival", 2026));
        Participant participant = participantRepo.save(new Participant(
                "Manual reservation test",
                "manual-reservation@example.com",
                null
        ));
        FestivalRegistration festivalRegistration =
                festivalRegistrationRepo.save(new FestivalRegistration(participant, festival));
        Activity activity = new Activity(
                null,
                "Manual reservation yoga",
                "Manual reservation API check",
                "Instructor",
                "Room 1",
                LocalDateTime.now().plusHours(12),
                LocalDateTime.now().plusHours(13),
                1,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);
        ActivityRegistration waitlisted = activityRegistrationRepo.save(new ActivityRegistration(
                festivalRegistration, activity, RegistrationStatus.WAITLISTED
        ));

        mockMvc.perform(post("/api/activities/{activityId}/waitlist/{registrationId}/manual-reserve",
                        activity.getId(), waitlisted.getId())
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isOk());

        assertEquals(RegistrationStatus.MANUAL_RESERVED,
                activityRegistrationRepo.findById(waitlisted.getId()).orElseThrow().getStatus());
        mockMvc.perform(get("/api/activities/{activityId}/manual-reservations", activity.getId())
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("MANUAL_RESERVED"))
                .andExpect(jsonPath("$[0].name").value("Manual reservation test"));

        mockMvc.perform(post("/api/activities/{activityId}/manual-reservations/{registrationId}/accept",
                        activity.getId(), waitlisted.getId())
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isOk());

        assertEquals(RegistrationStatus.CONFIRMED,
                activityRegistrationRepo.findById(waitlisted.getId()).orElseThrow().getStatus());
    }

    @Test
    void adminCanMarkReservedOfferAsGivenAndStarts24HourDeadline() throws Exception {
        Festival festival = festivalRepo.save(new Festival("Offer Security Festival", 2026));
        Participant participant = participantRepo.save(new Participant(
                "Offer contact test",
                "offer-contact@example.com",
                "+45 12 34 56 78"
        ));
        FestivalRegistration festivalRegistration =
                festivalRegistrationRepo.save(new FestivalRegistration(participant, festival));
        Activity activity = new Activity(
                null,
                "Offer contact yoga",
                "Offer security check",
                "Instructor",
                "Room 1",
                LocalDateTime.now().plusDays(2),
                LocalDateTime.now().plusDays(2).plusHours(1),
                1,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);
        ActivityRegistration registration = new ActivityRegistration(
                festivalRegistration,
                activity,
                RegistrationStatus.WAITLISTED
        );
        registration.reserveForOffer();
        registration = activityRegistrationRepo.save(registration);

        mockMvc.perform(get("/api/activities/{activityId}/waitlist", activity.getId())
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].offerStatus").value("AWAITING_CONTACT"))
                .andExpect(jsonPath("$[0].offerGivenAt").doesNotExist())
                .andExpect(jsonPath("$[0].responseDeadline").doesNotExist());

        mockMvc.perform(post("/api/activities/{activityId}/participants/{registrationId}/offer-given",
                        activity.getId(), registration.getId())
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isNoContent());

        ActivityRegistration updated = activityRegistrationRepo.findById(registration.getId()).orElseThrow();
        assertEquals(OfferStatus.AWAITING_RESPONSE, updated.getOfferStatus());
        assertTrue(updated.getOfferGivenAt().isBefore(LocalDateTime.now().plusSeconds(1)));
        assertEquals(updated.getOfferGivenAt().plusHours(24), updated.getResponseDeadline());

        mockMvc.perform(get("/api/activities/{activityId}/waitlist", activity.getId())
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Offer contact test"))
                .andExpect(jsonPath("$[0].email").value("offer-contact@example.com"))
                .andExpect(jsonPath("$[0].phoneNumber").value("+45 12 34 56 78"))
                .andExpect(jsonPath("$[0].offerStatus").value("AWAITING_RESPONSE"))
                .andExpect(jsonPath("$[0].offerGivenAt").exists())
                .andExpect(jsonPath("$[0].responseDeadline").exists());
    }

    @Test
    void cannotMarkUnreservedWaitlistEntryAsOffered() throws Exception {
        Festival festival = festivalRepo.save(new Festival("Unreserved Offer Festival", 2026));
        Participant participant = participantRepo.save(new Participant(
                "Unreserved offer test",
                "unreserved-offer@example.com",
                null
        ));
        FestivalRegistration festivalRegistration =
                festivalRegistrationRepo.save(new FestivalRegistration(participant, festival));
        Activity activity = new Activity(
                null,
                "Unreserved offer yoga",
                "Offer state check",
                "Instructor",
                "Room 1",
                LocalDateTime.now().plusDays(2),
                LocalDateTime.now().plusDays(2).plusHours(1),
                1,
                null
        );
        activity.setFestival(festival);
        activity = activityRepo.save(activity);
        ActivityRegistration registration = activityRegistrationRepo.save(
                new ActivityRegistration(festivalRegistration, activity, RegistrationStatus.WAITLISTED)
        );

        mockMvc.perform(post("/api/activities/{activityId}/participants/{registrationId}/offer-given",
                        activity.getId(), registration.getId())
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isBadRequest());

        ActivityRegistration unchanged = activityRegistrationRepo.findById(registration.getId()).orElseThrow();
        assertEquals(OfferStatus.NONE, unchanged.getOfferStatus());
        assertNull(unchanged.getOfferGivenAt());
        assertNull(unchanged.getResponseDeadline());
    }
}
