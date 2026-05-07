package com.etam.policysearch;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Map;

@RestController
@RequestMapping("/api/ingest")
public class PdfIngestionController {

    @Autowired
    private PdfIngestionService pdfIngestionService;

    @PostMapping("/pdf")
    public Mono<Map<String, Integer>> ingestPdfs() {
        return pdfIngestionService.ingestPdfs();
    }
}
