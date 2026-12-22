package com.example.demo.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.demo.assistant.dto.ActionResult;
import com.example.demo.assistant.dto.PendingAction;
import com.example.demo.service.ReservationService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Propositions d'action de l'assistant : rien ne s'écrit avant confirmation, et la confirmation
 * revérifie les règles métier, le propriétaire et l'usage unique.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:assistant-actions;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class AssistantActionServiceTest {

    private static final String USER = "etudiant@smartcampus.ma";
    private static final String OTHER = "autre@smartcampus.ma";
    private static final String DATE = "2030-03-12";

    @Autowired
    private AssistantActionService actionService;

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long roomId;
    private Long secondRoomId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM reservations");
        jdbcTemplate.update("DELETE FROM room_equipment");
        jdbcTemplate.update("DELETE FROM rooms");
        jdbcTemplate.update("INSERT INTO rooms (name, capacity) VALUES (?, ?)", "Salle Test", 20);
        jdbcTemplate.update("INSERT INTO rooms (name, capacity) VALUES (?, ?)", "Salle Deux", 40);
        roomId = jdbcTemplate.queryForObject("SELECT id FROM rooms WHERE name = 'Salle Test'", Long.class);
        secondRoomId = jdbcTemplate.queryForObject("SELECT id FROM rooms WHERE name = 'Salle Deux'", Long.class);
    }

    @Test
    void proposingAReservationWritesNothing() {
        PendingAction action = actionService.proposeReservation(USER, roomId, DATE, "10h00-12h00");

        assertThat(action.type()).isEqualTo(PendingAction.TYPE_CREATE);
        assertThat(action.roomName()).isEqualTo("Salle Test");
        assertThat(action.timeSlot()).isEqualTo("10:00-12:00");
        assertThat(action.summary()).contains("Réserver").contains("10:00").contains("12:00");
        assertThat(action.expiresAt()).isNotBlank();
        assertThat(countReservations()).isZero();
    }

    @Test
    void confirmingCreatesTheReservationOnce() {
        PendingAction action = actionService.proposeReservation(USER, roomId, DATE, "10:00-12:00");

        ActionResult result = actionService.confirm(USER, action.id());

        assertThat(result.status()).isEqualTo("confirmed");
        assertThat(result.message()).contains("Réservation confirmée").contains("Salle Test");
        assertThat(countReservations()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT user_email FROM reservations", String.class)).isEqualTo(USER);

        assertThatThrownBy(() -> actionService.confirm(USER, action.id()))
                .isInstanceOf(AssistantActionNotFoundException.class);
        assertThat(countReservations()).isEqualTo(1);
    }

    @Test
    void anotherUserCannotConfirmSomebodyElsesProposal() {
        PendingAction action = actionService.proposeReservation(USER, roomId, DATE, "10:00-12:00");

        assertThatThrownBy(() -> actionService.confirm(OTHER, action.id()))
                .isInstanceOf(AssistantActionNotFoundException.class);
        assertThat(countReservations()).isZero();
    }

    @Test
    void confirmingFailsWhenTheSlotWasTakenInBetween() {
        PendingAction action = actionService.proposeReservation(USER, roomId, DATE, "10:00-12:00");
        jdbcTemplate.update(
                "INSERT INTO reservations (user_email, room_id, date, time_slot) VALUES (?, ?, CAST(? AS DATE), ?)",
                OTHER, roomId, DATE, "11:00-13:00");

        assertThatThrownBy(() -> actionService.confirm(USER, action.id()))
                .isInstanceOf(AssistantActionFailedException.class)
                .hasMessageContaining("déjà réservé");
        assertThat(countReservations()).isEqualTo(1);
    }

    @Test
    void discardingAProposalMakesItUnusable() {
        PendingAction action = actionService.proposeReservation(USER, roomId, DATE, "10:00-12:00");

        actionService.discard(USER, action.id());

        assertThatThrownBy(() -> actionService.confirm(USER, action.id()))
                .isInstanceOf(AssistantActionNotFoundException.class);
    }

    @Test
    void expiredProposalIsRejected() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-22T10:00:00Z"));
        AssistantActionService expiring = new AssistantActionService(reservationService, clock);

        PendingAction action = expiring.proposeReservation(USER, roomId, DATE, "10:00-12:00");
        clock.advance(Duration.ofMinutes(11));

        assertThatThrownBy(() -> expiring.confirm(USER, action.id()))
                .isInstanceOf(AssistantActionNotFoundException.class)
                .hasMessageContaining("expiré");
        assertThat(countReservations()).isZero();
    }

    @Test
    void proposingAReservationRejectsInvalidInput() {
        assertThatThrownBy(() -> actionService.proposeReservation(USER, roomId, "2020-01-01", "10:00-12:00"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("passée");
        assertThatThrownBy(() -> actionService.proposeReservation(USER, 999_999L, DATE, "10:00-12:00"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("introuvable");
        assertThatThrownBy(() -> actionService.proposeReservation(USER, roomId, DATE, "12:00-10:00"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> actionService.proposeReservation(USER, null, DATE, "10:00-12:00"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(countReservations()).isZero();
    }

    @Test
    void cancellationOnlySeesTheOwnersReservations() {
        insertReservation(OTHER, roomId, DATE, "10:00-12:00");

        assertThatThrownBy(() -> actionService.proposeCancellation(USER, DATE, "10:00-12:00", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Aucune de vos réservations");
    }

    @Test
    void cancellingAnOwnReservationDeletesItAfterConfirmation() {
        insertReservation(USER, roomId, DATE, "10:00-12:00");

        PendingAction action = actionService.proposeCancellation(USER, DATE, "10h-12h", null);
        assertThat(action.type()).isEqualTo(PendingAction.TYPE_CANCEL);
        assertThat(action.summary()).contains("Annuler");
        assertThat(countReservations()).isEqualTo(1);

        ActionResult result = actionService.confirm(USER, action.id());

        assertThat(result.message()).contains("Annulation confirmée");
        assertThat(countReservations()).isZero();
    }

    @Test
    void ambiguousCancellationAsksForTheRoom() {
        insertReservation(USER, roomId, DATE, "10:00-12:00");
        insertReservation(USER, secondRoomId, DATE, "10:00-12:00");

        assertThatThrownBy(() -> actionService.proposeCancellation(USER, DATE, "10:00-12:00", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Salle Test")
                .hasMessageContaining("Salle Deux");

        PendingAction action = actionService.proposeCancellation(USER, DATE, "10:00-12:00", secondRoomId);
        assertThat(action.roomName()).isEqualTo("Salle Deux");
    }

    private void insertReservation(String email, Long room, String date, String slot) {
        jdbcTemplate.update(
                "INSERT INTO reservations (user_email, room_id, date, time_slot) VALUES (?, ?, CAST(? AS DATE), ?)",
                email, room, date, slot);
    }

    private int countReservations() {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM reservations", Integer.class);
        return count == null ? 0 : count;
    }

    /** Horloge avancée à la main, pour tester l'expiration sans attendre dix minutes. */
    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
