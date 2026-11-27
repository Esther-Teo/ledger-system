package com.example.ledger.controller.api;

import com.example.ledger.dto.*;
import com.example.ledger.model.LedgerTransaction;
import com.example.ledger.service.TransactionService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/transactions")
public class TransactionController {

    private final TransactionService service;

    public TransactionController(TransactionService service) {
        this.service = service;
    }

    /** Send an Idempotency-Key header to make retries safe. Accounts in different currencies are converted. */
    @PostMapping
    public ResponseEntity<TransactionResponse> create(
            @Valid @RequestBody TransferRequest req,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return created(service.transfer(req, idempotencyKey));
    }

    @GetMapping("/{id}")
    public TransactionResponse get(@PathVariable UUID id) {
        return TransactionResponse.from(service.get(id));
    }

    /** Posts a mirror transaction. Returns the new REVERSAL transaction. */
    @PostMapping("/{id}/reversal")
    public ResponseEntity<TransactionResponse> reverse(
            @PathVariable UUID id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return created(service.reverse(id, idempotencyKey));
    }

    private ResponseEntity<TransactionResponse> created(LedgerTransaction tx) {
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/transactions/{id}").buildAndExpand(tx.getId()).toUri();
        return ResponseEntity.created(location).body(TransactionResponse.from(tx));
    }
}
