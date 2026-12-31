package com.harsh.AppointDoctor.Models.DoctorOnboarding;

public enum ReviewReply {
    THANKS("Thank you for taking the time to share your feedback."),
    APPRECIATION("We appreciate your kind words and will share them with our team."),
    IMPROVEMENT("Thank you for raising this. We will use your feedback to improve our service."),
    WAIT_TIME("We understand how valuable your time is. Our team is reviewing how we manage waiting times."),
    CONTACT("We welcome feedback. Please contact the clinic directly so we can discuss your concerns privately.");

    public final String text;

    ReviewReply(String text) {
        this.text = text;
    }
}
