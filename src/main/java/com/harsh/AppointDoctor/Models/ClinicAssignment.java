package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;

@Entity
@Table(uniqueConstraints=@UniqueConstraint(columnNames={"doctor_id","clinic_id","staff"}))
public class ClinicAssignment {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(name="doctor_id", nullable=false) public String doctorId;
    @Column(name="clinic_id", nullable=false) public Long clinicId;
    @Column(nullable=false) public String staff;
    public boolean active;
}
