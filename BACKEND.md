# JB Solar backend — first API slice

This Spring Boot backend provides a secured REST API for the admin portal and vendor-agent app. It covers login, vendor agents, vendors, farmers, policy plans, and policies, including role-scoped updates, a recycle bin, and administrator Excel exports.

## Run locally

Requirements: Java 21+ and PostgreSQL. Create a database named `jbsolar`, then set environment variables before starting. For local runs, Spring also imports an optional `.env` file from the project root; keep credentials there and out of source control. Environment variables already set by the operating system take precedence.

For an existing database, apply [`database-migrations/20261128_database_generated_codes.sql`](./database-migrations/20261128_database_generated_codes.sql) once before using this version. It aligns the code columns—including `farmers.customer_code`—and their database defaults with [`database.sql`](./database.sql); Hibernate's `update` mode does not add these defaults. If both `customer_code` and `farmer_code` contain different non-null values, the migration stops so those values can be reconciled before retrying.

For existing databases, apply [`database-migrations/20261206_store_phonepe_checkout_token.sql`](./database-migrations/20261206_store_phonepe_checkout_token.sql) to support retrying a pending PhonePe checkout without creating another payment.

- `DB_URL` — defaults to `jdbc:postgresql://localhost:5432/jbsolar`
- `DB_HOST`, `DB_PORT`, and `DB_NAME` — alternatively configure the PostgreSQL host, port, and database name separately; `DB_URL` takes precedence when set
- `DB_USERNAME` and `DB_PASSWORD` — default to `postgres` / `postgres`
- `JWT_SECRET` — **required in non-local environments**, at least 32 bytes; the checked-in fallback is development-only
- `IDENTITY_HASH_KEY` — **required in non-local environments**, at least 32 bytes and kept stable; HMACs Aadhaar numbers for unique matching without retaining Aadhaar plaintext
- `CORS_ALLOWED_ORIGINS` — comma-separated admin web origins; defaults to `http://localhost:3000`
- `SERVER_ADDRESS` — server bind address; defaults to `0.0.0.0` so a phone on the local network can reach the development server. Restrict access with your firewall.
- `OCI_NAMESPACE`, `OCI_REGION`, `OCI_BUCKET`, `OCI_ACCESS_KEY_ID`, and `OCI_SECRET_ACCESS_KEY` — configure Oracle Cloud Infrastructure Object Storage. Create a private bucket and an OCI Customer Secret Key; the access key ID and secret are that key's values. The endpoint is derived from namespace and region as `https://<namespace>.compat.objectstorage.<region>.oci.customer-oci.com`; set `OCI_OBJECT_STORAGE_ENDPOINT` only when using a custom endpoint. Keep credentials in deployment secrets.
- `APP_STORAGE_MAX_BYTES` — limits app-tracked uploaded and pending file sizes; defaults to 20 GB (20,000,000,000 bytes), matching the OCI Always Free Object Storage allowance. Set it lower if the bucket shares that allowance with other data. OCI account-level usage is not visible to the app, so monitor it in OCI as well.
- `UPLOAD_CLEANUP_DELAY_MS` — abandoned pending uploads are removed after 24 hours; cleanup runs hourly by default, configurable with this delay in milliseconds
- `PHONEPE_CLIENT_ID`, `PHONEPE_CLIENT_SECRET`, `PHONEPE_CLIENT_VERSION`, `PHONEPE_MERCHANT_ID`, `PHONEPE_ENV`, `PHONEPE_REDIRECT_URL`, `PHONEPE_WEBHOOK_USERNAME`, and `PHONEPE_WEBHOOK_PASSWORD` — PhonePe Standard Checkout credentials and settings. `PHONEPE_CLIENT_VERSION` defaults to `1`; `PHONEPE_ENV` defaults to `SANDBOX` and should be `PRODUCTION` for live payments. Configure the webhook username and password identically in PhonePe's webhook settings. Keep all credentials in deployment secrets or the local `.env`, never in source control.
- `APP_ADMIN_MOBILE` and `APP_ADMIN_PASSWORD` — optionally create the first admin on startup; set both together
- `DDL_AUTO` — defaults to `update` for local development; production should use versioned migrations and `validate`

API request logs include method, path, status, duration, and bounded JSON bodies with credentials and personal details redacted. Non-JSON payloads, PhonePe webhook bodies, and streamed exports are omitted.

Run with `mvnw.cmd spring-boot:run` on Windows or `./mvnw spring-boot:run` on macOS/Linux. The app listens on port 8080 by default (`PORT` overrides it).

## Runtime capacity and request limits

The application uses a small default database pool (`DB_POOL_MAX_SIZE=5`, `DB_POOL_MIN_IDLE=1`, and a 20-second `DB_CONNECTION_TIMEOUT_MS`) and caps embedded Tomcat at 50 request threads and 100 connections. Spring MVC async responses (including streamed Excel downloads) have a five-minute timeout by default; override it with `ASYNC_REQUEST_TIMEOUT_MS` if needed. These defaults suit a small deployment; override them with the corresponding environment variables when sizing a larger instance. Hibernate batch-fetches lazy associations in groups of 32, and paged policy/agent results load their related entities together to avoid per-row database queries.

API traffic is limited per application instance using fixed one-minute windows: 10 login attempts per client address, 120 requests per authenticated user, 60 requests per unauthenticated client address, and 10 exports per authenticated user. Rejected requests return `429 Too Many Requests` with `Retry-After`. The limiter keeps a bounded in-memory client table, so limits are per instance rather than shared across replicas; use a trusted edge gateway or distributed limiter when global limits are required. IP-based limits use the servlet remote address, so configure trusted proxy address forwarding at the edge if the application is behind a proxy that masks client addresses.

Excel HTTP downloads stream the generated workbook to the response rather than buffering the complete file in application heap. Direct service calls used by tests and other in-process clients retain the byte-array export method.

## Deploy on Render

1. Push this repository to GitHub, then in Render select **New > Blueprint** and connect the repository. Render reads [`render.yaml`](./render.yaml) to create the Docker web service and PostgreSQL database.
2. During setup, provide `APP_ADMIN_MOBILE` and `APP_ADMIN_PASSWORD` for the first administrator. Set `CORS_ALLOWED_ORIGINS` to the exact origin(s) of the deployed frontend, comma-separated; for example, `https://admin.example.com`. These values can also be changed in the web service's Environment settings later.
3. Deploy the Blueprint. Render generates `JWT_SECRET` and wires the PostgreSQL connection automatically. The service health check uses `/actuator/health`.
4. Open the deployed service's `https://<service-name>.onrender.com/swagger-ui/index.html` to verify the API, then log in using the administrator credentials configured above.

The Blueprint uses free Render plans as a starting point; review their current limits and upgrade if needed. It sets `DDL_AUTO=update` so a fresh database is initialized automatically. Hibernate schema updates are not a substitute for production migrations; add and apply versioned migrations before relying on this for production data. Keep the database and service in the same Render region.

## Swagger / OpenAPI

When the backend is running, open Swagger UI at `http://localhost:8080/swagger-ui/index.html`. The OpenAPI JSON document is available at `http://localhost:8080/v3/api-docs`. In Swagger UI, use **Authorize** and enter `Bearer <accessToken>` after logging in to call protected endpoints.

For tests, the `test` profile uses an in-memory H2 database; run `mvnw.cmd test`.

### Expo development networking

Set the Expo app's API base URL to an address reachable from the device:

- Expo Web on the same computer: `http://localhost:8080`
- Android emulator: `http://10.0.2.2:8080`
- Expo Go on a physical phone: `http://<development-computer-LAN-IP>:8080`; keep both devices on the same Wi-Fi and allow Java/Spring Boot through the computer firewall

On a physical phone, `localhost` points to the phone, not the development computer. Native Expo requests are not subject to browser CORS. Expo Web at `http://localhost:8081` is included in the default CORS origins; if `CORS_ALLOWED_ORIGINS` is explicitly set, add that exact origin.

## Authentication

Admin web login: `POST /api/v1/auth/login`

Vendor-agent mobile login: `POST /api/v1/auth/agent/login`

```json
{ "mobile": "9000000000", "password": "your-password" }
```

Use the returned access token in `Authorization: Bearer <accessToken>`. Tokens expire after `JWT_EXPIRATION_SECONDS` (one hour by default). Passwords are stored as BCrypt hashes. Admin-only endpoints enforce the `ADMIN` role; agent data is scoped to that agent's vendor.

## Implemented endpoints

| Method | Endpoint | Access |
|---|---|---|
| POST | `/api/v1/auth/login` | Public; administrators only |
| POST | `/api/v1/auth/agent/login` | Public; vendor agents only |
| GET, POST, PUT, DELETE | `/api/v1/vendors[/{id}]` | Admin; vendor agents may GET only their own `/api/v1/vendors/{id}` company details |
| PATCH | `/api/v1/vendors/{id}/status?status=ACTIVE` | Admin |
| GET, POST, PUT, DELETE | `/api/v1/agents[/{id}]` | Admin; authenticated agents may search the collection but only see their own profile |
| GET, POST, PUT, DELETE | `/api/v1/farmers[/{id}]` | Authenticated; agents can search/read farmers across vendors, but can create/update/delete only within their vendor |
| GET, POST, PUT, DELETE | `/api/v1/policy-plans[/{id}]` | Read: authenticated; write: admin |
| PATCH | `/api/v1/policy-plans/{id}/status?status=ACTIVE` | Admin |
| GET, POST, PUT, DELETE | `/api/v1/policies[/{id}]` | Authenticated; agents limited to their vendor |

| POST | `/api/v1/mobile/files/upload-url` | Vendor agent; own farmer or policy resource |
| POST | `/api/v1/mobile/files/{id}/complete` | Upload owner |
| GET | `/api/v1/mobile/files?resourceType=...&resourceId=...` | Vendor agent; own farmer or policy resource |
| GET | `/api/v1/policies/{id}/files` | Administrator; policy file metadata and temporary view URLs |
| POST | `/api/v1/policies/{policyId}/payments/phonepe-order` | Vendor agent for own vendor or admin; returns PhonePe checkout order details |
| GET | `/api/v1/payments/{paymentNumber}/status` | Vendor agent for own vendor or admin; synchronizes status with PhonePe |
| GET | `/api/v1/payments/{paymentNumber}/status-with-invoice` | Synchronizes PhonePe status and returns invoice details with the status when payment succeeds |
| POST | `/api/v1/payments/phonepe/webhook` | PhonePe callback; authenticated by the configured webhook credentials/signature |
| GET | `/api/v1/policies/{policyId}/invoice` | Vendor agent for own vendor or admin; usable by the mobile app |
| GET | `/api/v1/invoices` | Paginated invoices; vendor agents see only their vendor's active-policy invoices; usable by the mobile app |
| GET | `/api/v1/invoices/{invoiceId}` | Vendor agent for own vendor or admin; usable by the mobile app |
| GET | `/api/v1/recycle-bin` | Admin |
| POST | `/api/v1/recycle-bin/{resource}/{id}/restore` | Admin |
| DELETE | `/api/v1/recycle-bin/{resource}/{id}` | Admin; permanent purge |
| GET | `/api/v1/exports` or `/api/v1/exports/{resource}` | Admin; downloads `.xlsx` |

Agent create and update requests accept an optional `areaCode` (up to 30 characters) to identify the area assigned to an agent. Agent responses include this value; it can also be used in agent search and sorting. Existing agents may leave it unset. Add the nullable `area_code VARCHAR(30)` column to `vendor_agents` in a versioned migration when upgrading an existing production database; local `DDL_AUTO=update` adds it automatically.

Collection endpoints return a `PageResponse` with `content`, `page` (zero-based), `size`, `totalElements`, `totalPages`, `first`, and `last`. All paged list endpoints accept `page` (default `0`), `size` (default `25`, maximum `100`), `sort`, and `direction` (`asc` or `desc`; defaults to `createdAt` descending), and stable ID tie-breaking is applied. Invalid page bounds, sort fields, directions, date ranges, and status values return `400`. Farmer collection search also matches an exact 12-digit Aadhaar number against its keyed HMAC; Aadhaar plaintext is never stored or returned.

Policy create and update requests may include optional `pumpPowerHp` and `motorHeadMeters` decimal values. Both must be positive when provided and support up to six integer digits and two decimal places; policy responses and exports include them. They are policy/pump-set details, not farmer details. For example, include `"pumpPowerHp": 5.5` and `"motorHeadMeters": 100` in a policy request.

Filters available to collection and export endpoints:

| Query parameter | Applies to | Meaning |
|---|---|---|
| `search` | All datasets | Case-insensitive partial search across that resource's names/identifiers and relevant text fields |
| `status` | Vendors, agents, policy plans, policies | Exact status such as `ACTIVE`, `INACTIVE`, `PENDING`, or `CANCELLED` |
| `createdFrom`, `createdTo` | All datasets | Inclusive UTC calendar-date bounds on `createdAt`, formatted `YYYY-MM-DD` |
| `vendorId` | Agents, farmers, policies | Optional vendor filter; agent farmer searches are not restricted to their own vendor |
| `activeOnly` | Policy plans | Defaults to `true`; set `false` to include inactive plans or filter for `status=INACTIVE` |

For example, `/api/v1/policies?page=0&size=50&status=PENDING&search=JB-POL&sort=startDate&direction=asc` returns the first page of matching pending policies. Export endpoints accept the same filter and sorting parameters and export every matching row (rather than only the requested page), using `size` as their bounded database batch size. For `/api/v1/exports` (all sheets), the shared sort fields are `createdAt`, `updatedAt`, `id`, and `status`; Farmers and Invoices have no status field, and Invoices have no `updatedAt` field, so unsupported sheet sorts fall back to creation date. A status filter applies only to sheets with a status column; Farmers and Invoices have no status property.

Agent registration takes `vendorId`, `fullName`, `mobile`, and `initialPassword`. Ten-digit Indian agent numbers are canonicalized to `+91...`; international numbers with an explicit country code retain E.164 form. Numbers are normalized before insert/login and protected by the database uniqueness constraint. Farmer registration requires a 12-digit `aadhaarNumber`; the server stores only a keyed HMAC-SHA256 digest with a unique index, never returns the number, and requires a stable secret via `IDENTITY_HASH_KEY`. Farmer creation derives the creating agent from the token; clients cannot set ownership. Policy creation retrieves plan pricing from the database, computes GST on the server, and starts the policy as `PENDING`.

For farmer documents, request an upload URL with `resourceType=FARMER`, farmer ID, file name, MIME type, and size (maximum 10 MiB); `purpose` is optional and defaults to `FARMER_DOCUMENT`. For policy evidence, use `resourceType=POLICY` with the policy ID and `purpose=CUSTOMER_SIGNATURE` or `purpose=PUMP_SET_IMAGE`; these purposes accept image MIME types only. The agent JWT must own the policy's vendor. Agents may register policies for any active farmer, regardless of which vendor the farmer was created under. Agents can search and read farmers across vendors, but farmer writes and farmer document uploads remain scoped to the agent's vendor. Before resuming a policy, call `GET /api/v1/mobile/files?resourceType=POLICY&resourceId={policyId}` and use the returned `purpose` values to skip evidence already uploaded; this list includes completed evidence uploaded by other agents of the same vendor. Re-requesting an upload URL for a pending policy evidence with matching filename, content type, and size reuses its `fileId` and storage key with a fresh URL. A request for an already uploaded evidence purpose returns `409 policy_evidence_already_uploaded`; refresh the file list and continue from the next evidence stage. The backend creates a server-generated key under the shallow `policies/{policyId}/{objectId}` or `farmers/{farmerId}/{objectId}` layout and a pending metadata record, then returns `fileId`, `uploadUrl`, and `expiresAt`. The URL is HTTPS, expires after 10 minutes, and signs only the host to avoid signature changes from native clients normalizing upload headers. The app PUTs raw bytes directly to the configured private OCI bucket and should send its `Content-Type`; upload size and content type are verified from OCI at completion because neither is trusted merely from the signed URL. Invalid objects are removed before reporting completion failure. Repeated completion returns the same metadata without rechecking storage. Pending records and any objects at their keys are cleaned up after 24 hours. Uploaded-file metadata includes a one-hour signed `viewUrl` and `viewUrlExpiresAt`. Administrators can list policy evidence and obtain these URLs from `GET /api/v1/policies/{id}/files`; URLs open inline in a browser for image previews or click-through. The application does not receive or store file bytes.

When upgrading an existing database that was initialized from the earlier `database.sql`, Hibernate adds the policy detail and upload purpose columns, but the old `stored_files` resource-type check may still allow only farmers. After backing up the database, run:

```sql
ALTER TABLE stored_files DROP CONSTRAINT IF EXISTS stored_files_resource_type_check;
ALTER TABLE stored_files ADD CONSTRAINT stored_files_resource_type_check
    CHECK (resource_type IN ('FARMER', 'POLICY'));
```

**OCI Object Storage uploads are direct:** the backend returns a presigned URL; the mobile/web app sends binary bytes directly to that URL with HTTP `PUT` and the signed `Content-Type`. Do not send base64 or multipart file bytes to Spring Boot. After the PUT, call the completion endpoint so the backend verifies OCI object metadata. Keep the OCI bucket private; signed upload and view URLs grant temporary access only to one object. For browser uploads, configure OCI bucket CORS for the exact web origin, `PUT`, and `Content-Type`; native Android/iOS uploads are not governed by browser CORS. The application-side size ceiling counts completed files and pending upload reservations, but does not include objects placed in the bucket outside this app. OCI Object Storage has virtual folders rather than real directories: permanently purging a policy deletes every stored object and metadata record under `policies/{policyId}/`, which removes that policy's folder prefix. Soft-deleting a policy keeps its files so the recycle-bin restore flow remains intact.

OCI setup references: [Object Storage overview](https://docs.oracle.com/en-us/iaas/Content/Object/Concepts/objectstorageoverview.htm), [S3 compatibility API](https://docs.oracle.com/en-us/iaas/Content/Object/Tasks/s3compatibleapi.htm), and [Customer Secret Keys](https://docs.oracle.com/en-us/iaas/Content/Identity/Tasks/managingcredentials.htm#CustomerSecretKeys). Create the namespace and bucket in the selected region and provide a Customer Secret Key and credentials to the backend.

PhonePe Standard Checkout starts with `POST /api/v1/policies/{policyId}/payments/phonepe-order`; the response includes `paymentNumber`, `merchantId`, `orderId`, and `token` for the client SDK. The mobile app polls `GET /api/v1/payments/{paymentNumber}/status-with-invoice`, which returns payment status and, once successful, the invoice with its payment status and references in one response. The legacy `GET /api/v1/payments/{paymentNumber}/status` route remains available. The server checks PhonePe's Order Status API and only activates a policy and creates its invoice after PhonePe reports a completed order with the expected amount. PhonePe callbacks are signature/credential validated and then independently checked against the Order Status API. Repeated status checks and callbacks do not create duplicate invoices. Configure PhonePe's callback URL as `https://<your-api-host>/api/v1/payments/phonepe/webhook` and set matching webhook username/password values in PhonePe and the backend. The policy invoice API remains available for invoice-only consumers; PDF generation is not included.

DELETE on vendors, agents, farmers, policy plans, and policies moves records to the recycle bin by setting `deleted_at`; it does not cascade through foreign keys. Deleted rows are omitted from normal lists and cannot be used in new policies. The administrator can restore a record or permanently purge it. Purge is rejected with `409 Conflict` when modeled child records still refer to it; purge dependent records first, and database constraints also protect references such as payments and invoices. This keeps policy/payment history safe across multiple joins. Restoring a vendor does not restore separately deleted agents or records. Only pending policies can be edited; prices and GST are recalculated from the selected active plan.

Excel exports include active (non-recycled) rows only. `/api/v1/exports` creates one workbook with Vendors, Agents, Farmers, Policy plans, Policies, and Invoices sheets; `/api/v1/exports/invoices` downloads just the Invoices sheet. The singular-resource endpoint creates a workbook containing that data sheet. Exports are administrator-only, use paged database reads and streaming workbook output, and are capped at 100,000 rows per sheet. Responses disable browser caching.

## Still to integrate

PhonePe payment processing is integrated; PDF invoices, service requests/visits, and audit logs remain future work. The payment status-with-invoice endpoint lets the mobile app poll status and receive the invoice in the same response after successful payment, avoiding a separate invoice request. For an existing database, `aadhaar_hash` is nullable in the JPA mapping so existing records can be migrated safely; new API registration requires it. Backfill keyed hashes from a controlled, authorized Aadhaar collection/reconciliation process, then apply a versioned migration making it `NOT NULL`. Never place Aadhaar plaintext in this schema. Also canonicalize existing user mobile values and resolve collisions before relying on canonical E.164 uniqueness behavior. Deploy versioned migrations for these changes and the newly added payment/invoice/file tables and uniqueness constraints; the supplied SQL is the fresh-schema baseline. JPA's local `update` mode is only for development, not a production migration strategy.
