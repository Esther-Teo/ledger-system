# Internal Ledger System

Spring Boot 3 / Java 21 double-entry ledger with a REST API, a Bootstrap UI (Thymeleaf), PostgreSQL and Docker.

## Run it

**Docker (PostgreSQL):**
```bash
docker compose up --build
```
Open http://localhost:8080

**Locally (in-memory H2, no Docker):**
```bash
mvn spring-boot:run      # needs JDK 21 and Maven
```
Demo accounts and exchange rates are seeded when `ledger.seed-demo-data=true` (default).
H2 console: http://localhost:8080/h2-console (JDBC URL `jdbc:h2:mem:ledger`, user `sa`, empty password).

**Tests:** `mvn test`

## Pages

| Page | What it does |
|---|---|
| `/` | Accounts, create account, transfer money (cross-currency allowed) |
| `/web/accounts/{id}` | Statement with running balance and a Reverse button per transaction |
| `/web/rates` | View and set exchange rates |

## API

| Method | Path | Notes |
|---|---|---|
| POST | `/accounts` | `{name, currency, initialBalance}`; opening balance is posted as a real transaction |
| GET | `/accounts` | customer accounts; `?includeSystem=true` adds funding/FX accounts |
| GET | `/accounts/{id}` | current balance |
| GET | `/accounts/{id}/transactions` | transaction history, oldest first |
| GET | `/accounts/{id}/statement` | entry-level lines with running balance |
| POST | `/transactions` | `{sourceAccountId, destinationAccountId, amount, description?}`; optional `Idempotency-Key` header |
| GET | `/transactions/{id}` | |
| POST | `/transactions/{id}/reversal` | posts a mirror transaction; optional `Idempotency-Key` |
| GET / POST | `/exchange-rates` | list newest first / append a rate `{baseCurrency, quoteCurrency, rate}` |

```bash
curl -X POST localhost:8080/transactions \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-1' \
  -d '{"sourceAccountId":1,"destinationAccountId":4,"amount":150.00}'   # SGD -> USD, converted
```

Errors are RFC 7807 problem responses: 400 validation, 404 unknown account/transaction/run, 409 already reversed or
duplicate-key race, 422 insufficient funds / invalid transfer / missing rate / unsupported currency.

## Project layout (MVC)

```
src/main/java/com/example/ledger
├── model/        Account, LedgerTransaction, LedgerEntry, ExchangeRate                      -> M
├── controller/
│   ├── api/      REST controllers (JSON)                                                    -> C
│   └── web/      Thymeleaf page controllers                                                 -> C
├── service/      PostingService (the only code that moves balances), TransactionService,
│                 AccountService, ExchangeRateService, SystemAccounts
├── repository/   Spring Data JPA repositories
├── dto/          Request/response records
├── exception/    Domain exceptions + RFC 7807 handler
└── config/       Properties and startup bootstrap
src/main/resources/templates/   Bootstrap 5 views                                            -> V
```

## Status against the assignment

| Behaviour | Status |
|---|---|
| Atomic transfer, insufficient-funds rejection | Done |
| Balance, history (and statement) queries | Done |
| Transaction reversals | Done |
| Idempotent retries (`Idempotency-Key`) | Done |
| Total-money integrity check | Not implemented, see below |
| Multi-currency transfers | Done |
| Concurrent transfers | Done (row locks in id order), covered by tests |
| Month-end reconciliation | Not implemented, see below |

## Design and assumptions

### Double-entry
- Every money movement is a `LedgerTransaction` (header) plus `LedgerEntry` rows (a debit and a credit each).
  A debit lowers an account's balance, a credit raises it. Entries are never edited.
- `PostingService` is the single place that changes balances. It enforces: entries balance to zero **per currency**,
  an entry's currency matches its account, and a customer account never goes negative.
- Money cannot appear from nowhere: opening balances are posted from a per-currency `FUNDING:XXX` system account, and
  currency conversions go through a per-currency `FX:XXX` position account. System accounts may go negative and cannot
  be used in API transfers. As a result **the balances of all accounts in a currency always sum to zero**, and the money
  customers hold equals the negative of the funding account.
- `Account.balance` is a denormalised running total (fast reads); each entry also stores `balanceAfter`, which gives every account a running-balance statement.

### Transfers and concurrency
- One `@Transactional` boundary per transfer. All accounts involved are locked with `SELECT ... FOR UPDATE` in id
  order before any balance is read (no lost updates, no deadlocks between A to B and B to A).
- Currency of the accounts is read with scalar queries first, so the locking read never returns a stale cached entity.
- Trade-off: pessimistic locking is simple and always correct for hot accounts. Cross-currency transfers also lock the
  two FX position accounts, which serialises FX transfers for the same currency pair. Acceptable here; at scale,
  shard the FX position per pair or batch the FX leg.

### Idempotency
- `Idempotency-Key` header. A repeat returns the original transaction; the same key with a different payload is a 422.
- A unique index on the key covers two identical requests racing: the loser gets a 409 and can retry to fetch the result.

### Reversals
- A reversal re-posts every original entry with debit and credit swapped, using the **original amounts** (no new
  conversion), so FX transfers unwind exactly. The original is kept and flagged `REVERSED`; the reversal links back
  through `reversalOf`.
- A transaction can be reversed once (row lock on the original + unique index on `reversalOf`); a reversal cannot be
  reversed. If the money has already been spent the reversal is rejected (policy: customers cannot go negative).
  Alternative policy to discuss: allow overdraft on reversal and flag the account.

### Multi-currency
- Rates are appended to `exchange_rates` (history kept); the latest rate for a pair is used, falling back to the
  inverse of the opposite pair. Missing rate: 422.
- The amount is given in the source currency; the converted amount is rounded to the destination currency's decimals
  with banker's rounding (HALF_EVEN). Amounts with too many decimals for the currency are rejected; conversions that
  round to zero are rejected.
- The rate and both amounts are stored on the transaction, so history never changes when rates do.
- Not modelled: fees/spread, quote expiry, rate providers.

### Integrity check (not implemented, how I would build it)
The double-entry model already makes this cheap. A read-only service, run in a REPEATABLE READ snapshot so a transfer
committing mid-check cannot cause false alarms, would report every violation of:
1. per currency, the sum of all account balances is zero (money is conserved);
2. each account's stored balance equals credits minus debits from its entries;
3. each transaction's entries balance to zero per currency, and every transaction has entries;
4. no customer account is negative.
It would return a report (not throw) exposed at `GET /ledger/integrity`. Tests: tamper with a balance or an entry
directly in the database and assert the right violation is reported, then restore it and assert the ledger is healthy.

### Month-end reconciliation (not implemented, how I would build it)
Each entry already stores a running `balanceAfter`, so a month can be checked against what the ledger recorded. For each
account and calendar month (UTC): rebuild opening balance, credits, debits and closing balance from entries; compare with
the stamped running balances (last entry before the month, every entry in it) and, if nothing happened after the month,
with the live balance. Persist a run with one line per account, expose it at `POST /ledger/reconciliation?month=yyyy-MM`,
and trigger it with a scheduled job on the 1st (guarded by a distributed lock when running several instances).
Tests: a clean month reconciles; a tampered balance or running balance is flagged; entries backdated into earlier months
land in the right month.

### Other assumptions and known limits
- `BigDecimal` / `NUMERIC(19,4)`; timestamps in UTC; supported currencies are configured in `application.yml`.
- History ordering: transaction timestamp, ties broken by entry id (insertion order).
- `ddl-auto=update` is a shortcut; use Flyway migrations (and create the system accounts in a migration) for real use.
- No authentication: add it before exposing this beyond an internal network.

### Known Areas for Improvement
- Hardcoded currency precision which would present currencies with no decimal places inaccurately
- Lack of authentication or authorisation. Ability to create accounts, set values for rates and other secure functions should be behind an authentication layer. Ideally I would setup Spring Security, Role Based Authentication (RBAC), Account ownership/ access permissions, Audit logging and CSRF protection for browser operations. (TODO if time permits)
- Insufficient database constraints that should ensure each entry represents exactly one positive debit or credit
- Exchange rate handling could be improved by supporting triangulation for greater range of fx. Each ledger account should be able to host multiple currencies and transact across currencies. (TODO: Implement a feature similar to a multi currency wallet)
