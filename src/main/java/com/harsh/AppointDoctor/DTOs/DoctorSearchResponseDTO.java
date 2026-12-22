package com.harsh.AppointDoctor.DTOs;

/** Flat directory contract for nearby and city/specialty results. */
public record DoctorSearchResponseDTO(
        String id, String doctorId, String doctorName, String specialization,
        int consultationFees, int experienceYears, String clinicName, String city, String state) {}
