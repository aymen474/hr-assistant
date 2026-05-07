package com.etam.policysearch;

import com.etam.policysearch.dto.EscalationRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class EscalationController {

    private static final Logger log = LoggerFactory.getLogger(EscalationController.class);
    private static final String HR_EMAIL = "jebebliaymen@gmail.com";

    @PostMapping("/escalate")
    public Map<String, String> escalate(@RequestBody EscalationRequest req) {
        log.info("[HR ESCALATION] Question forwarded to {}: \"{}\" | From: {}",
                HR_EMAIL,
                req.getQuestion(),
                req.getUserEmail() != null ? req.getUserEmail() : "Anonymous");
        return Map.of(
                "status", "sent",
                "message", "Your question has been forwarded to HR."
        );
    }
}
