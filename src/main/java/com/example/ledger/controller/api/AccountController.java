package com.example.ledger.controller.api;

import com.example.ledger.dto.*;
import com.example.ledger.model.Account;
import com.example.ledger.service.AccountService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/accounts")
public class AccountController {

    private final AccountService service;

    public AccountController(AccountService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> create(@Valid @RequestBody CreateAccountRequest req) {
        Account created = service.create(req);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.getId()).toUri();
        return ResponseEntity.created(location).body(AccountResponse.from(created));
    }

    /** Customer accounts by default; pass includeSystem=true to also see funding and FX accounts. */
    @GetMapping
    public List<AccountResponse> list(@RequestParam(defaultValue = "false") boolean includeSystem) {
        List<Account> accounts = includeSystem ? service.listAll() : service.listCustomers();
        return accounts.stream().map(AccountResponse::from).toList();
    }

    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable Long id) {
        return AccountResponse.from(service.get(id));
    }

    /** Transactions touching the account, oldest first. */
    @GetMapping("/{id}/transactions")
    public List<TransactionResponse> history(@PathVariable Long id) {
        return service.history(id).stream().map(TransactionResponse::from).toList();
    }

    /** Entry-level statement with the running balance after each entry. */
    @GetMapping("/{id}/statement")
    public List<StatementLine> statement(@PathVariable Long id) {
        return service.statement(id);
    }
}
