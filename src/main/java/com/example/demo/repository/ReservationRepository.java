package com.example.demo.repository;

import com.example.demo.dto.ReservationResponse;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class ReservationRepository {

    public record ReservationWithOwner(String ownerEmail, ReservationResponse reservation) {}

    private static final String BASE_SELECT =
            "SELECT r.id, r.user_email, r.room_id, rm.name AS room_name, rm.capacity AS room_capacity, "
                    + "CAST(r.date AS VARCHAR) AS date, r.time_slot "
                    + "FROM reservations r "
                    + "JOIN rooms rm ON rm.id = r.room_id ";

    private static final RowMapper<ReservationResponse> RESPONSE_MAPPER = (rs, rowNum) ->
            new ReservationResponse(
                    rs.getLong("id"),
                    rs.getLong("room_id"),
                    rs.getString("room_name"),
                    rs.getInt("room_capacity"),
                    rs.getString("date"),
                    rs.getString("time_slot")
            );

    private static final RowMapper<ReservationWithOwner> WITH_OWNER_MAPPER = (rs, rowNum) ->
            new ReservationWithOwner(
                    rs.getString("user_email"),
                    RESPONSE_MAPPER.mapRow(rs, rowNum)
            );

    private final JdbcTemplate jdbcTemplate;

    public ReservationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<ReservationResponse> findByUserEmail(String email) {
        return jdbcTemplate.query(
                BASE_SELECT + "WHERE LOWER(r.user_email) = LOWER(?) ORDER BY r.date DESC, r.time_slot",
                RESPONSE_MAPPER,
                email
        );
    }

    public List<ReservationResponse> findByDate(String date) {
        return jdbcTemplate.query(
                BASE_SELECT + "WHERE CAST(r.date AS VARCHAR) = ? ORDER BY r.time_slot, rm.name",
                RESPONSE_MAPPER,
                date
        );
    }

    /** Réservations d'une salle pour une journée : base du contrôle de chevauchement. */
    public List<ReservationResponse> findByRoomAndDate(Long roomId, String date) {
        return jdbcTemplate.query(
                BASE_SELECT + "WHERE r.room_id = ? AND CAST(r.date AS VARCHAR) = ? ORDER BY r.time_slot",
                RESPONSE_MAPPER,
                roomId,
                date
        );
    }

    public List<ReservationResponse> findUpcomingByRoom(Long roomId) {
        return jdbcTemplate.query(
                BASE_SELECT + "WHERE r.room_id = ? AND r.date >= CURRENT_DATE "
                        + "ORDER BY r.date, r.time_slot LIMIT 5",
                RESPONSE_MAPPER,
                roomId
        );
    }

    public Optional<ReservationWithOwner> findById(Long reservationId) {
        List<ReservationWithOwner> results = jdbcTemplate.query(
                BASE_SELECT + "WHERE r.id = ?",
                WITH_OWNER_MAPPER,
                reservationId
        );
        return results.stream().findFirst();
    }

    /** Crée une réservation et renvoie son identifiant généré. */
    public Long insert(String userEmail, Long roomId, String date, String timeSlot) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            // Colonne explicite : sur PostgreSQL, RETURN_GENERATED_KEYS renvoie toute la ligne
            // et KeyHolder.getKey() échoue ; H2 ne le montre pas, PostgreSQL si.
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO reservations (user_email, room_id, date, time_slot) VALUES (?, ?, CAST(? AS DATE), ?)",
                    new String[] {"id"}
            );
            statement.setString(1, userEmail);
            statement.setLong(2, roomId);
            statement.setString(3, date);
            statement.setString(4, timeSlot);
            return statement;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("La réservation n'a pas pu être enregistrée.");
        }
        return key.longValue();
    }

    public void deleteById(Long reservationId) {
        jdbcTemplate.update("DELETE FROM reservations WHERE id = ?", reservationId);
    }
}
