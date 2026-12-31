package com.harsh.AppointDoctor.Services;

import com.harsh.AppointDoctor.Repo.SlotStatisticsRepository;
import com.harsh.AppointDoctor.Repo.SlotStatisticsRepository.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SlotStatisticsService {
    private final SlotStatisticsRepository statistics;
    private final SlotLockService holds;
    public record Batch(String cursor,int scanned,List<String> eligible) {}
    public record Preview(Totals totals,boolean archived,int eligible,int reserved) {}

    Batch batch(Day day, LocalDate cutoff, String cursor, int size, boolean lock) {
        var rows=statistics.candidates(day,cutoff,cursor,size,lock);
        if(rows.isEmpty())return new Batch(null,0,List.of());
        var held=Objects.requireNonNull(holds.heldTimes(day.doctor(),day.date(),
                rows.stream().map(Candidate::time).toList()));
        var eligible=rows.stream().filter(row->!held.contains(row.time())).map(Candidate::id).toList();
        return new Batch(rows.getLast().id(),rows.size(),eligible);
    }

    public Preview preview(Day day,LocalDate cutoff,int size) {
        var frozen=statistics.snapshot(day);
        var totals=frozen.orElseGet(()->statistics.live(day));
        int eligible=0,reserved=0;
        String cursor=null;
        while(day.date().isBefore(cutoff)) {
            var batch=batch(day,cutoff,cursor,size,false);
            eligible+=batch.eligible().size();
            reserved+=batch.scanned()-batch.eligible().size();
            if(batch.scanned()<size)break;
            cursor=batch.cursor();
        }
        return new Preview(totals,frozen.isPresent(),eligible,reserved);
    }
}
