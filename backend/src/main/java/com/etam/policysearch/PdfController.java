package com.etam.policysearch;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/pdfs")
public class PdfController {

    @Value("${pdf.upload.dir}")
    private String pdfUploadDir;

    @GetMapping("/{filename:.+}")
    public ResponseEntity<Resource> servePdf(@PathVariable String filename) throws Exception {
        String decodedName = URLDecoder.decode(filename, StandardCharsets.UTF_8);
        File baseDir = new File(pdfUploadDir).getCanonicalFile();
        File file = new File(baseDir, decodedName).getCanonicalFile();

        if (!file.getCanonicalPath().startsWith(baseDir.getCanonicalPath())) {
            return ResponseEntity.badRequest().<Resource>build();
        }
        if (!file.exists() || !file.isFile()) {
            return ResponseEntity.notFound().<Resource>build();
        }

        Resource resource = new FileSystemResource(file);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + decodedName + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(resource);
    }
}
