package com.example.ledger;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Exercises the JSON API end to end (HTTP -> service -> H2). */
@SpringBootTest(properties = "ledger.seed-demo-data=false")
@AutoConfigureMockMvc
class ApiIntegrationTest {

    @Autowired MockMvc mvc;

    private int createAccount(String name, String currency, String balance) throws Exception {
        String body = """
                {"name":"%s","currency":"%s","initialBalance":%s}""".formatted(name, currency, balance);
        String response = mvc.perform(post("/accounts").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private String transferBody(int from, int to, String amount) {
        return """
                {"sourceAccountId":%d,"destinationAccountId":%d,"amount":%s}""".formatted(from, to, amount);
    }

    private String transfer(int from, int to, String amount) throws Exception {
        return mvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(transferBody(from, to, amount)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    // ---------- accounts and transfers ----------

    @Test
    void createAccountReturns201WithLocationAndBalance() throws Exception {
        mvc.perform(post("/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ops\",\"currency\":\"sgd\",\"initialBalance\":50}"))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.currency").value("SGD"))
                .andExpect(jsonPath("$.type").value("CUSTOMER"))
                .andExpect(jsonPath("$.balance").value(50.0));
    }

    @Test
    void createAccountRejectsInvalidAndUnsupportedCurrencies() throws Exception {
        mvc.perform(post("/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ops\",\"currency\":\"SGDX\",\"initialBalance\":0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Ops\",\"currency\":\"CHF\",\"initialBalance\":0}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void accountListHidesSystemAccountsUnlessAsked() throws Exception {
        createAccount("Visible", "SGD", "1");

        mvc.perform(get("/accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.type=='SYSTEM')]", hasSize(0)));
        mvc.perform(get("/accounts").param("includeSystem", "true"))
                .andExpect(jsonPath("$[?(@.type=='SYSTEM')]", not(hasSize(0))));
    }

    @Test
    void transferUpdatesBothBalances() throws Exception {
        int a = createAccount("A", "SGD", "100");
        int b = createAccount("B", "SGD", "0");

        mvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(transferBody(a, b, "40.50")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.type").value("TRANSFER"));

        mvc.perform(get("/accounts/{id}", a)).andExpect(jsonPath("$.balance").value(59.5));
        mvc.perform(get("/accounts/{id}", b)).andExpect(jsonPath("$.balance").value(40.5));
    }

    @Test
    void insufficientFundsReturns422AndLeavesBalancesUntouched() throws Exception {
        int a = createAccount("A", "SGD", "10");
        int b = createAccount("B", "SGD", "0");

        mvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(transferBody(a, b, "10.01")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail", containsString("insufficient")));

        mvc.perform(get("/accounts/{id}", a)).andExpect(jsonPath("$.balance").value(10.0));
        mvc.perform(get("/accounts/{id}/transactions", a)).andExpect(jsonPath("$", hasSize(1))); // opening balance only
    }

    @Test
    void transferValidationErrorsReturn400() throws Exception {
        int a = createAccount("A", "SGD", "10");
        int b = createAccount("B", "SGD", "0");

        mvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(transferBody(a, b, "-5")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content("{\"sourceAccountId\":" + a + "}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void transferToSameAccountReturns422() throws Exception {
        int a = createAccount("A", "SGD", "10");

        mvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(transferBody(a, a, "1")))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void unknownAccountReturns404() throws Exception {
        mvc.perform(get("/accounts/{id}", 987654)).andExpect(status().isNotFound());
        mvc.perform(get("/accounts/{id}/transactions", 987654)).andExpect(status().isNotFound());

        int a = createAccount("A", "SGD", "10");
        mvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(transferBody(a, 987654, "1")))
                .andExpect(status().isNotFound());
    }

    @Test
    void repeatedIdempotencyKeyReturnsSameTransactionAndMovesMoneyOnce() throws Exception {
        int a = createAccount("A", "SGD", "100");
        int b = createAccount("B", "SGD", "0");
        String body = transferBody(a, b, "30");

        String first = mvc.perform(post("/transactions").header("Idempotency-Key", "api-key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String second = mvc.perform(post("/transactions").header("Idempotency-Key", "api-key-1")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        assertThat((String) JsonPath.read(second, "$.id")).isEqualTo(JsonPath.read(first, "$.id"));
        mvc.perform(get("/accounts/{id}", a)).andExpect(jsonPath("$.balance").value(70.0));
        mvc.perform(get("/accounts/{id}", b)).andExpect(jsonPath("$.balance").value(30.0));
    }

    @Test
    void idempotencyKeyReusedWithDifferentPayloadReturns422() throws Exception {
        int a = createAccount("A", "SGD", "100");
        int b = createAccount("B", "SGD", "0");

        mvc.perform(post("/transactions").header("Idempotency-Key", "api-key-2")
                        .contentType(MediaType.APPLICATION_JSON).content(transferBody(a, b, "30")))
                .andExpect(status().isCreated());
        mvc.perform(post("/transactions").header("Idempotency-Key", "api-key-2")
                        .contentType(MediaType.APPLICATION_JSON).content(transferBody(a, b, "31")))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void historyIsOrderedOldestFirst() throws Exception {
        int a = createAccount("A", "SGD", "100");
        int b = createAccount("B", "SGD", "100");

        transfer(a, b, "10");
        transfer(b, a, "20");

        mvc.perform(get("/accounts/{id}/transactions", a))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].type").value("OPENING"))
                .andExpect(jsonPath("$[1].amount").value(10.0))
                .andExpect(jsonPath("$[1].sourceAccountId").value(a))
                .andExpect(jsonPath("$[2].amount").value(20.0))
                .andExpect(jsonPath("$[2].destinationAccountId").value(a));
    }

    @Test
    void statementShowsDebitsCreditsAndRunningBalance() throws Exception {
        int a = createAccount("A", "SGD", "100");
        int b = createAccount("B", "SGD", "0");
        transfer(a, b, "30");

        mvc.perform(get("/accounts/{id}/statement", a))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$[0].balanceAfter").value(100.0))
                .andExpect(jsonPath("$[1].direction").value("DEBIT"))
                .andExpect(jsonPath("$[1].balanceAfter").value(70.0))
                .andExpect(jsonPath("$[1].counterpartyAccountId").value(b));
    }

    // ---------- reversals ----------

    @Test
    void reversalRestoresBalancesAndSecondAttemptReturns409() throws Exception {
        int a = createAccount("A", "SGD", "100");
        int b = createAccount("B", "SGD", "0");
        String id = JsonPath.read(transfer(a, b, "40"), "$.id");

        mvc.perform(post("/transactions/{id}/reversal", id))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.type").value("REVERSAL"))
                .andExpect(jsonPath("$.reversalOf").value(id));

        mvc.perform(get("/accounts/{id}", a)).andExpect(jsonPath("$.balance").value(100.0));
        mvc.perform(get("/accounts/{id}", b)).andExpect(jsonPath("$.balance").value(0.0));
        mvc.perform(get("/transactions/{id}", id)).andExpect(jsonPath("$.status").value("REVERSED"));

        mvc.perform(post("/transactions/{id}/reversal", id)).andExpect(status().isConflict());
    }

    @Test
    void reversingUnknownTransactionReturns404() throws Exception {
        mvc.perform(post("/transactions/{id}/reversal", java.util.UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void reversalThatWouldOverdrawReturns422() throws Exception {
        int a = createAccount("A", "SGD", "100");
        int b = createAccount("B", "SGD", "0");
        int c = createAccount("C", "SGD", "0");
        String id = JsonPath.read(transfer(a, b, "40"), "$.id");
        transfer(b, c, "30");

        mvc.perform(post("/transactions/{id}/reversal", id)).andExpect(status().isUnprocessableEntity());
    }

    // ---------- exchange rates and multi-currency ----------

    @Test
    void exchangeRateCanBeCreatedAndListed() throws Exception {
        mvc.perform(post("/exchange-rates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseCurrency\":\"gbp\",\"quoteCurrency\":\"eur\",\"rate\":1.17}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.baseCurrency").value("GBP"))
                .andExpect(jsonPath("$.quoteCurrency").value("EUR"))
                .andExpect(jsonPath("$.rate").value(1.17));

        mvc.perform(get("/exchange-rates"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].baseCurrency").value("GBP")); // newest first
    }

    @Test
    void exchangeRateValidation() throws Exception {
        mvc.perform(post("/exchange-rates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseCurrency\":\"SGD\",\"quoteCurrency\":\"USD\",\"rate\":0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/exchange-rates").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseCurrency\":\"SGD\",\"quoteCurrency\":\"SGD\",\"rate\":1}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void crossCurrencyTransferConvertsAtTheLatestRate() throws Exception {
        mvc.perform(post("/exchange-rates").contentType(MediaType.APPLICATION_JSON)
                .content("{\"baseCurrency\":\"SGD\",\"quoteCurrency\":\"EUR\",\"rate\":0.5}")).andExpect(status().isCreated());
        int sgd = createAccount("SGD", "SGD", "100");
        int eur = createAccount("EUR", "EUR", "0");

        mvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(transferBody(sgd, eur, "40")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currency").value("SGD"))
                .andExpect(jsonPath("$.destinationCurrency").value("EUR"))
                .andExpect(jsonPath("$.destinationAmount").value(20.0))
                .andExpect(jsonPath("$.fxRate").value(0.5));

        mvc.perform(get("/accounts/{id}", sgd)).andExpect(jsonPath("$.balance").value(60.0));
        mvc.perform(get("/accounts/{id}", eur)).andExpect(jsonPath("$.balance").value(20.0));
    }

    @Test
    void crossCurrencyTransferWithoutARateReturns422() throws Exception {
        int aud = createAccount("AUD", "AUD", "100");
        int myr = createAccount("MYR", "MYR", "0");

        mvc.perform(post("/transactions").contentType(MediaType.APPLICATION_JSON).content(transferBody(aud, myr, "10")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail", containsString("exchange rate")));
    }
}
