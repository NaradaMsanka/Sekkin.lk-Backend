# SEKKIN.LK backend

Spring Boot API for a cosmetics store, with a React storefront in the separate frontend repository. The project includes customer accounts, products/categories, carts, COD orders, reviews, image management and administrator operations.

## Run the submission demo

Requires Java 21 and PowerShell. Maven is supplied by the wrapper; the first run needs internet access to download dependencies.

```powershell
.\start-demo.ps1
```

This starts the API at `http://localhost:8080`, prints a temporary administrator email/password and adds three clearly labelled sample products. The explicit `demo` Maven/Spring profiles use an in-memory H2 database. Accounts, carts, orders and products disappear when the backend stops. The demo does not need PostgreSQL, Docker, Cloudinary or hosted services.

`start-demo.ps1` limits Maven and Spring's Java heaps for machines with limited free RAM. Run it in its own PowerShell terminal; start the frontend with `npm run dev:demo` in another. The normal `start-local.ps1` uses `Backend/.env`, which in this workspace selects a remote PostgreSQL host and needs its matching schema and credentials. Use the demo script when you want to run the app entirely on this computer.

To develop with the PostgreSQL database configured in `Backend/.env`, run `.\start-local.ps1`, then `npm run dev:local` from `Frontend/frontend` in a second terminal. This frontend mode points to the API on port 8080. Running Maven directly does not load `.env`; use the script or configure the same variables in your IDE.

Start the frontend separately with `npm ci` and `npm run dev:demo` from its repository root (`Frontend/frontend` in this workspace). Open `http://localhost:5173`; sign in with the printed account and visit `/admin`. Register a separate customer for the cart/order demonstration.

See [the demo and submission guide](docs/DEMO_SUBMISSION.md) for the walkthrough, validation results, submission checklist and remaining limitations.

## Implemented features

- Registration/login, BCrypt passwords, JWT authentication, `ADMIN`/`USER` authorization, account disabling and session revocation.
- Product/category operations, stock and discounts, product images and review eligibility.
- Customer cart operations and server-calculated pricing.
- Authenticated cart and direct COD checkout, a single LKR 400 delivery fee, product-specific promo codes and UUIDv4 retry protection.
- Customer order history; administrator acceptance, fulfilment transitions, cancellation and separate COD collection recording.
- Validation, request throttling and isolated service/security/persistence tests.

## PostgreSQL configuration

If bank transfer checkout fails and the admin banner list cannot load, follow the [checkout and banner release guide](docs/CHECKOUT_BANNERS_RELEASE.md). It covers the required migrations, backend release and read-only route checks.

The [payment release review](docs/PAYMENT_RELEASE_READINESS.md) records bank transfer verification, gateway fixes, test results and the remaining live-release and business-approval requirements.

For intermittent PayHere or Payzy availability, use the [admin checkout troubleshooting guide](docs/HOSTED_PAYMENT_AVAILABILITY.md). It covers the status messages, backend settings and release checks for both gateways.

Use [.env.example](.env.example) as a variable checklist. Spring Boot does **not** automatically load that file: set the values in your IDE or process/hosting environment. A private server-only `JWT_SECRET` of at least 32 bytes is required. No production administrator or default signing secret is supplied.

Run `./mvnw spring-boot:run` (Windows: `.\mvnw.cmd spring-boot:run`) after configuring the database. For an explicitly disposable local database, `JPA_DDL_AUTO=update` can create the initial schema. Existing databases default to validation.

Review [the additive order/session migration](docs/migrations/2026-11-16-order-session-safety.sql) against the intended database before deploying the updated entities. It is not executed at startup. Do not use `create` or `create-drop` with production data.

For promo codes, run [the product promotions migration](docs/migrations/2026-11-24-product-promotions.sql) before deploying this backend. It adds promo-code storage and order discount snapshots without changing historical order amounts. No codes are seeded automatically. In the admin dashboard, open **Promo codes**, create a code, enter its percentage, select eligible products, and save it as active. Codes ignore surrounding whitespace and letter case. Discounts apply to the selected products at their current selling prices; delivery remains LKR 400. Editing or disabling a code does not alter existing orders.

For homepage banners, apply [the banner migration](docs/migrations/2026-12-17-homepage-banners.sql) to the intended PostgreSQL database before deploying with `JPA_DDL_AUTO=validate`. It creates the banner table and registers the two existing images, now stored in Cloudinary. The backend process needs `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, and `CLOUDINARY_API_SECRET`; the local `.env` file is not loaded automatically. The public `GET /api/store/banners` route shows active banners. Administrators can upload desktop/mobile images, add, edit, hide, reorder, and remove banners through `/api/admin/banners`.

For bank transfer checkout, apply [the bank transfer migration](docs/migrations/2026-12-24-bank-transfer.sql) before running the updated backend against an existing database. It adds the discount snapshot and administrator verification fields without changing historical totals. Bank transfer gives 5% off merchandise after any promo code; delivery is unchanged. Customers receive an order reference and bank details, then send their payment slip via WhatsApp. An administrator must verify the exact amount before accepting the order.

The existing Docker Compose setup is local development configuration with local database credentials. Set `JWT_SECRET` before `docker compose up --build`; checkout remains disabled unless explicitly enabled. The submission demo uses the separate script above.

`PORT` is supplied by Render (local default `8080`). `CORS_ALLOWED_ORIGINS` accepts explicit comma-separated origins. Cloudinary credentials remain on the backend; see [Cloudinary setup](CLOUDINARY_SETUP.md).

Ordering defaults to disabled outside the explicit demo (`CHECKOUT_ENABLED=false`). Enable it only after reviewing the matching frontend, schema, credentials and checkout behaviour. COD and bank transfer are available through checkout; Payzy and PayHere require their separate configured availability settings. Administrator acceptance, bank verification and cash collection are separate operations. Demo startup disables hosted payment providers.

## Verification

```powershell
.\mvnw.cmd -B test
.\mvnw.cmd -B package
```

The normal test suite uses isolated fixtures. Real PostgreSQL tests additionally require `SEKKIN_RUN_POSTGRES_TESTS=true` and `SEKKIN_POSTGRES_TEST_URL=jdbc:postgresql://127.0.0.1:PORT/sekkin_release_test`, with an empty disposable database marked `SEKKIN_DISPOSABLE_RELEASE_VERIFICATION`. CI provisions it. H2 demo success does not establish PostgreSQL migration/concurrency correctness.

## Main API routes

| Route | Purpose |
| --- | --- |
| `POST /api/auth/register`, `POST /api/auth/login` | Customer accounts |
| `POST /api/auth/forgot-password`, `POST /api/auth/reset-password` | Email password recovery |
| `GET /api/products`, `GET /api/categories` | Public catalog |
| `GET /api/cart`, `POST /api/cart/items` | Authenticated customer cart |
| `POST /api/orders` | Authenticated cart checkout |
| `POST /api/orders/direct` | Direct COD order request |
| `POST /api/checkout/quote` | Authenticated product-based promo validation and price preview |
| `GET/POST /api/admin/promotions`, `PUT /api/admin/promotions/{id}` | Administrator promo-code management |
| `GET /api/orders` | Current customer's orders |
| `GET /api/admin/dashboard`, `GET /api/admin/orders` | Administrator reporting |
| `POST /api/admin/orders/{id}/accept` | Administrator order acceptance |
| `POST /api/admin/orders/{id}/cod-collection` | Record verified COD collection |

Order creation requires an `Idempotency-Key` UUIDv4 header. The frontend manages retry keys.

Password recovery uses the existing BCrypt/JWT system and Resend SMTP. It requires an additive SQL migration and backend runtime secrets before enabling email. See [password recovery setup, deployment and verification](docs/PASSWORD_RESET.md). Nothing is deployed automatically.
