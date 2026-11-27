package com.example.ledger.controller.api;

import com.example.ledger.dto.ExchangeRateRequest;
import com.example.ledger.dto.ExchangeRateResponse;
import com.example.ledger.service.ExchangeRateService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/exchange-rates")
public class ExchangeRateController {

    private final ExchangeRateService service;

    public ExchangeRateController(ExchangeRateService service) {
        this.service = service;
    }

    /** Newest first. The latest rate for a pair is the one transfers use. */
    @GetMapping
    public List<ExchangeRateResponse> list() {
        return service.list().stream().map(ExchangeRateResponse::from).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ExchangeRateResponse set(@Valid @RequestBody ExchangeRateRequest req) {
        return ExchangeRateResponse.from(service.setRate(req.baseCurrency(), req.quoteCurrency(), req.rate()));
    }
}
