package com.example.demo.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.demo.service.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:rooms;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
@AutoConfigureMockMvc
class RoomControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void listsRoomsAndTheirEquipmentFromTheDatabase() throws Exception {
        jdbcTemplate.update(
                "INSERT INTO rooms (name, capacity) VALUES (?, ?)",
                "Salle de test persistée",
                42
        );
        Long roomId = jdbcTemplate.queryForObject(
                "SELECT id FROM rooms WHERE name = ?",
                Long.class,
                "Salle de test persistée"
        );
        jdbcTemplate.update(
                "INSERT INTO room_equipment (room_id, equipment) VALUES (?, ?)",
                roomId,
                "Écran de test"
        );

        mockMvc.perform(get("/api/rooms")
                        .header("Authorization", "Bearer " + jwtService.generateToken("etudiant@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name == 'Salle de test persistée')].capacity").value(42))
                .andExpect(jsonPath("$[?(@.name == 'Salle de test persistée')].equipment[0]")
                        .value("Écran de test"));
    }

    @Test
    void rejectsRoomListRequestsWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/api/rooms"))
                .andExpect(status().isUnauthorized());
    }
}
