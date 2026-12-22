package com.example.demo.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.demo.service.JwtService;
import org.springframework.http.MediaType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:reservations;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
@AutoConfigureMockMvc
class ReservationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long roomId;
    private Long reservationId;

    private static final String USER_EMAIL  = "etudiant@smartcampus.ma";
    private static final String OTHER_EMAIL = "autre@smartcampus.ma";

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM reservations");
        jdbcTemplate.update("DELETE FROM room_equipment");
        jdbcTemplate.update("DELETE FROM rooms");

        jdbcTemplate.update("INSERT INTO rooms (name, capacity) VALUES (?, ?)", "Salle Test", 20);
        roomId = jdbcTemplate.queryForObject("SELECT id FROM rooms WHERE name = 'Salle Test'", Long.class);

        jdbcTemplate.update(
                "INSERT INTO reservations (user_email, room_id, date, time_slot) VALUES (?, ?, CAST(? AS DATE), ?)",
                USER_EMAIL, roomId, "2026-12-01", "09:00-11:00"
        );
        reservationId = jdbcTemplate.queryForObject(
                "SELECT id FROM reservations WHERE user_email = ?", Long.class, USER_EMAIL
        );
    }

    @Test
    void returnsOnlyReservationsOfAuthenticatedUser() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO reservations (user_email, room_id, date, time_slot) VALUES (?, ?, CAST(? AS DATE), ?)",
                OTHER_EMAIL, roomId, "2026-12-02", "14:00-16:00"
        );

        mockMvc.perform(get("/api/reservations")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].roomName").value("Salle Test"))
                .andExpect(jsonPath("$[0].roomCapacity").value(20))
                .andExpect(jsonPath("$[0].date").value("2026-12-01"))
                .andExpect(jsonPath("$[0].timeSlot").value("09:00-11:00"));
    }

    @Test
    void rejectsReservationListWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/api/reservations"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void returnsOwnReservationDetailsById() throws Exception {
        mockMvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(reservationId))
                .andExpect(jsonPath("$.roomName").value("Salle Test"))
                .andExpect(jsonPath("$.roomCapacity").value(20))
                .andExpect(jsonPath("$.date").value("2026-12-01"))
                .andExpect(jsonPath("$.timeSlot").value("09:00-11:00"));
    }

    @Test
    void forbidsViewingAnotherUsersReservationById() throws Exception {
        mockMvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + jwtService.generateToken(OTHER_EMAIL)))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsNotFoundWhenViewingNonExistentReservation() throws Exception {
        mockMvc.perform(get("/api/reservations/99999")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancelsOwnReservationSuccessfully() throws Exception {
        mockMvc.perform(delete("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/reservations")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void forbidsCancellingAnotherUsersReservation() throws Exception {
        mockMvc.perform(delete("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + jwtService.generateToken(OTHER_EMAIL)))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsNotFoundWhenCancellingNonExistentReservation() throws Exception {
        mockMvc.perform(delete("/api/reservations/99999")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsCancelWithoutAuthentication() throws Exception {
        mockMvc.perform(delete("/api/reservations/" + reservationId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createsAReservationForTheAuthenticatedUser() throws Exception {
        mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roomId\":" + roomId + ",\"date\":\"2030-03-12\",\"timeSlot\":\"10h00-12h00\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.roomName").value("Salle Test"))
                .andExpect(jsonPath("$.timeSlot").value("10:00-12:00"))
                .andExpect(jsonPath("$.date").value("2030-03-12"));

        mockMvc.perform(get("/api/reservations")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void rejectsOverlappingReservationOnTheSameRoom() throws Exception {
        mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + jwtService.generateToken(OTHER_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roomId\":" + roomId + ",\"date\":\"2030-03-12\",\"timeSlot\":\"10:00-12:00\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roomId\":" + roomId + ",\"date\":\"2030-03-12\",\"timeSlot\":\"11:00-13:00\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsPastDateAndUnreadableSlot() throws Exception {
        mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roomId\":" + roomId + ",\"date\":\"2020-01-01\",\"timeSlot\":\"10:00-12:00\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/reservations")
                        .header("Authorization", "Bearer " + jwtService.generateToken(USER_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roomId\":" + roomId + ",\"date\":\"2030-03-12\",\"timeSlot\":\"le matin\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsReservationCreationWithoutAuthentication() throws Exception {
        mockMvc.perform(post("/api/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roomId\":" + roomId + ",\"date\":\"2030-03-12\",\"timeSlot\":\"10:00-12:00\"}"))
                .andExpect(status().isUnauthorized());
    }
}
