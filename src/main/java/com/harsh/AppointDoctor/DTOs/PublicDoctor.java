package com.harsh.AppointDoctor.DTOs;

import com.harsh.AppointDoctor.Models.DoctorOnboarding.*;
import com.harsh.AppointDoctor.Models.DoctorProfile;
import java.util.List;

// Public allowlists. Keep clinic contacts separate from personal contacts.
public record PublicDoctor(String doctorId,String firstName,String lastName,String city,String state,
        String gender,byte[] profileImage,double averageRating,int totalRatings,
        Professional professional,Clinic clinicInfos,List<Degree> doctorEducation) {
    public record Professional(String specialization,String subSpeciality,String yearOfExp,
            int consultationFees,String currentHospital,String bio,String languageKnown){}
    public record Clinic(String clinicName,String clinicType,String clinicAddress,String clinicCity,
            String clinicState,String clinicPincode,String clinicPhone,String clinicEmail,
            String consultationDuration,List<Hours> operatingHours){}
    public record Hours(String days,String open,String close,Boolean isClosedToday){}
    public record Degree(String schoolName,String degreeName,int completionYear){}
    public record Legacy(String id,String doctorName,String specialization,int consultationFees,
            int experienceYears,String profilePhoto,String gender,String locality,String clinicName,String city,String state){}
    public static Legacy legacy(DoctorProfile d){
        return new Legacy(d.getId(),d.getDoctorName(),d.getSpecialization(),d.getConsultationFees(),
                d.getExperienceYears(),d.getProfilePhoto(),d.getGender(),d.getLocality(),d.getClinicName(),d.getCity(),d.getState());
    }
    public static PublicDoctor summary(Doctor d){return from(d,false);}
    public static PublicDoctor detail(Doctor d){return from(d,true);}
    private static PublicDoctor from(Doctor d,boolean detail){
        var p=d.getProfessional();
        var c=d.getClinicInfos();
        return new PublicDoctor(d.getDoctorId(),d.getFirstName(),d.getLastName(),c==null?null:c.getClinicCity(),
                c==null?null:c.getClinicState(),d.getGender(),d.getProfileImage(),d.getAverageRating(),d.getTotalRatings(),
                p==null?null:new Professional(p.getSpecialization(),p.getSubSpeciality(),p.getYearOfExp(),
                    p.getConsultationFees(),p.getCurrentHospital(),detail?p.getBio():null,p.getLanguageKnown()),
                c==null?null:new Clinic(c.getClinicName(),c.getClinicType(),c.getClinicAddress(),c.getClinicCity(),
                    c.getClinicState(),c.getClinicPincode(),detail?c.getClinicPhone():null,detail?c.getClinicEmail():null,
                    c.getConsultationDuration(),c.getOperatingHours().stream().map(h->new Hours(
                        h.getDays()==null?null:h.getDays().name(),h.getOpen(),h.getClose(),h.getIsClosedToday())).toList()),
                detail?d.getDoctorEducation().stream().map(e->new Degree(e.getSchoolName(),e.getDegreeName(),e.getCompletionYear())).toList():List.of());
    }
}
