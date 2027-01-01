# PayHere and Payzy availability for signed-in customers

## When a gateway disappears

1. Open **Buy now** or **Cart → Checkout**. Wait for each gateway’s own result. **Checking** and **Retrying** mean the store is still waiting for a response.
2. Use **Retry PayHere** or **Retry Payzy** for a failed check. You can keep your delivery details and payment selection. A retry asks the store about availability and does not place an order.
3. For **Sign in**, use **Sign in again** with your account. Both gateways accept every signed-in customer when configured. An **Admin only** message indicates an older deployment.
4. If you already pressed **Continue to PayHere** or **Continue to Payzy** and the result is unclear, check **My orders** before trying another order. The availability check cannot tell you whether payment succeeded.

## Why the old screen was misleading

Both checkout forms used to show **Unavailable** while their first requests were in progress. A timeout at 12 seconds, failed connection, server error, missing session, restricted account and configuration failure all led to essentially the same screen. There was no retry for either gateway. Reopening a form could also silently reset an online selection to cash on delivery.

The availability requests go to the store API. The API checks the signed-in account against the database and validates backend settings. It does **not** contact either provider during these checks. A green result cannot verify the merchant secret, callback delivery or settlement.

The new checkout retries a network failure, timeout, HTTP 408 or 5xx once after one second. The second request allows 45 seconds. A browser reconnect can recheck failed requests. A 403 or 503 on an order request triggers a fresh availability check for that method only. Checkout never automatically repeats an order POST. A selected gateway stays selected and submission stays blocked until it is available or you choose a different method.

## Find the cause in the browser

Open Developer Tools → **Network**, filter for `availability`, then open checkout. Inspect the **Response** and **Timing** tabs for these GET requests made by the signed-in storefront.

- `/api/payments/payhere/availability`
- `/api/payments/payzy/availability`

Opening these URLs in a separate address bar normally sends no bearer token and gives a signed-out result. Keep tokens, authorization headers, credentials and customer information out of screenshots and support messages. Record the gateway, timestamp with time zone, HTTP status, duration and safe `reason` code.

| Response or symptom | What to check |
| --- | --- |
| HTTP 200, `available: true` | PayHere must include boolean `sandbox`. Payzy must include string `testMode` equal to `on` or `off`. A missing or invalid mode keeps the method disabled. |
| `SIGN_IN_REQUIRED` or HTTP 401 | Sign in again. This project’s tokens expire after seven days. A revoked session, disabled account or missing authorization header can give the same result. If it keeps happening, check that every API instance uses the same JWT secret and user database and that the proxy forwards authorization. |
| `ADMIN_ONLY` or no `access` field | An older backend answered the request. Check the VPS deployment log, container image or JAR and API domain destination. |
| `CHECKOUT_DISABLED` | The global ordering switch is off. Check `CHECKOUT_ENABLED` on the running backend. |
| `GATEWAY_DISABLED` | Check `PAYHERE_ENABLED` or `PAYZY_ENABLED`. Demo startup deliberately disables both. |
| `CREDENTIALS_MISSING` | Supply the matching ID and secret in backend secret storage. |
| `INVALID_URLS` | Check protocol, host, mode and exact paths against the settings below. |
| `INVALID_MODE` or `HOSTS_MISSING` | Check the Payzy mode and list of approved hosted checkout hostnames. |
| `LIVE_NOT_CONFIRMED` | Payzy live checkout lacks required provider or amount verification. Follow the [Payzy release checks](PAYZY_INTEGRATION_STATUS.md) before changing live settings. |
| `UNAVAILABLE` | The store cannot initiate the selected payment method. Find the specific configuration issue in the startup log or the admin account’s availability response. |
| HTTP 403, 404, HTML or invalid JSON | Check access rules, API base URL, proxy routing and deployed backend version. |
| HTTP 429 | Wait for the server’s retry interval before trying again. |
| HTTP 503 with “Authentication temporarily unavailable” | The backend could not look up the account. Check database connectivity, pool saturation and server logs at that timestamp. |
| Other 5xx, timeout or connection issue | Check store API latency, startup time, proxy and browser network errors. For a browser CORS error, verify the exact storefront origin and permission for the Authorization header. |

If both fail at once, start with the shared API, login, database and global checkout setting. If only one fails, start with that provider’s reason. If the same account alternates between different HTTP 200 results, compare deployed versions, settings and databases across all API instances. Responses should include `Cache-Control: no-store` and `Vary: Authorization`. Keep these paths out of shared caches.

## Deploy and verify

1. Confirm which API the frontend uses. This workspace’s normal frontend points at `https://api.sekkin.lk`. For local testing use `Backend\start-local.ps1` with the intended test database and run `npm run dev:local` in `Frontend/frontend`. The demo script disables hosted payments. A local `.env` does not configure a hosted API.
2. Set `CHECKOUT_ENABLED=true`, `PAYHERE_ENABLED=true` and `PAYZY_ENABLED=true` for configured gateways. This release ignores the retired `PAYHERE_ADMIN_ONLY` and `PAYZY_ADMIN_ONLY` settings, including any old overrides. Keep merchant secrets on the backend and out of Git and Vite variables.
3. Check each enabled gateway using the matching environment. These are the current project’s sandbox requirements. Preserve existing live settings on a live deployment.

| Gateway | Backend settings for a controlled sandbox |
| --- | --- |
| PayHere | `PAYHERE_ENABLED=true`, `PAYHERE_SANDBOX=true`, `PAYHERE_MERCHANT_ID`, `PAYHERE_MERCHANT_SECRET` |
| PayHere URLs | `PAYHERE_NOTIFY_URL=https://api.sekkin.lk/api/payments/payhere/notify`, `PAYHERE_RETURN_URL=https://www.sekkin.lk/payment/payhere/return`, `PAYHERE_CANCEL_URL=https://www.sekkin.lk/payment/payhere/cancel` |
| Payzy | `PAYZY_ENABLED=true`, `PAYZY_TEST_MODE=on`, `PAYZY_SHOP_ID`, `PAYZY_SHOP_SECRET`, `PAYZY_CHECKOUT_ALLOWED_HOSTS` containing only provider-confirmed hosted payment page hostnames |
| Payzy URLs | `PAYZY_RESPONSE_URL=https://api.sekkin.lk/api/payments/payzy/return`, `PAYZY_BROWSER_RETURN_URL=https://www.sekkin.lk/payment/payzy/return`. The sandbox checkout URL must use `/checkout/custom-checkout` and the same approved API host as `PAYZY_STATUS_TEST_BASE_URL`. See [Payzy configuration](PAYZY_INTEGRATION_STATUS.md). |

Use the verified HTTPS domains for the environment being tested. The URLs above show this store’s deployed paths. Keep callback traffic for test orders on the intended test backend. Never change the live confirmation flags just to make a badge appear.

4. Deploy the backend and recreate all instances with their intended environment. No schema change is required for this availability update. Look for `Hosted checkout access=ALL_SIGNED_IN_USERS` in the startup log. It reports each gateway’s configuration result and mode without credentials. A successful GitHub build alone cannot confirm that the VPS is serving it.
5. Open each availability URL on the live API. A signed-out request should include `"access":"ALL_SIGNED_IN_USERS"` and `"reason":"SIGN_IN_REQUIRED"`. If the access field is missing, compare the deployed commit with GitHub, check the deployment webhook and confirm the reverse proxy serves the updated process on every instance.
6. Signed-in customers and administrators can use configured gateways in both Cart and Buy Now. Customer access leaves sandbox and live settings unchanged.

## Evidence from 1 January 2027

The public API returned HTTP 200 with `available: false` and no reason for both signed-out requests. Both responses had no-store and varied by Authorization. These observations cannot establish the cause of an earlier admin failure. The local backend file had Payzy configured for admin sandbox testing and no PayHere settings. Production merchant settings and authenticated session logs were unavailable for this review.

Local tests exercised both endpoints with an isolated database, including an admin changing to a customer and a revoked session. Browser tests used synthetic responses for a slow request, server errors, reconnect, retry, a missing credential, switching accounts, and an access denial at submission. No live orders or payment requests were sent.
