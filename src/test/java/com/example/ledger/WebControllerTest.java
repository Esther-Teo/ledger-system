package com.example.ledger;

import com.example.ledger.dto.CreateAccountRequest;
import com.example.ledger.model.Account;
import com.example.ledger.service.AccountService;
import com.example.ledger.service.TransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Server-rendered pages: the Thymeleaf views and form handlers. */
@SpringBootTest(properties = "ledger.seed-demo-data=false")
@AutoConfigureMockMvc
class WebControllerTest {

    @Autowired MockMvc mvc;
    @Autowired AccountService accounts;
    @Autowired TransactionService transactions;

    private Account account(String name, String balance) {
        return accounts.create(new CreateAccountRequest(name, "SGD", new BigDecimal(balance)));
    }

    // ---------- dashboard and account pages ----------

    @Test
    void dashboardRendersAccountsAndForms() throws Exception {
        account("Dashboard visible account", "12.00");

        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("dashboard"))
                .andExpect(content().string(containsString("Dashboard visible account")))
                .andExpect(content().string(containsString("Transfer money")))
                .andExpect(content().string(containsString("Create account")));
    }

    @Test
    void dashboardDoesNotListSystemAccounts() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Funding (SGD)"))));
    }

    @Test
    void accountPageShowsBalanceAndStatement() throws Exception {
        Account a = account("Detail account", "250.00");

        mvc.perform(get("/web/accounts/{id}", a.getId()))
                .andExpect(status().isOk())
                .andExpect(view().name("account"))
                .andExpect(content().string(containsString("250.00")))
                .andExpect(content().string(containsString("OPENING")))
                .andExpect(content().string(containsString("Balance after")));
    }

    @Test
    void accountPageOffersReverseButtonUntilTheTransactionIsReversed() throws Exception {
        Account a = account("From", "100.00");
        Account b = account("To", "0.00");
        var tx = transactions.transfer(new com.example.ledger.dto.TransferRequest(a.getId(), b.getId(), new BigDecimal("10"), null), null);

        mvc.perform(get("/web/accounts/{id}", b.getId()))
                .andExpect(content().string(containsString("/web/transactions/" + tx.getId() + "/reverse")));

        transactions.reverse(tx.getId(), null);

        mvc.perform(get("/web/accounts/{id}", b.getId()))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("/web/transactions/" + tx.getId() + "/reverse"))))
                .andExpect(content().string(containsString("REVERSED")));
    }

    // ---------- forms ----------

    @Test
    void createAccountFormRedirectsWithSuccessMessage() throws Exception {
        mvc.perform(post("/web/accounts").param("name", "Form account").param("currency", "SGD").param("initialBalance", "5"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"))
                .andExpect(flash().attributeExists("success"));
    }

    @Test
    void createAccountFormWithBadCurrencyShowsError() throws Exception {
        mvc.perform(post("/web/accounts").param("name", "Bad").param("currency", "XXXX").param("initialBalance", "5"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void createAccountFormWithUnsupportedCurrencyShowsError() throws Exception {
        mvc.perform(post("/web/accounts").param("name", "Swiss").param("currency", "CHF").param("initialBalance", "5"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void transferFormMovesMoneyAndShowsSuccess() throws Exception {
        Account a = account("From", "100.00");
        Account b = account("To", "0.00");

        mvc.perform(post("/web/transfers")
                        .param("sourceAccountId", a.getId().toString())
                        .param("destinationAccountId", b.getId().toString())
                        .param("amount", "25.00")
                        .param("idempotencyKey", "web-form-key-1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("success"));

        assertThat(accounts.get(a.getId()).getBalance()).isEqualByComparingTo("75.00");
        assertThat(accounts.get(b.getId()).getBalance()).isEqualByComparingTo("25.00");
    }

    @Test
    void submittingTheSameFormTwiceDoesNotTransferTwice() throws Exception {
        Account a = account("From", "100.00");
        Account b = account("To", "0.00");

        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/web/transfers")
                            .param("sourceAccountId", a.getId().toString())
                            .param("destinationAccountId", b.getId().toString())
                            .param("amount", "25.00")
                            .param("idempotencyKey", "web-form-key-2"))
                    .andExpect(status().is3xxRedirection());
        }

        assertThat(accounts.get(a.getId()).getBalance()).isEqualByComparingTo("75.00");
    }

    @Test
    void transferFormWithInsufficientFundsShowsError() throws Exception {
        Account a = account("Poor", "1.00");
        Account b = account("Rich", "0.00");

        mvc.perform(post("/web/transfers")
                        .param("sourceAccountId", a.getId().toString())
                        .param("destinationAccountId", b.getId().toString())
                        .param("amount", "50.00"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void reverseFormReversesAndRedirectsBackToTheAccount() throws Exception {
        Account a = account("From", "100.00");
        Account b = account("To", "0.00");
        var tx = transactions.transfer(new com.example.ledger.dto.TransferRequest(a.getId(), b.getId(), new BigDecimal("10"), null), null);

        mvc.perform(post("/web/transactions/{id}/reverse", tx.getId())
                        .param("accountId", a.getId().toString())
                        .param("idempotencyKey", "web-rev-1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/web/accounts/" + a.getId()))
                .andExpect(flash().attributeExists("success"));

        assertThat(accounts.get(a.getId()).getBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void reversingTwiceShowsAnErrorInsteadOfMovingMoneyTwice() throws Exception {
        Account a = account("From", "100.00");
        Account b = account("To", "0.00");
        var tx = transactions.transfer(new com.example.ledger.dto.TransferRequest(a.getId(), b.getId(), new BigDecimal("10"), null), null);
        transactions.reverse(tx.getId(), null);

        mvc.perform(post("/web/transactions/{id}/reverse", tx.getId()).param("accountId", a.getId().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("error"));
        assertThat(accounts.get(a.getId()).getBalance()).isEqualByComparingTo("100.00");
    }

    // ---------- rates ----------

    @Test
    void ratesPageListsRatesAndAcceptsANewOne() throws Exception {
        mvc.perform(post("/web/rates").param("baseCurrency", "GBP").param("quoteCurrency", "AUD").param("rate", "1.95"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/web/rates"))
                .andExpect(flash().attributeExists("success"));

        mvc.perform(get("/web/rates"))
                .andExpect(status().isOk())
                .andExpect(view().name("rates"))
                .andExpect(content().string(containsString("1 GBP in AUD")));
    }

    @Test
    void invalidRateShowsAnError() throws Exception {
        mvc.perform(post("/web/rates").param("baseCurrency", "GBP").param("quoteCurrency", "GBP").param("rate", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("error"));
    }
}
