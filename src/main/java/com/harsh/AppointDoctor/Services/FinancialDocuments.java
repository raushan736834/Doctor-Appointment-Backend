package com.harsh.AppointDoctor.Services;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class FinancialDocuments {
    private FinancialDocuments() {}

    static String amount(long paise) {
        return BigDecimal.valueOf(paise, 2).toPlainString();
    }

    private static String stamp(long at, ZoneId zone) {
        return Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    static byte[] receipt(Earnings.Receipt receipt, String doctor, ZoneId zone) {
        return TextPdf.render("Cash receipt", List.of(
            "Receipt number: " + receipt.number(), "Appointment: " + receipt.visit(),
            "Doctor ID: " + doctor, "Collected: " + stamp(receipt.collectedAt(), zone),
            "Consultation fee paid in cash: INR " + amount(receipt.paise()), "Balance due: INR 0.00"));
    }

    static String cell(String value) {
        String clean = value.replaceAll("[\\p{Cntrl}]", " ").strip();
        if (!clean.isEmpty() && "=+-@".indexOf(clean.charAt(0)) >= 0) clean = "'" + clean;
        return "\"" + clean.replace("\"", "\"\"") + "\"";
    }

    public static byte[] csv(Earnings.Report report) {
        var result = new StringBuilder("From,Through,Time,Type,Reference,Appointment,INR\r\n");
        String range = report.range().start() + "," + report.range().end() + ",";
        for (var entry : report.entries()) {
            result.append(range).append(stamp(entry.at(), ZoneId.of(report.zone()))).append(',')
                .append(entry.kind()).append(',').append(cell(entry.reference())).append(',')
                .append(entry.visit()).append(',').append(amount(entry.paise())).append("\r\n");
        }
        result.append(range).append(",NET_COLLECTIONS,,,").append(amount(report.net())).append("\r\n");
        return result.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] statement(Earnings.Report report) {
        var lines = new ArrayList<String>();
        lines.add(report.range().start() + " to " + report.range().end() + "  |  " + report.zone());
        lines.add("Online INR " + amount(report.online()) + "   Cash INR " + amount(report.cash()));
        lines.add("Gross INR " + amount(report.gross()) + "   Completed refunds INR " + amount(report.refunds()));
        lines.add("Net collections INR " + amount(report.net()));
        lines.add("");
        for (var entry : report.entries()) {
            lines.add(stamp(entry.at(), ZoneId.of(report.zone())) + "   " + entry.kind() + "   INR " + amount(entry.paise()));
            lines.add("Reference " + entry.reference() + "   Visit " + entry.visit());
        }
        return TextPdf.render("Statement of collections", lines);
    }
}
