package com.example.demo.dto;

public class ReservationResponse {
    private Long id;
    private Long roomId;
    private String roomName;
    private int roomCapacity;
    private String date;
    private String timeSlot;

    public ReservationResponse() {}

    public ReservationResponse(
            Long id,
            Long roomId,
            String roomName,
            int roomCapacity,
            String date,
            String timeSlot
    ) {
        this.id = id;
        this.roomId = roomId;
        this.roomName = roomName;
        this.roomCapacity = roomCapacity;
        this.date = date;
        this.timeSlot = timeSlot;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getRoomId() { return roomId; }
    public void setRoomId(Long roomId) { this.roomId = roomId; }
    public String getRoomName() { return roomName; }
    public void setRoomName(String roomName) { this.roomName = roomName; }
    public int getRoomCapacity() { return roomCapacity; }
    public void setRoomCapacity(int roomCapacity) { this.roomCapacity = roomCapacity; }
    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }
    public String getTimeSlot() { return timeSlot; }
    public void setTimeSlot(String timeSlot) { this.timeSlot = timeSlot; }
}
