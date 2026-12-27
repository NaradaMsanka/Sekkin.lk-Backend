# Payment review and release readiness

Reviewed 27 December 2026. The bank transfer flow is verified against the real local API and an isolated, temporary H2 database. The live website has not been changed or approved for public launch.

## Changes

- Bank transfer now has a public, noncached availability endpoint: `GET /api/payments/bank-transfer/availability`. It follows `CHECKOUT_ENABLED`. Both checkout forms require a successful response before bank transfer can be selected or submitted. An unavailable server preserves the selected method and customer details, offers Retry, and does not silently submit a COD order.
- Checkout validates the receipt against the chosen payment method and displayed total. Buy now quantity controls are disabled while an order is being submitted. Pressing Enter in the promo field applies the code instead of placing an order.
- Bank transfer payment verification requires reserved inventory, the exact stored total and a statement reference. Verification and order acceptance remain separate administrator actions. The admin UI follows the same payment and inventory rules as the server. Customer requests cannot verify payments.
- Order, admin payment and hosted checkout controllers return useful validation/conflict messages while retaining HTTP status and retry headers.
- Docker Compose now passes the configured Cloudinary variables to the backend container, so banner uploads can use the configured storage. PayHere return/cancel pages receive the same no-store, no-referrer and noindex hosting headers as Payzy returns.
- PayHere chargebacks remain recorded when older success, pending or failure callbacks arrive. Chargebacks must match the stored payment identity, merchant, amount and currency; mismatches require review. Stale callbacks preserve successful payment metadata. Notifications and cart cleanup now lock order/payment rows in the same order. PayHere's callback status definitions are documented in the [official Checkout API](https://support.payhere.lk/api-&-mobile-sdk/checkout-api).

No change enables a sandbox gateway for public fulfilment, marks a transfer paid from a customer slip, or substitutes COD when bank transfer fails.

## Verification

| Check | Result |
| --- | --- |
| Full backend suite | 348 passed; 17 environment-dependent tests skipped; zero failures/errors |
| Frontend tests | 70 passed |
| Frontend lint and build | Passed; existing large-bundle warning remains |
| Desktop/mobile browser regression | Passed at 1440px and 390px, including missing-route feedback, availability Retry, keyboard submission guards, receipt instructions and banner upload/save with synthetic API responses |
| Real local API/browser checkout | Passed with temporary accounts, catalog and orders in the guarded H2 demo |
| Local read-only release check | Passed, including bank availability and public banners |
| Merchant readiness check | Failed with 27 unresolved policy/owner sign-off items |
| Production dependency advisory audit | Incomplete: npm's advisory endpoint request failed; no clean vulnerability result is claimed |

The real local API/browser check covered:

1. LKR 7,800 merchandise: LKR 390 bank savings plus LKR 400 delivery gives LKR 7,810. The new order is pending payment and provides the order reference and WhatsApp slip link.
2. Repeating the same direct checkout key returns the original order and reserves stock once. Database concurrency tests also cover simultaneous bank retries and simultaneous administrator verification.
3. A cart with LKR 15,600 merchandise and a 10% promo receives LKR 1,560 coupon savings, then LKR 702 bank savings. Delivery stays LKR 400 and the total is LKR 13,738. The purchased cart is cleared only after creation.
4. Customer payment verification, premature order acceptance and an incorrect transfer amount are rejected. The admin UI records the exact verified amount, then accepts the order separately; the customer reads the saved payment/fulfilment states.
5. Transfer instructions survive a customer history reload. Cancelling an unpaid transfer restores inventory; the cancelled order cannot subsequently be marked paid by the verification action.

Browser scripts and screenshots are in the shared workspace's `ui-review/payment-banner-fixes` directory. They use local or synthetic services and are not evidence of a real bank settlement, gateway charge, production image upload or production database migration.

## Remaining work before public launch

The live API was rechecked on 27 December and still differs from the current source:

| Request | Live observation |
| --- | --- |
| `GET /api/store/delivery-fee` | 200 |
| `GET /api/payments/bank-transfer/availability` | 401; the new public availability endpoint has not been released on this API |
| `GET /api/store/banners` | 401, despite the current source permitting public GET |
| `OPTIONS /api/orders/direct/bank-transfer` | 404 |
| `OPTIONS /api/orders/bank-transfer` | Allow header lacks POST |
| `OPTIONS /api/admin/banners/upload` | 404 |

Confirm the backend service, custom-domain destination and deployed commit, then release the tested backend before this frontend. Apply only missing schema migrations to the intended PostgreSQL database: [order/session](migrations/2026-11-16-order-session-safety.sql), [promotions](migrations/2026-11-24-product-promotions.sql), [Payzy](migrations/2026-12-09-payzy-payment-transactions.sql), [store settings](migrations/2026-12-14-store-settings.sql), [PayHere](migrations/2026-12-17-payhere-payments.sql), [banners](migrations/2026-12-17-homepage-banners.sql), and [bank transfer](migrations/2026-12-24-bank-transfer.sql). These SQL files do not run automatically. Keep the production schema mode at validation. See the [release procedure](CHECKOUT_BANNERS_RELEASE.md).

Local backend configuration currently has no PayHere merchant credentials. Payzy is enabled only for administrator sandbox testing; live confirmation and amount-basis confirmation are absent. These are observations about the local configuration, not authenticated observations about the deployed merchant account. Keep unavailable gateways disabled until the provider configuration and callbacks are verified on the actual host.

The frontend's `business.json` still contains unresolved refund, privacy and terms decisions, and `policiesApproved`, `catalogReviewed`, and `paymentSafetyReviewed` remain false. An owner must supply the actual business policies and approve the reviewed content. No policy decisions or approvals have been fabricated. Re-run `npm run check:merchant` before claiming public or merchant readiness.

After the reviewed backend/schema release, run `scripts/Test-CheckoutBannerRelease.ps1`, then perform an authorized live checkout and settlement verification. Route discovery alone cannot verify real gateway settlement or Cloudinary storage. Database migration execution, production deployment, live merchant credentials, bank settlement and owner sign-offs remain unverified.
