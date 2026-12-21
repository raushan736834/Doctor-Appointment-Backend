package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Data
public class Specialist {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;
    @Column(name = "image")
    private String image;
    @Column(name = "specialist",nullable=false,unique=true)
    private String specialist;
    private String description;
    private String specialistOf;
    @Column(nullable=false)
    private boolean active = true;
    @PrePersist @PreUpdate void normalize() {
        if (specialist == null || specialist.isBlank()) throw new IllegalArgumentException("Missing specialization");
        specialist = specialist.strip();
    }
}
