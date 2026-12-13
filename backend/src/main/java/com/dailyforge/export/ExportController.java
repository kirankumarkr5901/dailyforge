package com.dailyforge.export;

import com.dailyforge.common.security.CurrentUser;
import java.time.LocalDate;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Download everything as one Excel file. */
@RestController
@RequestMapping("/api/v1/export")
public class ExportController {

    private final ExportService export;
    private final AnalysisExportService analysis;
    private final CurrentUser currentUser;

    public ExportController(ExportService export, AnalysisExportService analysis, CurrentUser currentUser) {
        this.export = export;
        this.analysis = analysis;
        this.currentUser = currentUser;
    }

    @GetMapping
    public ResponseEntity<byte[]> download() {
        byte[] file = export.export(currentUser.require());
        String name = "dailyforge-" + LocalDate.now() + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(file);
    }

    /** Body, nutrition and training, laid out for analysis (see {@link AnalysisExportService}). */
    @GetMapping("/analysis")
    public ResponseEntity<byte[]> analysis() {
        byte[] file = analysis.export(currentUser.require());
        String name = "dailyforge-analysis-" + LocalDate.now() + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(file);
    }
}
