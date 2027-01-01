# Payzy checkout: local status and release runbook

Payzy is available to all signed-in accounts when configured. For the current deployment checks see [hosted checkout availability](HOSTED_PAYMENT_AVAILABILITY.md).

## Implemented contract

- Cart and Buy Now use signed-in account ownership, UUIDv4 `Idempotency-Key`, server pricing, and a single durable Payzy payment attempt. Signed-in customers and administrators have the same access to both checkout paths. The merchant `x_order_id` is a fresh `SK-` UUID, stored before any Payzy request. A retry with the same request returns the existing attempt. An uncertain checkout POST is never repeated automatically.
- The signed request snapshot stores the exact submitted field strings, canonical string, signature, `x_amount`, `x_freight`, shop ID, and `x_test_mode`. `x_amount` is discounted merchandise, `x_freight` is LKR 400.00, and the customer total is their sum. The HMAC-SHA256 Base64 serializer is a **candidate from the published field list**, not a provider accepted test vector.
- The backend POSTs JSON to the configured Custom Web checkout endpoint, accepts only a top-level `url` or `data.url`, and returns that URL to React only after exact HTTPS host allowlist validation. This response shape and hosted domain require a provider sandbox observation.
- `GET /api/payments/payzy/return` reads the raw query once to preserve Base64 `+`, rejects duplicate or missing parameters, and redirects with only an internal order ID. `response_code=00` triggers a status lookup but never marks an order paid. The inconsistent published browser HMAC example is not used as payment proof.
- The shared verifier calls `GET /sales-order/getIfPaidByOrderNo/{storedMerchantReference}` at the fixed test or live origin stored with the attempt. It examines the entire array and accepts only literal `paid_status="True"` as a candidate. A live attempt reaches `PAID` only when a distinct provider reference belongs to this attempt, the reported amount exactly equals the immutable LKR customer total, the local order snapshot is consistent, inventory remains reserved, and `PAYZY_STATUS_AMOUNT_BASIS=CUSTOMER_TOTAL` has been set after a provider test. The order and payment update share one locked transaction. HTTP 200, browser return values, all False, empty arrays, malformed data, and lookup errors never mark paid.
- Every successful provider reference is recorded with its reported amount and provider `createdAt`. Multiple distinct successful references are flagged; fulfillment occurs once. Wrong amount, linked reference, cancellation, released inventory, or uncertain amount basis enters the admin review queue. An already verified `PAID` state remains paid after a later lookup error or False result, with an issue recorded. Sandbox (`PAYZY_TEST_MODE=on`) orders retain priced items and exact totals but do not reserve or decrement product stock; successful sandbox records enter `REVIEW`, never `PAID`, and cannot authorize fulfillment or clear the cart. A live administrator checkout (`PAYZY_TEST_MODE=off`) is a **real payment** and reserves real stock.
- Scheduled reconciliation persists `lastCheckedAt`, `nextCheckAt`, and count. Unresolved attempts back off to at most hourly checks for seven days, then enter `REVIEW`; stock remains reserved until staff review and cancel if appropriate. Verified live payments are rechecked about every six hours within the same seven day window to catch later duplicate charges. Reconciliation continues when new checkout is disabled. A cancelled order paid later stays in `REVIEW`, with no automatic shipment or refund.
- The customer return page checks authenticated backend status; order history and admin orders show payment separately from fulfillment. Purchased cart quantities are cleared in a separate marked transaction only after `PAID`; a cart error cannot roll back verified payment and is retried. Admin can recheck Payzy, search both merchant and Payzy references, copy references, inspect amounts, verification time/source, cart cleanup, and review issues. Only verified live Payzy `PAID` orders can be accepted.

### Routes

| Route | Access | Purpose |
| --- | --- | --- |
| `GET /api/payments/payzy/availability` | Public, account-specific | Effective configuration and role gate for the Payzy choice; no-store |
| `POST /api/payments/payzy/checkout/cart` | Customer JWT | Create/reuse cart order and attempt; UUIDv4 `Idempotency-Key` required |
| `POST /api/payments/payzy/checkout/direct` | Customer JWT | Create/reuse Buy Now order and attempt; UUIDv4 `Idempotency-Key` required |
| `GET /api/payments/payzy/return` | Public | Untrusted Payzy browser redirect, generic 303 navigation |
| `GET /api/payments/payzy/orders/{id}/status` | Order owner | Stored payment status, no provider call |
| `POST /api/payments/payzy/orders/{id}/verify` | Order owner | Rate limited status lookup |
| `POST /api/admin/orders/{id}/payzy-verify` | Admin | Rate limited status lookup and updated admin order |

The React result route is `/payment/payzy/return`. `PAYZY_RESPONSE_URL` must be the public **backend** `/api/payments/payzy/return` route, for example `https://api.sekkin.lk/api/payments/payzy/return` only after that host and proxy path are verified. Do not send Payzy directly to the React route.

## Runtime variables

Set these on the backend process. Spring Boot does **not** read a bare `.env` file; this repository's Compose file forwards them explicitly. Its hard-coded local database credentials make it unsuitable as evidence of the actual VPS deployment configuration.

| Variable | Default / action |
| --- | --- |
| `CHECKOUT_ENABLED` | Existing global ordering gate; keep its approved COD value |
| `PAYZY_ENABLED` | `false`; enable only for controlled provider testing, then live activation |
| `PAYZY_SHOP_ID` | `1838` |
| `PAYZY_SHOP_SECRET` | Private active replacement credential in VPS secret storage; never Git or browser |
| `PAYZY_TEST_MODE` | `on` for sandbox, `off` only for approved live checkout |
| `PAYZY_CHECKOUT_URL` | Test default `https://api.payzypay.xyz/checkout/custom-checkout`; live URL must come from Payzy, not inferred from the status host |
| `PAYZY_RESPONSE_URL` | Verified public HTTPS backend return URL, path `/api/payments/payzy/return` |
| `PAYZY_BROWSER_RETURN_URL` | `https://www.sekkin.lk/payment/payzy/return` |
| `PAYZY_CHECKOUT_ALLOWED_HOSTS` | Comma separated, exact provider approved hosted checkout hostnames; no default |
| `PAYZY_STATUS_TEST_BASE_URL` | `https://api.payzypay.xyz` |
| `PAYZY_STATUS_LIVE_BASE_URL` | `https://api.payzy.lk` |
| `PAYZY_STATUS_AMOUNT_BASIS` | `UNCONFIRMED`; set `CUSTOMER_TOTAL` only when a merchant owned test and dashboard prove `orderAmount` is the LKR total including freight |
| `PAYZY_LIVE_CHECKOUT_CONFIRMED` | `false`; set `true` only after the live checkout URL, signing, hosted host, and amount behavior are confirmed |
| `PAYZY_RECONCILIATION_ENABLED` | `true`; keep true after disabling new checkout |
| `PAYZY_RECONCILE_INTERVAL_MS` | `60000`; bounded batch of 20 due attempts |

### Finding the hosted checkout hostname

`https://api.payzypay.xyz/checkout/custom-checkout` is the sandbox **POST API** endpoint, not evidence of the hosted payment-page hostname. The supplied status-verification PDF contains no checkout URL. No genuine Payzy checkout response is stored in this project; `checkout.payzypay.xyz` appears only in synthetic tests. Keep `PAYZY_CHECKOUT_ALLOWED_HOSTS` empty until Payzy confirms the exact sandbox hosted hostname or an approved sandbox request returns it and Payzy confirms that destination belongs to them. Confirm the live hosted hostname separately; it may differ.

The test-only `PayzySandboxHostProbe` can request one sandbox checkout session without starting Spring Boot, accessing the database, opening the hosted page, submitting card details, or changing redirect validation. It uses the application's candidate request signer and LKR 13,600.00 merchandise plus LKR 400.00 freight. It accepts only the normal `url` or `data.url` response fields and an absolute HTTPS URL, then prints **only** the hostname. An observed hostname is evidence for review, not an automatic allowlist approval. The request may fail until Payzy confirms the signing and response contract.

After Payzy approves the sandbox merchant account, credentials, callback URL, and test buyer identity, supply these as backend **process environment** variables through local secure storage: `PAYZY_SHOP_ID`, `PAYZY_SHOP_SECRET`, `PAYZY_TEST_MODE=on`, `PAYZY_CHECKOUT_URL=https://api.payzypay.xyz/checkout/custom-checkout`, `PAYZY_RESPONSE_URL` (public HTTPS backend return route), `PAYZY_HOST_PROBE_EMAIL`, and `PAYZY_HOST_PROBE_PHONE`. Use approved sandbox test email/phone; no customer records are read. Keep `PAYZY_ENABLED=false` during this probe. Do not put the secret or test buyer details in `.env.example`, a command line, or Git. From `Backend` in PowerShell, with those variables already present in the current process, explicitly run:

```powershell
$env:PAYZY_SANDBOX_HOST_PROBE_APPROVED = 'YES'
.\mvnw.cmd -q -Dtest=PayzySandboxHostProbe test
Remove-Item Env:PAYZY_SANDBOX_HOST_PROBE_APPROVED
```

The probe is excluded from the normal Maven test scan and refuses to send without the explicit approval variable, exact test endpoint, `PAYZY_TEST_MODE=on`, and `PAYZY_ENABLED` unset or false. It prints `OBSERVED_PAYZY_SANDBOX_CHECKOUT_HOST=<hostname>` on success; failures print only a generic reason or HTTP status, never the response body, URL, token, signature, secret, or buyer details. After a timeout, ask Payzy whether a checkout session was created before trying again. If it fails, request Payzy's exact sandbox hosted-checkout hostname and the checkout signing/response instructions. Once the hostname is provider-confirmed, set exactly `PAYZY_CHECKOUT_ALLOWED_HOSTS=<confirmed-hostname>` in the backend runtime environment, with no scheme, path, or trailing slash. Do not add the POST API host unless Payzy confirms it is also the hosted page host.

For Vercel, set `VITE_API_BASE_URL` to the reviewed public backend origin (`https://api.sekkin.lk` in the current local `.env` and Vercel rewrite). The backend `CORS_ALLOWED_ORIGINS` must include `https://www.sekkin.lk` if an environment override is set. No Shop Secret belongs in Vercel. The repo frontend now defaults to that origin if this setting is absent; verify the actual deployment value before release.

Use these settings only in an isolated sandbox environment. Store secrets in the hosting environment.

```dotenv
CHECKOUT_ENABLED=true
PAYZY_ENABLED=true
PAYZY_TEST_MODE=on
PAYZY_SHOP_ID=1838
PAYZY_SHOP_SECRET=<sandbox merchant secret in secret storage>
PAYZY_CHECKOUT_URL=https://api.payzypay.xyz/checkout/custom-checkout
PAYZY_RESPONSE_URL=https://<verified-public-backend-host>/api/payments/payzy/return
PAYZY_BROWSER_RETURN_URL=https://www.sekkin.lk/payment/payzy/return
PAYZY_CHECKOUT_ALLOWED_HOSTS=<exact provider-approved hosted checkout hostname>
PAYZY_STATUS_TEST_BASE_URL=https://api.payzypay.xyz
PAYZY_STATUS_AMOUNT_BASIS=UNCONFIRMED
PAYZY_LIVE_CHECKOUT_CONFIRMED=false
PAYZY_RECONCILIATION_ENABLED=true
```

`PAYZY_TEST_MODE=on` is submitted as `x_test_mode=on` and marks local attempts as test transactions. Confirm with Payzy that the selected merchant account and checkout host are non-settling before entering payment details. Test orders still create auditable order/payment rows and may appear in admin order counts; use an isolated approved environment where possible. On a production database they do not decrement product stock, cannot be accepted for fulfillment, and should be cancelled after review. `PAYZY_TEST_MODE=off` uses live checkout: an administrator's payment is a real transaction and reserves product stock.

## Migration and deployment handoff

1. Identify the actual VPS backend service, database, proxy, and secret injection mechanism. This repository contains `Backend/docker-compose.yml` and `Backend/Dockerfile`, but no verified production service unit. Preserve its DB, JWT, SMTP, Cloudinary, and existing checkout variables. Confirm the public backend host routes Payzy's return to Spring Boot.
2. Back up the intended PostgreSQL database and restore the backup into a disposable database to prove it is usable. Inspect `orders`, `payment_transactions`, and `payment_observations` first. Apply the **unapplied, additive, one-time** `docs/migrations/2026-12-09-payzy-payment-transactions.sql` before the new backend starts with `JPA_DDL_AUTO=validate`. It creates payment tables and indexes; it does not update existing orders. Do not run it twice. If the VPS actually uses this Compose service layout, run the following on the VPS from its reviewed `Backend` directory:

   ```sh
   docker compose exec -T postgres sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc' > sekkin-before-payzy.dump
   docker compose exec -T postgres pg_restore -l < sekkin-before-payzy.dump > /dev/null
   # After the disposable restore and schema review:
   docker compose exec -T postgres sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < docs/migrations/2026-12-09-payzy-payment-transactions.sql
   docker compose exec -T postgres sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "select count(*) from payment_transactions; select count(*) from payment_observations;"'
   ```

3. Deploy the reviewed backend with `PAYZY_ENABLED=false`, `PAYZY_RECONCILIATION_ENABLED=true`, and `JPA_DDL_AUTO=validate`. For a confirmed Compose deployment, run `docker compose build backend` and `docker compose up -d --no-deps --force-recreate backend`; `docker compose restart` alone does not inject changed environment. For systemd or a panel, use the identified real unit/application manager and recreate its environment before restarting. Check startup, `GET /api/payments/payzy/availability` (`available:false`), COD checkout, admin, and the public return path with missing parameters (400).
4. Deploy the frontend using the existing project settings. Verify `VITE_API_BASE_URL` points to the intended backend.
5. In an isolated sandbox use `PAYZY_TEST_MODE=on`, the approved sandbox checkout URL, sandbox credentials, backend return URL and confirmed hosted URL allowlist. Compare the merchant and provider references, amount including freight, and final status. Sandbox orders remain in review and cannot be fulfilled.
6. For live checkout use the approved endpoint, live hosted hostname, live credentials and `PAYZY_TEST_MODE=off`. Use `PAYZY_STATUS_AMOUNT_BASIS=CUSTOMER_TOTAL` and `PAYZY_LIVE_CHECKOUT_CONFIRMED=true` only after provider confirmation. Set `PAYZY_ENABLED=true` and recreate the backend. **Live checkout can charge customers and reserve stock.** Guests must sign in. To stop new attempts, set `PAYZY_ENABLED=false` and recreate the backend. Keep reconciliation enabled and preserve payment rows.

## Remaining provider evidence before live activation

The owner supplied `Payment_Verification_Using_Merchant_Order_No.pdf`, and its two pages were read directly on 2026-12-13. They confirm the development and production status GET URLs, an array of payment attempts, the exact field names, string `"True"`/`"False"` values, and an ISO 8601 `createdAt`. The JSON example has four False attempts and a final True attempt with reference `1740-024232-6751` and amount `31695.14`; a parser test now uses that example. The page 2 explanatory paragraph instead names another reference and amount (`31.14`), inconsistent with its JSON, so those prose example values are not used as validation constants. The PDF documents no authentication header, currency field, webhook, or freight meaning for `orderAmount`. The code sends no invented credential to the GET endpoint. Provider acceptance is still needed for the checkout signing canonical string, exact checkout response shape and hosted hostname, live checkout endpoint, merchant reference correlation, any required status GET authentication, LKR account behavior, and proof that `orderAmount` equals the full customer charge. If the test shows another amount meaning or requires a status header, adjust the code against provider instructions before enabling live Payzy. No provider requests or charges were made by automated tests.

## Verification performed locally

- `Backend/.\mvnw.cmd -q test`: 318 tests, 0 failures/errors, 16 skipped (including the opt-in PostgreSQL release test; the local Docker engine was unavailable).
- `PayzySandboxHostProbe` compiled but was excluded from the normal test run. It was not invoked because no approved sandbox credentials are configured in this local backend process; no checkout request was sent.
- `Frontend/frontend/npm test`: 51 passed; `npm run lint`: passed; `npm run build`: passed.
- Payzy verification tests use mocked provider records and one fixture copied from the supplied PDF example. These demonstrate local transitions and parser behavior only; they do not establish Payzy acceptance.
