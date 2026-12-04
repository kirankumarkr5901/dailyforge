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
    private final CurrentUser currentUser;

    public ExportController(ExportService export, CurrentUser currentUser) {
        this.export = export;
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
}
