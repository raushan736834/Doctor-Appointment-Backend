package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Models.AdminEvent;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.*;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.DoctorRating.Moderation;
import com.harsh.AppointDoctor.Models.DoctorOnboarding.DoctorRating.Reason;
import jakarta.persistence.*;
import java.time.*;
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
public class ReviewManagement {
    private final EntityManager db;
    private final DoctorAppointmentService doctors;
    private final Clock clock;
    private static final int SIZE = 10;

    public record Summary(long total, Double average, Double satisfaction, List<Long> counts) {}
    public record Month(String month, Summary stats) {}
    public record Item(UUID id, int stars, String comment, LocalDateTime date, String reply,
                       Moderation moderation, boolean publishComment) {}
    public record Option(ReviewReply code, String text) {}
    public record Dashboard(Summary overall, List<Month> months, List<Option> options,
                            List<Item> rows, boolean more) {}
    public record PublicItem(int rating, String name, String comment, String reply, LocalDate day) {}
    public record Profile(Summary overall, List<PublicItem> rows, boolean more) {}
    public record Flag(UUID id, int stars, String comment, Reason reason, LocalDateTime reportedAt) {}
    public record Queue(List<Flag> rows, boolean more) {}

    static Summary summarize(List<Long> counts) {
        long total = 0, points = 0;
        for (int i = 0; i < 5; i++) {
            total += counts.get(i);
            points += counts.get(i) * (i + 1);
        }
        if (total == 0) return new Summary(0, null, null, counts);
        double average = Math.round(points * 10.0 / total) / 10.0;
        double satisfaction = Math.round((counts.get(3) + counts.get(4)) * 1000.0 / total) / 10.0;
        return new Summary(total, average, satisfaction, counts);
    }

    private List<Long> emptyCounts() {
        return new ArrayList<>(Collections.nCopies(5, 0L));
    }

    private Summary overall(String doctor) {
        var counts = emptyCounts();
        db.createQuery("""
            select r.rating,count(r) from DoctorRating r where r.doctor.doctorId=:doctor
            and r.rating between 1 and 5 group by r.rating
            """, Object[].class).setParameter("doctor", doctor).getResultList()
            .forEach(row -> counts.set((int)row[0] - 1, (long)row[1]));
        return summarize(counts);
    }

    private List<Month> trend(String doctor) {
        var first = YearMonth.now(clock).minusMonths(11);
        Map<YearMonth, List<Long>> months = new LinkedHashMap<>();
        for (int i = 0; i < 12; i++) months.put(first.plusMonths(i), emptyCounts());
        var data = db.createQuery("""
            select year(r.createdAt),month(r.createdAt),r.rating,count(r) from DoctorRating r
            where r.doctor.doctorId=:doctor and r.createdAt>=:start and r.createdAt<:end
              and r.rating between 1 and 5
            group by year(r.createdAt),month(r.createdAt),r.rating
            """, Object[].class).setParameter("doctor", doctor)
            .setParameter("start", first.atDay(1).atStartOfDay())
            .setParameter("end", first.plusMonths(12).atDay(1).atStartOfDay()).getResultList();
        for (var row : data) {
            months.get(YearMonth.of((int)row[0], (int)row[1])).set((int)row[2] - 1, (long)row[3]);
        }
        return months.entrySet().stream().map(e -> new Month(e.getKey().toString(), summarize(e.getValue()))).toList();
    }

    private int offset(int page) {
        if (page < 0 || page > 1000000) throw new ResponseStatusException(BAD_REQUEST);
        return SIZE * page;
    }

    private List<DoctorRating> rows(String doctor, int page, int stars) {
        if (stars < 0 || stars > 5) throw new ResponseStatusException(BAD_REQUEST);
        return db.createQuery("""
            from DoctorRating r where r.doctor.doctorId=:doctor and r.rating between 1 and 5
            and (:stars=0 or r.rating=:stars) order by r.createdAt desc,r.id
            """, DoctorRating.class).setParameter("doctor", doctor).setParameter("stars", stars)
            .setFirstResult(offset(page)).setMaxResults(SIZE + 1).getResultList();
    }

    static String visibleText(DoctorRating row) {
        return row.isPublishComment() && row.getModeration() != Moderation.HIDDEN ? row.getReview() : null;
    }

    static String reply(DoctorRating row) {
        return row.getReplyCode() == null ? null : row.getReplyCode().text;
    }

    private Item item(DoctorRating row) {
        return new Item(row.getId(), row.getRating(), row.getReview(), row.getCreatedAt(),
            reply(row), row.getModeration(), visibleText(row) != null);
    }

    public Dashboard dashboard(Authentication actor, int page, int stars) {
        var doctor = doctors.extractDoctorId(actor);
        var reviews = rows(doctor, page, stars);
        var options = Arrays.stream(ReviewReply.values()).map(r -> new Option(r, r.text)).toList();
        return new Dashboard(overall(doctor), trend(doctor), options,
            reviews.stream().limit(SIZE).map(this::item).toList(), reviews.size() > SIZE);
    }

    public Profile profile(String doctor, int page) {
        long approved = db.createQuery("""
            select count(d) from Doctor d where d.doctorId=:doctor and d.accountStatus='COMPLETE'
            """, Long.class).setParameter("doctor", doctor).getSingleResult();
        if (approved == 0) throw new ResponseStatusException(NOT_FOUND);
        var reviews = rows(doctor, page, 0);
        var items = reviews.stream().limit(SIZE).map(r -> new PublicItem(r.getRating(),
            r.isAnonymous() ? "Anonymous" : "Verified patient", visibleText(r), reply(r),
            r.getCreatedAt() == null ? null : r.getCreatedAt().toLocalDate())).toList();
        return new Profile(overall(doctor), items, reviews.size() > SIZE);
    }

    private DoctorRating owned(Authentication actor, UUID id) {
        String doctor = doctors.extractDoctorId(actor);
        var review = db.find(DoctorRating.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (review == null || !doctor.equals(review.getDoctor().getDoctorId()))
            throw new ResponseStatusException(NOT_FOUND);
        return review;
    }

    @Transactional
    public Item respond(Authentication actor, UUID id, String code) {
        var review = owned(actor, id);
        if (code == null) throw new ResponseStatusException(BAD_REQUEST);
        review.setReplyCode(ReviewReply.valueOf(code));
        return item(review);
    }

    @Transactional
    public Item report(Authentication actor, UUID id, String reason) {
        var review = owned(actor, id);
        if (reason == null) throw new ResponseStatusException(BAD_REQUEST);
        if (review.getModeration() != null) throw new ResponseStatusException(CONFLICT);
        review.setReportReason(Reason.valueOf(reason));
        review.setReportedAt(LocalDateTime.now(clock));
        review.setModeration(Moderation.PENDING);
        return item(review);
    }

    public Queue pending(int page) {
        var reports = db.createQuery("""
            from DoctorRating r where r.moderation='PENDING' order by r.reportedAt,r.id
            """, DoctorRating.class).setFirstResult(offset(page)).setMaxResults(SIZE + 1).getResultList();
        return new Queue(reports.stream().limit(SIZE).map(r -> new Flag(r.getId(), r.getRating(),
            r.getReview(), r.getReportReason(), r.getReportedAt())).toList(), reports.size() > SIZE);
    }

    @Transactional
    public void decide(Authentication actor, UUID id, String decision) {
        if (!"HIDDEN".equals(decision) && !"DISMISSED".equals(decision))
            throw new ResponseStatusException(BAD_REQUEST);
        var review = db.find(DoctorRating.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (review == null) throw new ResponseStatusException(NOT_FOUND);
        if (review.getModeration() != Moderation.PENDING) throw new ResponseStatusException(CONFLICT);
        review.setModeration(Moderation.valueOf(decision));
        db.persist(new AdminEvent(actor.getName(), "REVIEW_" + decision, id.toString(), review.getReportReason().name()));
    }
}
