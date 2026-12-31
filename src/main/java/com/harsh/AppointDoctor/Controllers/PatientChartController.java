package com.harsh.AppointDoctor.Controllers;

import com.harsh.AppointDoctor.DTOs.ApiResponse;
import com.harsh.AppointDoctor.Services.*;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
public class PatientChartController {
    private static final String ROOT="/appointment/doctor/patients";
    private final PatientIdentities identities;
    private final PatientCharts charts;
    private ResponseEntity<?> result(Object data){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(data,"OK",200));
    }
    @GetMapping("/appointment/user/patient-identities")
    public ResponseEntity<?> family(Authentication patient){return result(identities.family(patient.getName()));}
    public record Search(String term,int page){}
    @PostMapping(ROOT+"/search")
    public ResponseEntity<?> search(Authentication doctor,@RequestBody Search q){
        return result(charts.search(doctor,q.term(),q.page()));
    }
    @GetMapping(ROOT+"/{patient}")
    public ResponseEntity<?> chart(Authentication doctor,@PathVariable UUID patient){
        return result(charts.chart(doctor,patient.toString()));
    }
    @PostMapping(ROOT+"/{patient}/entries")
    public ResponseEntity<?> append(Authentication doctor,@PathVariable UUID patient,@RequestBody PatientCharts.Input entry){
        charts.append(doctor,patient.toString(),entry,null);
        return result(true);
    }
    @PostMapping(value=ROOT+"/{patient}/reports",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(Authentication doctor,@PathVariable UUID patient,@RequestParam UUID visit,
            @RequestParam String title,@RequestParam MultipartFile file)throws java.io.IOException{
        if(file.getSize()>5*1024*1024)return ResponseEntity.status(413).build();
        charts.append(doctor,patient.toString(),new PatientCharts.Input(visit,PatientCharts.Kind.REPORT,title,null),file.getBytes());
        return result(true);
    }
    @GetMapping(ROOT+"/{patient}/reports/{file}")
    public ResponseEntity<byte[]> download(Authentication doctor,@PathVariable UUID patient,@PathVariable UUID file){
        var data=charts.download(doctor,patient.toString(),file.toString());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_OCTET_STREAM)
            .header("X-Content-Type-Options","nosniff").header("Content-Disposition","attachment; filename=\"medical-report."+data.type()+"\"")
            .body(data.bytes());
    }
}
