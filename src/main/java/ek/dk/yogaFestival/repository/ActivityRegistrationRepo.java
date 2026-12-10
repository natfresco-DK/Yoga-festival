package ek.dk.yogaFestival.repository;

import ek.dk.yogaFestival.model.ActivityRegistration;
import ek.dk.yogaFestival.model.OfferStatus;
import ek.dk.yogaFestival.model.RegistrationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ActivityRegistrationRepo extends JpaRepository<ActivityRegistration, Long> {
    boolean existsByFestivalRegistration_Participant_IdAndActivity_IdAndStatusIn(
            Long participantId,
            Long activityId,
            List<RegistrationStatus> statuses
    );

    long countByActivityIdAndStatus(
            Long activityId,
            RegistrationStatus status
    );

    long countByActivityIdAndOfferStatusIn(
            Long activityId,
            List<OfferStatus> offerStatuses
    );

    List<ActivityRegistration> findAllByActivity_IdAndStatusOrderByFestivalRegistration_Participant_NameAsc(
            Long activityId,
            RegistrationStatus status
    );

    List<ActivityRegistration> findAllByActivity_IdAndStatusOrderByRegistrationDateAscIdAsc(
            Long activityId,
            RegistrationStatus status
    );
}
