package com.bsgai.clickhouseops.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/contract-fixture")
class ContractFixtureController {

    @PostMapping("/validated-body")
    void validatedBody(@Valid @RequestBody ValidationBody body) {
    }

    @GetMapping("/required-query")
    void requiredQuery(@RequestParam String clusterName) {
    }

    @GetMapping("/required-header")
    void requiredHeader(@RequestHeader("X-Required") String required) {
    }

    @PostMapping("/json")
    void json(@RequestBody Map<String, Object> body) {
    }

    @GetMapping("/query-type")
    void queryType(@RequestParam Integer replicas) {
    }

    @GetMapping("/path-type/{replicas}")
    void pathType(@PathVariable Integer replicas) {
    }

    @GetMapping("/header-type")
    void headerType(@RequestHeader("X-Replicas") Integer replicas) {
    }

    @PostMapping(value = "/media", consumes = MediaType.APPLICATION_JSON_VALUE)
    void media(@RequestBody Map<String, Object> body) {
    }

    @GetMapping("/unexpected")
    void unexpected() {
        throw new IllegalStateException("classified internal detail should stay in logs only");
    }

    record ValidationBody(@NotBlank(message = "不能为空") String clusterName) {
    }
}
