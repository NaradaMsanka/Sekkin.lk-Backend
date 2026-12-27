# Restore bank transfer checkout and banner management

The frontend uses `https://api.sekkin.lk`. On 24 December 2026, read-only checks found:

The same route mismatch was observed again on 27 December. See the [current payment review](PAYMENT_RELEASE_READINESS.md) for fixes, end-to-end verification and remaining public-launch requirements.

| Request | Observed result |
| --- | --- |
| `GET /api/store/delivery-fee` | 200, LKR 400 delivery fee |
| `GET /api/store/banners` | 401, although the current backend permits public access |
| `OPTIONS /api/orders/direct/bank-transfer` | 404 |
| `OPTIONS /api/orders/bank-transfer` | 200, `Allow: GET,HEAD,OPTIONS`, without POST |
| `OPTIONS /api/admin/banners` | 404 |
| `OPTIONS /api/admin/banners/upload` | 404 |

These results are consistent with an older backend release or the API domain reaching the wrong service. OPTIONS is a route-discovery diagnostic; it does not prove that authenticated checkout or image storage works. Confirm the deployed commit, branch, connected repository, domain destination and startup logs on the backend host. Both features already exist in the current backend repository. A frontend-only deployment cannot restore these missing server routes.

## Release order

1. Review the intended PostgreSQL database and its existing schema. Apply any missing [homepage banner migration](migrations/2026-12-17-homepage-banners.sql), then the [bank transfer migration](migrations/2026-12-24-bank-transfer.sql), through the database's normal SQL administration process. These files are not executed automatically at startup. Keep `JPA_DDL_AUTO=validate`; existing orders retain their saved totals and payment states.
2. On the backend host, verify `CHECKOUT_ENABLED=true` if ordering is intended to be open, and that `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, and `CLOUDINARY_API_SECRET` are configured. A developer's local `.env` does not configure the deployed service. Preserve the existing database, JWT and CORS configuration.
3. Deploy the latest tested Backend revision to the service behind `https://api.sekkin.lk`. Confirm the deployed commit contains `OrderController` bank transfer routes, `HomepageBannerController`, and the corresponding security rules. Inspect startup logs for schema-validation failures. Verify that the custom domain reaches that deployment.
   The backend must also expose public `GET /api/payments/bank-transfer/availability`, returning `{"available":true}` when ordering is open. Deploy this endpoint before the updated frontend; a missing or unavailable endpoint disables bank transfer selection.
4. Run the read-only release check from the Backend directory:

   ```powershell
   .\scripts\Test-CheckoutBannerRelease.ps1 -ApiBaseUrl https://api.sekkin.lk
   ```

5. Deploy the frontend changes, reload the site and sign in with an administrator account. Retry banner loading, upload a supported image, save it, and verify it appears on the homepage. Verify the configured Cloudinary storage with that authorized upload.
6. With an approved customer test order, verify both Buy now and cart bank transfer checkout. LKR 7,800 merchandise with no coupon must show LKR 390 bank transfer savings, LKR 400 delivery and LKR 7,810 payable. The resulting order must stay `PENDING` until staff verify the transfer; the bank account, order reference and WhatsApp slip link appear after placement. An acknowledgement is not proof of payment.

No production orders, uploads, schema changes or deployments were performed during the diagnosis. The release checker uses GET and OPTIONS only. Its passing result does not replace authenticated post-release verification.
