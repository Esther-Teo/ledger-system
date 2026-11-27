package com.example.ledger.controller.web;

import com.example.ledger.config.LedgerProperties;
import com.example.ledger.dto.*;
import com.example.ledger.service.AccountService;
import com.example.ledger.service.TransactionService;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

/** Server-rendered pages for accounts and transfers. Calls the same services as the REST API. */
@Controller
public class WebController {

    private final AccountService accounts;
    private final TransactionService transactions;
    private final LedgerProperties props;

    public WebController(AccountService accounts, TransactionService transactions, LedgerProperties props) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.props = props;
    }

    @GetMapping("/")
    public String dashboard(Model model) {
        model.addAttribute("accounts", accounts.listCustomers().stream().map(AccountResponse::from).toList());
        model.addAttribute("currencies", props.supportedCurrencies());
        return "dashboard";
    }

    @GetMapping("/web/accounts/{id}")
    public String accountDetail(@PathVariable Long id, Model model) {
        model.addAttribute("account", AccountResponse.from(accounts.get(id)));
        model.addAttribute("statement", accounts.statement(id));
        return "account";
    }

    @PostMapping("/web/accounts")
    public String createAccount(@Valid @ModelAttribute("newAccount") CreateAccountRequest req,
                                BindingResult result, RedirectAttributes redirect) {
        if (result.hasErrors()) {
            redirect.addFlashAttribute("error", "Account not created: check the name and currency.");
            return "redirect:/";
        }
        try {
            var created = accounts.create(req);
            redirect.addFlashAttribute("success", "Created account #" + created.getId() + " (" + created.getName() + ").");
        } catch (RuntimeException e) {
            redirect.addFlashAttribute("error", "Account not created: " + e.getMessage());
        }
        return "redirect:/";
    }

    @PostMapping("/web/transfers")
    public String transfer(@Valid @ModelAttribute("transfer") TransferRequest req,
                           BindingResult result, @RequestParam(required = false) String idempotencyKey,
                           RedirectAttributes redirect) {
        if (result.hasErrors()) {
            redirect.addFlashAttribute("error", "Transfer failed: enter both accounts and an amount above zero.");
            return "redirect:/";
        }
        try {
            // The form carries a per-render key so a double-click or refresh does not move money twice.
            var tx = transactions.transfer(req, idempotencyKey);
            redirect.addFlashAttribute("success", "Transfer " + tx.getId() + " completed.");
        } catch (RuntimeException e) {
            redirect.addFlashAttribute("error", "Transfer failed: " + e.getMessage());
        }
        return "redirect:/";
    }

    @PostMapping("/web/transactions/{id}/reverse")
    public String reverse(@PathVariable UUID id, @RequestParam Long accountId,
                          @RequestParam(required = false) String idempotencyKey, RedirectAttributes redirect) {
        try {
            var reversal = transactions.reverse(id, idempotencyKey);
            redirect.addFlashAttribute("success", "Reversed. Reversal transaction " + reversal.getId() + " posted.");
        } catch (RuntimeException e) {
            redirect.addFlashAttribute("error", "Reversal failed: " + e.getMessage());
        }
        return "redirect:/web/accounts/" + accountId;
    }

    /** Fresh key for each rendered page, used by the transfer and reverse forms. */
    @ModelAttribute("formKey")
    public String formKey() {
        return UUID.randomUUID().toString();
    }
}
