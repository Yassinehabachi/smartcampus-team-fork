package com.example.demo.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.demo.assistant.AssistantActionFailedException;
import com.example.demo.assistant.AssistantActionNotFoundException;
import com.example.demo.assistant.AssistantActionService;
import com.example.demo.assistant.dto.PendingAction;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;

/**
 * Concurrence réelle, sur PostgreSQL (et non sur H2) : deux confirmations simultanées ne doivent
 * jamais produire deux réservations qui se chevauchent, et une proposition ne peut être confirmée
 * qu'une seule fois.
 *
 * PostgreSQL est démarré par le test lui-même (embedded-postgres) : aucune installation requise.
 */
@SpringBootTest(properties = {
        "spring.sql.init.mode=always",
        "assistant.rate-limit.requests=1000"
})
class ConcurrentBookingPostgresTest {

    private static final int THREADS = 8;
    private static final int ROUNDS = 5;

    private static final EmbeddedPostgres POSTGRES;
    private static final String JDBC_URL;

    static {
        try {
            POSTGRES = EmbeddedPostgres.builder().setPort(0).start();
            JDBC_URL = POSTGRES.getJdbcUrl("postgres", "postgres");
        } catch (Exception exception) {
            throw new IllegalStateException("PostgreSQL embarqué indisponible", exception);
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> JDBC_URL);
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
    }

    @AfterAll
    static void stopPostgres() throws Exception {
        POSTGRES.close();
    }

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private AssistantActionService actionService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long roomId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM reservations");
        jdbcTemplate.update("DELETE FROM room_equipment");
        jdbcTemplate.update("DELETE FROM rooms");
        jdbcTemplate.update("INSERT INTO rooms (name, capacity) VALUES (?, ?)", "Salle Concurrence", 25);
        roomId = jdbcTemplate.queryForObject("SELECT id FROM rooms WHERE name = 'Salle Concurrence'", Long.class);
    }

    @Test
    void overlappingBookingsFiredTogetherCreateExactlyOneReservation() throws Exception {
        // Tous ces créneaux se chevauchent deux à deux (ils contiennent tous 11:00-11:30) :
        // un seul peut donc être accepté, quel que soit l'ordre d'arrivée.
        List<String> slots = List.of(
                "10:00-12:00", "11:00-13:00", "10:30-12:30", "11:15-12:45",
                "10:45-11:45", "11:00-11:30", "10:00-11:30", "11:00-13:00");

        for (int round = 0; round < ROUNDS; round++) {
            jdbcTemplate.update("DELETE FROM reservations");
            String date = "2030-06-" + (14 + round);
            AtomicInteger created = new AtomicInteger();

            race(THREADS, index -> {
                try {
                    reservationService.createReservation(
                            "etudiant" + index + "@smartcampus.ma", roomId, date, slots.get(index));
                    created.incrementAndGet();
                } catch (ResponseStatusException expected) {
                    // perdant : le créneau vient d'être pris
                }
            });

            Integer rows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM reservations WHERE CAST(date AS VARCHAR) = ?", Integer.class, date);
            assertThat(created.get())
                    .as("réservations acceptées au tour %s (une seule doit réussir)", round)
                    .isEqualTo(1);
            assertThat(rows)
                    .as("lignes réellement en base au tour %s", round)
                    .isEqualTo(1);
        }
    }

    @Test
    void twoUsersConfirmingOverlappingProposalsCannotBothWin() throws Exception {
        String date = "2030-07-01";
        PendingAction first = actionService.proposeReservation("a@smartcampus.ma", roomId, date, "10:00-12:00");
        PendingAction second = actionService.proposeReservation("b@smartcampus.ma", roomId, date, "11:00-13:00");
        AtomicInteger confirmed = new AtomicInteger();

        race(2, index -> {
            try {
                actionService.confirm(index == 0 ? "a@smartcampus.ma" : "b@smartcampus.ma",
                        index == 0 ? first.id() : second.id());
                confirmed.incrementAndGet();
            } catch (AssistantActionFailedException | ResponseStatusException expected) {
                // perdant : le créneau est déjà pris
            }
        });

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservations WHERE CAST(date AS VARCHAR) = ?", Integer.class, date);
        assertThat(confirmed.get()).isEqualTo(1);
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void theSameProposalConfirmedConcurrentlyCreatesOneReservation() throws Exception {
        String date = "2030-08-03";
        PendingAction action = actionService.proposeReservation("c@smartcampus.ma", roomId, date, "14:00-16:00");
        AtomicInteger confirmed = new AtomicInteger();
        AtomicInteger refused = new AtomicInteger();

        race(THREADS, index -> {
            try {
                actionService.confirm("c@smartcampus.ma", action.id());
                confirmed.incrementAndGet();
            } catch (AssistantActionNotFoundException expected) {
                refused.incrementAndGet();
            }
        });

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reservations WHERE CAST(date AS VARCHAR) = ?", Integer.class, date);
        assertThat(confirmed.get()).isEqualTo(1);
        assertThat(refused.get()).isEqualTo(THREADS - 1);
        assertThat(rows).isEqualTo(1);
    }

    /** Lance {@code threads} tâches qui démarrent exactement ensemble (barrière). */
    private void race(int threads, ThrowingIntFunction task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int index = 0; index < threads; index++) {
                int position = index;
                tasks.add(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    task.run(position);
                    return null;
                });
            }
            for (Future<Void> future : pool.invokeAll(tasks)) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @FunctionalInterface
    private interface ThrowingIntFunction {
        void run(int index) throws Exception;
    }
}
