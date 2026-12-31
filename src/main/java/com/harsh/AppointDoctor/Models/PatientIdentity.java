package com.harsh.AppointDoctor.Models;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.util.UUID;

@Entity
@Getter
@NoArgsConstructor
public class PatientIdentity {
    @Id @Column(length=36) private String id;
    private String ownerEmail;
    private String displayName;
    @Column(length=16) private String identityKind;

    public PatientIdentity(String owner,String name,String kind){
        id=UUID.randomUUID().toString();
        ownerEmail=owner;
        displayName=name;
        identityKind=kind;
    }
}
