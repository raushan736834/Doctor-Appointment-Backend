package com.harsh.AppointDoctor.Utility;


public class OtpGenerator {
    public static int generateSixDigitOtp() {
        return new java.security.SecureRandom().nextInt(100000, 1000000);
    }
}