package ek.dk.yogaFestival.controller;

import ek.dk.yogaFestival.dto.ActivityRegistrationRequest;
import ek.dk.yogaFestival.model.Activity;
import ek.dk.yogaFestival.model.ActivityRegistration;
import ek.dk.yogaFestival.model.RegistrationStatus;
import ek.dk.yogaFestival.service.ActivityRegistrationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ActivityRegistrationControllerTest {

    @Mock
    private ActivityRegistrationService registrationService;

    @InjectMocks
    private ActivityRegistrationController registrationController;

    @Test
    void registrationResponseDistinguishesConfirmedAndWaitlistedStatuses() {
        Activity activity = mock(Activity.class);
        when(activity.getId()).thenReturn(10L);

        ActivityRegistration confirmed = mock(ActivityRegistration.class);
        when(confirmed.getId()).thenReturn(1L);
        when(confirmed.getActivity()).thenReturn(activity);
        when(confirmed.getStatus()).thenReturn(RegistrationStatus.CONFIRMED);

        ActivityRegistration waitlisted = mock(ActivityRegistration.class);
        when(waitlisted.getId()).thenReturn(2L);
        when(waitlisted.getActivity()).thenReturn(activity);
        when(waitlisted.getStatus()).thenReturn(RegistrationStatus.WAITLISTED);

        when(registrationService.register(any(ActivityRegistrationRequest.class)))
                .thenReturn(List.of(confirmed, waitlisted));

        var response = registrationController.register(
                new ActivityRegistrationRequest(5L, List.of(10L, 11L))
        );

        assertEquals(
                List.of("CONFIRMED", "WAITLISTED"),
                response.stream().map(ActivityRegistrationController.ActivityRegistrationDto::status).toList()
        );
    }
}
