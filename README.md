# BaseKt

**A modular backend and admin toolkit for Ktor.** You install only the pieces you need, as Ktor plugins: a
schema-driven API, auth, data adapters, files, audit and an admin panel. It's built for a shop, a SaaS, a game's back
office or anything else that needs a backend and an admin, without handing your app to a platform.

**📖 Documentation: [basekt.github.io/basekt](https://basekt.github.io/basekt/)**

> **Status: 0.1.0 is on Maven Central.** It has the schema, the data SPI with its in-memory and Exposed adapters and
> contract tests, the `install(BaseKt)` REST plugin with hooks, Ktor auth adapters, the JSON admin API, and the sample
> shop. The admin panel, `basekt-admin-ui`, works on `main` and ships in 0.2.0.

## What it looks like

```kotlin
fun Application.module() {
    install(Authentication) {
        baseKtJwt("jwt", JwtSettings.from(environment.config.config("auth.jwt")))   // basekt-auth
    }
    install(BaseKt) {
        dataSource = ExposedDataSource(database, schema)  // or InMemoryDataSource(), or any other adapter
        identities = AuthIdentities("jwt")                 // roles from the JWT, checked by the permissions
        resources {
            resource("products") {
                string("name") { required(); length(max = 120) }
                decimal("price") { required(); min("0.01") }
                belongsTo("category", "categories")
                permissions { read(everyone); write("staff") }
            }
            resource("categories") {
                string("name") { required() }
                hasMany("products", "products", foreignField = "categoryId")
                permissions { read(everyone); write("staff") }
            }
        }
        hooks {
            beforeUpdate("products") { update ->
                if (update.changes["price"] == null) proceed(update.changes) else veto("price", "Prices are frozen.")
            }
        }
    }
    install(BaseKtAdmin) { path = "/admin/api" }           // basekt-admin-api
    install(BaseKtAdminUi) { path = "/admin" }             // basekt-admin-ui: the panel, from the jar
}
```

That serves a REST API for each resource, a JSON admin API, and an admin panel rendered from the schema. The
[docs](https://basekt.github.io/basekt/) cover the schema, permissions and record scopes, hooks, automatic fields,
concurrent writes, actions and workflows, aggregates and reports, audit, files, the admin API and panel, and the
adapters.

![The sample shop's products in the admin panel](admin/basekt-admin-ui/docs/staff-products.jpg)

## Installing

Every module is on Maven Central as `io.github.basekt:<module>:<version>`:

```kotlin
dependencies {
    implementation("io.github.basekt:basekt-server:0.1.0")
    implementation("io.github.basekt:basekt-data-exposed:0.1.0")   // or basekt-data-memory
    implementation("io.github.basekt:basekt-auth:0.1.0")
    implementation("io.github.basekt:basekt-admin-api:0.1.0")
    implementation("io.github.basekt:basekt-admin-ui:0.2.0")      // from 0.2.0
    testImplementation("io.github.basekt:basekt-testing:0.1.0")
}
```

The latest `main` is published as `0.3.0-SNAPSHOT` to Maven Central's snapshots repository
(`https://central.sonatype.com/repository/maven-snapshots/`). Releases are cut by pushing a version tag; see
[RELEASING.md](RELEASING.md).

## Modules

| Module | Status | What it is |
|---|---|---|
| [`core:basekt-schema`](core/basekt-schema/README.md) | ✓ works | resources, fields, relations, validation and permissions as data (multiplatform, no Ktor) |
| [`server:basekt-server`](server/basekt-server/README.md) | ✓ works | `install(BaseKt)`: the schema-driven REST API, permissions, hooks, deleted records to restore, and lifecycle |
| [`server:basekt-data`](server/basekt-data/README.md) | ✓ works | the `DataSource` SPI: queries, writes, transactions, and optional capabilities such as `Counting` |
| [`server:basekt-data-memory`](server/basekt-data-memory/README.md) | ✓ works | in-memory adapter, for tests, samples and prototypes |
| [`server:basekt-data-exposed`](server/basekt-data-exposed/README.md) | ✓ works | Exposed/JDBC adapter: Postgres, MySQL, H2. Keyset cursors, one-query `getMany`, savepoints |
| [`server:basekt-data-mongo`](server/basekt-data-mongo/README.md) | ✓ works | MongoDB adapter: a collection per resource, ObjectId ids and references, transactions with nested rollback, `migrate()` for indexes, and every capability; it reads collections another program wrote as they are |
| [`server:basekt-data-firestore`](server/basekt-data-firestore/README.md) | ✓ works | Cloud Firestore adapter: a collection per resource, document ids as record ids, Firestore transactions with nested rollback, aggregation counts, conditional writes and sequences; it reads collections another program wrote as they are, and checks in memory, within a limit, what Firestore can't filter or sort |
| [`server:basekt-auth`](server/basekt-auth/README.md) | ✓ works | Ktor Authentication adapters (JWT, bearer), `PrincipalRoles` mapped to permissions, typed 401 and 403 |
| [`server:basekt-auth-firebase`](server/basekt-auth-firebase/README.md) | ✓ works | Firebase ID tokens as an identity, verified against Google's rotating public keys without the Admin SDK: the uid, roles and record-scope attributes from custom claims, beside other providers on the same routes |
| [`server:basekt-auth-supabase`](server/basekt-auth-supabase/README.md) | ✓ works | Supabase Auth access tokens as an identity, verified via GoTrue or HMAC-SHA256 JWT secret: user ID, roles and record-scope attributes, beside other providers on the same routes |
| [`client:basekt-auth-client`](client/basekt-auth-client/README.md) | ✓ works | multiplatform client auth SPI (`jvm`/Android, `wasmJs`, `ios*`): `AuthClient`, `OAuthCapable`, `CompositeAuthClient`, `SessionManager`, RFC 7636 PKCE (`S256`), and loopback / browser `sessionStorage` / deep-link OAuth redirect flows |
| [`client:basekt-auth-client-supabase`](client/basekt-auth-client-supabase/README.md) | ✓ works | multiplatform Supabase GoTrue client over Ktor `HttpClient`: email/password sign-in and sign-up, refresh, password recovery, and OAuth 2.0 PKCE (`google`, `apple`, `discord`, `github`) |
| [`client:basekt-auth-client-firebase`](client/basekt-auth-client-firebase/README.md) | ✓ works | multiplatform Firebase Auth client over Ktor `HttpClient`: Identity Toolkit email/password sign-in, sign-up, password reset, and CORS-safe Secure Token refresh |
| [`admin:basekt-admin-api`](admin/basekt-admin-api/README.md) | ✓ works | `install(BaseKtAdmin)`: a JSON admin API from the schema (per-caller schema, list and search, CRUD, bulk delete and restore, CSV export) and its TypeScript types |
| [`testing:basekt-testing`](testing/basekt-testing/README.md) | ✓ works | the `DataSourceContract`, `BlobStoreContract` and `PaymentProviderContract` suites every adapter runs, plus test fixtures |
| [`admin:basekt-admin-ui`](admin/basekt-admin-ui/README.md) | ✓ works | `install(BaseKtAdminUi)`: a schema-driven admin panel (React, shadcn/ui and Tailwind, prebuilt into the jar) with a typed Kotlin theme |
| [`samples:sample-shop`](samples/sample-shop/README.md) | ✓ works | a small shop backend: Exposed on H2, JWT and bearer auth, a pricing hook, the admin API, the admin panel, and an OpenAPI document with a TypeScript client checked in CI |
| [`samples:sample-lessons`](samples/sample-lessons/README.md) | ✓ works | a lessons site: Markdown fields where only one allows formulas, pictures kept in storage through file fields, and pages that load KaTeX only for a lesson that has a formula |
| `server:basekt-graphql` | later | a GraphQL API generated at runtime from the same schema, on the same `DataSource` and service layer |
| `server:basekt-realtime` | later | change feeds over WebSockets |
| [`server:basekt-storage`](server/basekt-storage/README.md) | ✓ works | the `BlobStore` SPI: streamed puts and reads of files, byte ranges, and optional listing and presigned URLs |
| [`server:basekt-storage-memory`](server/basekt-storage-memory/README.md), [`-local`](server/basekt-storage-local/README.md) | ✓ works | in-memory and local-filesystem stores, both passing the `BlobStoreContract` suite |
| [`server:basekt-files`](server/basekt-files/README.md) | ✓ works | `install(BaseKtFiles)`: buckets with limits and permissions, streamed uploads, downloads with ranges and safe headers, and `file` fields kept in step with their files |
| [`server:basekt-notify`](server/basekt-notify/README.md) | ✓ works | `install(BaseKtNotify)`: send each event to a destination staff choose in a `notifyRoutes` settings resource (event, enabled, destination, role to mention), through the `ChannelSender` SPI; `publish` never throws, a route is checked when saved, and a change applies to the next event |
| [`discord:basekt-notify-discord`](discord/basekt-notify-discord/README.md) | ✓ works | a `ChannelSender` for Discord channel webhooks, with no bot: destinations are names mapped to secret URLs in your configuration, `@everyone` and user mentions are switched off, and only a route's role is pinged |
| [`server:basekt-audit`](server/basekt-audit/README.md) | ✓ works | `install(BaseKtAudit)`: a log of every create, update, delete and action, with who, when and what changed, in the write's own transaction |
| [`server:basekt-storage-s3`](server/basekt-storage-s3/README.md) | ✓ works | an S3 store for AWS, MinIO, R2 and other S3-compatible services: Signature V4 with no SDK, multipart uploads, ranges and presigned URLs |
| [`server:basekt-openapi`](server/basekt-openapi/README.md) | ✓ works | `install(BaseKtOpenApi)`: an OpenAPI 3.1 document of the REST API generated from the schema, with JSON Schema for every field and the typed errors, served at `/openapi.json` and writable to a file at build time for typed clients |
| [`server:basekt-richtext`](server/basekt-richtext/README.md) | ✓ works | `install(BaseKtRichText)`: Markdown fields (`string("body") { markdown { math(); images() } }`) checked on every write for raw HTML, unsafe links and images, bad formulas and size, plus `Markdown.toHtml` and `toPlainText` that render them safely. Formulas are drawn by the client with KaTeX or MathJax |
| [`commerce:basekt-commerce`](commerce/basekt-commerce/README.md), [`commerce:basekt-storefront`](commerce/basekt-storefront/README.md) | ✓ works | an optional group for selling online. `basekt-storefront` is `install(BaseKtStorefront)`: listing and detail pages and a public JSON API generated from `storefront { }` blocks in the schema, with an availability hook for stock, CSS and page-renderer hooks for the layout, and a per-client rate limit. `basekt-commerce` is an umbrella over `basekt-storefront`, `basekt-payment` and `basekt-payments` |
| [`commerce:basekt-payment`](commerce/basekt-payment/README.md) | ✓ works | the Ktor-free `PaymentProvider` SPI: exact arbitrary-scale `PaymentAmount` (`PHP` centavos, `USD` cents, 6-decimal `USDT`, 18-decimal `KAIA`), plus `WebhookVerifiable`, `OnChainConfirmable`, `Refundable` and `PayoutCapable` |
| [`discord:basekt-discord`](discord/basekt-discord/README.md) | ✓ works | `install(BaseKtDiscord)`: a Discord bot as a Ktor plugin with slash commands, a per-user rate limit, generic error answers, start on application start and a clean, time-limited stop; the connection sits behind a `DiscordGateway` interface (Kord by default) so commands test without Discord |
| [`discord:basekt-discord-link`](discord/basekt-discord-link/README.md) | ✓ works | the Ktor-free Discord account-link SPI and `AccountLinker`: a random one-time code made by your site, redeemed by the Discord user, single use, expiring, with a failed-attempt limit; `PendingLinkStore` and `LinkedAccounts` are the storage SPIs |
| [`discord:basekt-discord-link-memory`](discord/basekt-discord-link-memory/README.md) | ✓ works | in-memory `PendingLinkStore` and `LinkedAccounts` for tests and prototypes, passing `PendingLinkStoreContract` and `LinkedAccountsContract` |
| [`commerce:basekt-payment-memory`](commerce/basekt-payment-memory/README.md) | ✓ works | deterministic in-memory `PaymentProvider` implementing webhooks, on-chain confirmations, refunds and payouts, passing `PaymentProviderContract` |
| [`commerce:basekt-payment-paymongo`](commerce/basekt-payment-paymongo/README.md) | ✓ works | PayMongo adapter over `paymongo-kotlin`: Checkout Sessions (`v2` and `v1`), Payment Links, refunds, and constant-time HMAC-SHA256 `Paymongo-Signature` verification (`gcash`, `paymaya`, `qrph`, `card`) |
| [`commerce:basekt-payment-paymentwall`](commerce/basekt-payment-paymentwall/README.md) | ✓ works | Paymentwall Digital Goods and Subscriptions adapter: Signature v3 (`SHA-256`) widget URLs, sender IP allowlist (`216.127.71.0/24` + exact IPs), `GET`/form-`POST` pingbacks and plain-text `"OK"` listener responses |
| [`commerce:basekt-payment-lemonsqueezy`](commerce/basekt-payment-lemonsqueezy/README.md) | ✓ works | Lemon Squeezy Merchant-of-Record adapter over Ktor `HttpClient`: JSON:API checkouts, subscription customer-portal URLs, and constant-time HMAC-SHA256 `X-Signature` webhook verification |
| [`commerce:basekt-payment-hitpay`](commerce/basekt-payment-hitpay/README.md) | ✓ works | HitPay adapter over Ktor `HttpClient`: hosted payment requests (GCash, QRPh, GrabPay, ShopeePay, cards...), refunds, and constant-time HMAC-SHA256 `Hitpay-Signature` webhook verification |
| [`commerce:basekt-payment-kaia`](commerce/basekt-payment-kaia/README.md) | ✓ works | Kaia KIP-7 / ERC-20 `USDT` adapter (`0xd077...4fdb` on Mainnet `8217`, or Kairos `1001`) over Ktor `HttpClient`: EIP-681 transfer instructions, strict `Transfer` log confirmation, chunked `eth_getLogs` scanning, and `Mutex`-serialized `PayoutCapable` disbursements with `+15%` gas and native `KAIA` checks |
| [`commerce:basekt-payments`](commerce/basekt-payments/README.md) | ✓ works | `install(BaseKtPayments)`: `paymentLedger()` and `payable { }` schema DSL, server-read amounts, verified `GET`/`POST` webhooks & pingbacks, on-chain `txHash` confirmation, atomic `(provider, eventKey)` replay protection, role-guarded refunds, payouts and optional background `Transfer` log reconciliation |
| `client:basekt-client` | later | a typed multiplatform client SDK: auth, queries, realtime, storage |
| `server:basekt-data-jdbc` | later | more data adapters |
| `server:basekt-auth-oidc` | later | more auth providers |

## Building and contributing

`./gradlew build` with JDK 17 or later, and Node 22 or later for the admin panel's web build. The
[building guide](https://basekt.github.io/basekt/building/) covers the optional S3 and Postgres test runs, the panel's
dev server and the TypeScript types. Read [AGENTS.md](AGENTS.md) for the design rules every module follows, and copy
its checklist into each PR.

## License

[Apache-2.0](LICENSE).
