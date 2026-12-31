package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Enums.AppointmentStatus;
import com.harsh.AppointDoctor.Models.*;
import com.harsh.AppointDoctor.Repo.AppointmentBookingRepo;
import jakarta.persistence.*;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class Earnings {
    private final EntityManager db;
    private final Clock clock;
    private final DoctorAppointmentService doctors;
    private final AppointmentBookingRepo visits;
    private final NotificationService notifications;

    public enum Period { DAY, WEEK, MONTH }
    public record Range(LocalDate start, LocalDate end) {}
    public record Entry(long at, String kind, String reference, UUID visit, long paise) {}
    public record Outstanding(UUID visit, String patient, LocalDate day, LocalTime time, Long paise) {}
    public record Fee(long at, int previous, int updated) {}
    public record CollectionRequest(long paise, boolean confirmed) {}
    public record Receipt(UUID visit, String number, long paise, long collectedAt, boolean manualFee) {}
    public record Report(Range range, LocalDate today, String zone, long online, long cash, long refunds,
                         long gross, long net, long outstanding, int unknownFees, List<Entry> entries,
                         List<Outstanding> pending, List<Fee> fees, List<Entry> undatedRefunds) {}

    static Range range(LocalDate date, Period period) {
        return switch (period) {
            case DAY -> new Range(date, date);
            case WEEK -> {
                LocalDate monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                yield new Range(monday, monday.plusDays(6));
            }
            case MONTH -> new Range(date.withDayOfMonth(1), date.with(TemporalAdjusters.lastDayOfMonth()));
        };
    }

    public Report report(Authentication actor, LocalDate date, Period period) {
        String doctor = doctors.extractDoctorId(actor);
        LocalDate today = LocalDate.now(clock);
        Range range = range(date == null ? today : date, period);
        long start = range.start().atStartOfDay(clock.getZone()).toInstant().toEpochMilli();
        long end = range.end().plusDays(1).atStartOfDay(clock.getZone()).toInstant().toEpochMilli();
        var entries = new ArrayList<Entry>();
        var undated = new ArrayList<Entry>();
        var payments = db.createQuery("""
            select b.appointmentId,p.receiptId,p.capturedAtMs,p.amountPaise,p.refundCompletedMs,
                   p.refundId,p.refundStatus
            from Payment p join p.appointmentBooking b
            where b.slot.doctor.doctorId=:doctor and p.paymentId is not null and p.amountPaise>0
              and p.capturedAtMs>0 and ((p.capturedAtMs>=:start and p.capturedAtMs<:end)
              or (p.refundStatus='COMPLETED' and (p.refundCompletedMs is null
                  or (p.refundCompletedMs>=:start and p.refundCompletedMs<:end))))
            """, Object[].class).setParameter("doctor", doctor)
            .setParameter("start", start).setParameter("end", end).getResultList();
        for (var row : payments) {
            UUID visit = (UUID) row[0];
            long captured = (Long) row[2];
            long amount = (Integer) row[3];
            if (captured >= start && captured < end)
                entries.add(new Entry(captured, "ONLINE", (String) row[1], visit, amount));
            if (row[6] != com.harsh.AppointDoctor.Enums.RefundStatus.COMPLETED) continue;
            Long refunded = (Long) row[4];
            String reference = Objects.toString(row[5], (String) row[1]);
            if (refunded == null) undated.add(new Entry(0, "REFUND", reference, visit, -amount));
            else if (refunded >= start && refunded < end)
                entries.add(new Entry(refunded, "REFUND", reference, visit, -amount));
        }
        var receipts = db.createQuery("""
            from CashReceipt c where c.doctorId=:doctor and c.collectedAtMs>=:start and c.collectedAtMs<:end
            """, CashReceipt.class).setParameter("doctor", doctor)
            .setParameter("start", start).setParameter("end", end).getResultList();
        for (var c : receipts)
            entries.add(new Entry(c.collectedAtMs, "CASH", c.receiptNumber, c.appointmentId, c.amountPaise));
        entries.sort(Comparator.comparingLong(Entry::at).reversed().thenComparing(Entry::reference));
        var unpaid = db.createQuery("""
            select b.appointmentId,b.fullName,b.slot.slotDate,b.slot.slotTime,coalesce(b.followUpFee,b.agreedFee)
            from AppointmentBooking b where b.slot.doctor.doctorId=:doctor
              and b.status='COMPLETED' and upper(b.selectedPayment)='CASH'
              and coalesce(b.followUpFee,b.agreedFee,1)>0
              and not exists (select c.appointmentId from CashReceipt c where c.appointmentId=b.appointmentId)
              and not exists (select p.receiptId from Payment p where p.appointmentBooking=b)
            order by b.slot.slotDate,b.slot.slotTime,b.appointmentId
            """, Object[].class).setParameter("doctor", doctor).getResultList();
        var pending = unpaid.stream().map(r -> new Outstanding((UUID)r[0], (String)r[1],
            (LocalDate)r[2], (LocalTime)r[3], r[4] == null ? null : 100L * (Integer)r[4])).toList();
        var fees = db.createQuery("""
            from FeeChange f where f.doctorId=:doctor and f.changedAtMs>=:start and f.changedAtMs<:end
            order by f.changedAtMs desc
            """, FeeChange.class).setParameter("doctor", doctor)
            .setParameter("start", start).setParameter("end", end).getResultList()
            .stream().map(f -> new Fee(f.changedAtMs, f.previousFee, f.newFee)).toList();
        long online = total(entries, "ONLINE");
        long cash = total(entries, "CASH");
        long refunds = -total(entries, "REFUND");
        long outstanding = pending.stream().map(Outstanding::paise).filter(Objects::nonNull).mapToLong(Long::longValue).sum();
        int unknown = (int) pending.stream().filter(p -> p.paise() == null).count();
        return new Report(range, today, clock.getZone().getId(), online, cash, refunds, online + cash,
            online + cash - refunds, outstanding, unknown, entries, pending, fees, undated);
    }

    private static long total(List<Entry> entries, String kind) {
        return entries.stream().filter(e -> kind.equals(e.kind())).mapToLong(Entry::paise).sum();
    }

    private Receipt details(CashReceipt receipt) {
        return new Receipt(receipt.appointmentId, receipt.receiptNumber, receipt.amountPaise,
            receipt.collectedAtMs, receipt.manualFee);
    }

    @Transactional
    public Receipt collect(Authentication actor, UUID id, CollectionRequest request) {
        return collectFor(doctors.extractDoctorId(actor),actor,id,request);
    }

    Receipt collectFor(String doctor,Authentication actor, UUID id, CollectionRequest request) {
        if (!request.confirmed() || request.paise() <= 0 || request.paise() % 100 != 0
                || request.paise() > Integer.MAX_VALUE * 100L)
            throw new ResponseStatusException(BAD_REQUEST, "Confirm the amount received");
        var visit = visits.lockById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        if (!doctor.equals(visit.getSlot().getDoctor().getDoctorId())) throw new ResponseStatusException(NOT_FOUND);
        var saved = db.find(CashReceipt.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (saved != null) {
            if (saved.amountPaise != request.paise()) throw new ResponseStatusException(CONFLICT, "Receipt already issued");
            return details(saved);
        }
        if (visit.getStatus() != AppointmentStatus.COMPLETED || !"CASH".equalsIgnoreCase(visit.getSelectedPayment())
                || visit.getPayment() != null || visit.getPendingCancellationEvent() != null)
            throw new ResponseStatusException(CONFLICT, "Visit is ineligible");
        Integer fee = visit.getFollowUpFee() == null ? visit.getAgreedFee() : visit.getFollowUpFee();
        if (fee == null && actor.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_RECEPTIONIST"))) throw new ResponseStatusException(FORBIDDEN);
        if (fee != null && request.paise() != 100L * fee)
            throw new ResponseStatusException(CONFLICT, "Agreed fee changed");
        var receipt = new CashReceipt();
        receipt.appointmentId = id;
        receipt.doctorId = doctor;
        receipt.collector = actor.getName();
        receipt.receiptNumber = UUID.randomUUID().toString();
        receipt.collectedAtMs = clock.millis();
        receipt.amountPaise = request.paise();
        receipt.manualFee = fee == null;
        if (fee == null) visit.setAgreedFee(Math.toIntExact(request.paise() / 100));
        db.persist(receipt);
        db.flush();
        notifications.sendNotification(visit.getEmail(), "Cash receipt available",
            "Download your cash receipt from My Appointments.", visit.getStatus(), id.toString());
        return details(receipt);
    }

    public byte[] receipt(Authentication actor, UUID id, boolean doctor) {
        var c = db.find(CashReceipt.class, id);
        if (c == null) throw new ResponseStatusException(NOT_FOUND);
        var visit = visits.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        boolean allowed = doctor ? c.doctorId.equals(doctors.extractDoctorId(actor)) : visit.getEmail().equals(actor.getName());
        if (!allowed) throw new ResponseStatusException(NOT_FOUND);
        return FinancialDocuments.receipt(details(c), c.doctorId, clock.getZone());
    }
}
