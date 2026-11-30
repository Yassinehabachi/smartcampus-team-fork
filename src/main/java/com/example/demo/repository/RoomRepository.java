package com.example.demo.repository;

import com.example.demo.entity.Room;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

@Repository
public class RoomRepository {

    private final JdbcTemplate jdbcTemplate;

    public RoomRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Room> findAll() {
        List<Room> rooms = jdbcTemplate.query(
                "SELECT id, name, capacity FROM rooms ORDER BY name",
                (resultSet, rowNumber) -> new Room(
                        resultSet.getLong("id"),
                        resultSet.getString("name"),
                        resultSet.getInt("capacity")
                )
        );
        if (rooms.isEmpty()) {
            return rooms;
        }

        String placeholders = rooms.stream().map(room -> "?").collect(Collectors.joining(", "));
        Object[] roomIds = rooms.stream().map(Room::getId).toArray();
        Map<Long, List<String>> equipmentByRoom = new HashMap<>();
        jdbcTemplate.query(
                "SELECT room_id, equipment FROM room_equipment "
                        + "WHERE room_id IN (" + placeholders + ") ORDER BY equipment",
                (RowCallbackHandler) resultSet -> equipmentByRoom
                        .computeIfAbsent(resultSet.getLong("room_id"), id -> new ArrayList<>())
                        .add(resultSet.getString("equipment")),
                roomIds
        );

        for (Room room : rooms) {
            room.setEquipment(equipmentByRoom.getOrDefault(room.getId(), List.of()));
        }
        return rooms;
    }
}
