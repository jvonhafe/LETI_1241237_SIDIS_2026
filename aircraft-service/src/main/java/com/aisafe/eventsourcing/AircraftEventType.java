package com.aisafe.eventsourcing;

public final class AircraftEventType {
    private AircraftEventType() {}

    public static final String AIRCRAFT_REGISTERED = "AircraftRegistered";
    public static final String AIRCRAFT_RESERVED = "AircraftReserved";
    public static final String RESERVATION_RELEASED = "ReservationReleased";
    public static final String MAINTENANCE_RECORDED = "MaintenanceRecorded";
    public static final String AIRCRAFT_GROUNDED = "AircraftGrounded";
    public static final String AIRCRAFT_RETURNED_TO_SERVICE = "AircraftReturnedToService";
    public static final String AIRCRAFT_STATUS_CHANGED = "AircraftStatusChanged";
}