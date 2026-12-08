# Book Worm - E-Bookstore Backend

REST API for an online bookstore: browse and search books, manage a cart and wishlist,
check out with coupons and gift points, and track or cancel orders.

Built with **Java 25, Spring Boot 3.5, Spring Data JPA and PostgreSQL**.
Interactive API docs (Swagger UI) are included.

## Contents

- [Features](#features)
- [Quick start](#quick-start)
- [Try it out](#try-it-out)
- [What the API can do](#what-the-api-can-do)
- [Business rules](#business-rules)
- [Authentication](#authentication)
- [Configuration](#configuration)
- [Data model](#data-model)
- [Project structure](#project-structure)
- [Deployability](#deployability)
- [Running the tests](#running-the-tests)
- [Known limitations](#known-limitations)

## Features

### Implemented

**Accounts and security**
- Register and log in with email and password. Passwords are stored as BCrypt hashes.
- New accounts get **100 welcome gift points**.
- Bearer-token login with **idle expiry** (default 30 minutes, each request resets the timer) and logout.
- **Login brute-force protection:** failed logins are limited per email and IP and per IP, with a temporary `429` lockout.
- Two roles: customer and admin. Admin-only endpoints return `403` for other users.
- Validation on all request bodies, and one JSON error format for every error.

**Browsing and discovery**
- Landing page with recommended books, bestsellers, new launches and categories.
- **Recommendations from order history:** books from categories the user has bought, excluding books already owned. Anonymous users see popular books.
- Category and brand (publisher) lists.
- Search by title or author, with filters for category, brand, language, format and price range.
- Sorting by price (low to high, high to low), rating, or most sold.
- Book page with details, up to 4 related reads from the same category, and reviews.
- An estimated delivery date on every book.

**Reviews**
- Logged-in users can rate a book from 1 to 5 with a comment of up to 100 characters.
- The book's average rating is updated after each review.

**Cart and wishlist**
- Add books to the cart, change the quantity, remove items (up to 20 of the same book).
- Cart totals: subtotal, tax, delivery charge and total.
- Add books to a wishlist and remove them.

**Checkout and payment**
- Saved addresses: list, add and delete. At checkout, pick a saved address or enter a new one.
- **Price preview** before ordering: tax, delivery, coupon discount and gift points.
- Coupon codes (fixed amount off) and gift points (1 point = Rs 1) at checkout.
- Payment method choice: credit card, debit card, UPI or wallet. The payment gateway is **simulated** and always succeeds.
- Gift points are earned on every order (1 point per Rs 10 paid).

**Orders**
- Order history and order details, with the price paid for each book saved at purchase time.
- **Cancel within 48 hours.** This refunds the payment, restores gift points and updates the sales count.
- **Buy In Again:** puts the books from a past order back into the cart.

**Admin catalogue**
- Admins can add, edit and delete books. New categories are created automatically.
- A book that is in orders, carts or reviews cannot be deleted and returns a clear `409` error.

**Developer tools**
- Swagger UI with an Authorize button, plus an OpenAPI contract in [`docs/openapi.yaml`](docs/openapi.yaml).
- Demo data loaded on first start: 21 categories, 14 books, 2 coupons and 2 users.
- Unit tests for pricing and the login rate limiter.

### Not implemented yet

- Real payment gateway (payment is simulated).
- Stock or inventory tracking.
- Coupon expiry, usage limits or minimum order value.
- Shipping stages (orders are only placed or cancelled), and admin order management.
- Editing an address or a profile, changing a password, resetting a forgotten password, and email verification.
- Moving a wishlist item to the cart in one step.
- Pagination, and a limit of one review per user per book.
- Order emails or notifications.
- A frontend (this repository is the backend only).

See [Known limitations](#known-limitations) for the risks to fix before real use.

## Quick start

**You need:** JDK 25, Maven 3.9+, and a PostgreSQL database.

1. **Create the database**
   ```
   createdb -U postgres bookworm
   ```
   (or run `CREATE DATABASE bookworm;` in pgAdmin).
2. **Set the database login.** Either edit the defaults in
   [`application.properties`](src/main/resources/application.properties), or set environment variables:
   ```
   DB_URL       jdbc:postgresql://localhost:5432/bookworm
   DB_USER      postgres
   DB_PASSWORD  <your password>
   ```
3. **Start the app**
   ```
   mvn clean install
   mvn spring-boot:run
   ```
4. **Open Swagger UI:** <http://localhost:8080/swagger-ui.html>

The tables are created automatically on first start, and demo data is loaded if the database is empty.

### Windows shortcut: `run-local.ps1`

[`run-local.ps1`](run-local.ps1) reads settings from a `.env` file one folder above this project
and starts the app. It sets the database variables for you. The script has the Maven path of one
machine written into it, so edit the `$Mvn` parameter for yours. Set `JAVA_HOME` to a JDK 25
installation or pass it with `-JavaHome`.

Lines it reads from `.env`:

| Line | Purpose |
|---|---|
| `db_url=postgresql://user:password@host/dbname` | Database connection (required). The script switches it to a JDBC URL with `sslmode=require`. |
| `SESSION_TTL_MINUTES=30` | Idle time before a login token expires (optional). |

The script reads only these two lines. To change other settings, such as the login lockout, set the
environment variable in the terminal before running it (see [Configuration](#configuration)).

## Try it out

**Demo accounts** (created on first start, for local development only):

| Role | Email | Password |
|---|---|---|
| Customer | `demo@bookworm.com` | `demo1234` |
| Admin | `admin@bookworm.com` | `admin123` |

**Demo coupons:** `WELCOME100` (Rs 100 off) and `BOOKS50` (Rs 50 off).

### In Swagger UI

1. Call `POST /api/auth/login` with the demo account and copy the `token` from the response.
2. Click **Authorize** (top right), paste the token, and confirm.
3. Call any endpoint marked as needing a login, such as `GET /api/cart`.

### With curl

```
# 1. Log in and copy the token from the response
curl -X POST localhost:8080/api/auth/login -H "Content-Type: application/json" -d "{\"email\":\"demo@bookworm.com\",\"password\":\"demo1234\"}"

# 2. Browse books (no login needed)
curl "localhost:8080/api/books?category=Mystery"

# 3. Add book 1 to your cart (login needed)
curl -X POST localhost:8080/api/cart/items -H "Authorization: Bearer <token>" -H "Content-Type: application/json" -d "{\"bookId\":1}"
```

## What the API can do

All endpoints start with `/api`. **Login** means you must send an `Authorization: Bearer <token>` header.

| Area | Endpoints | Login? |
|---|---|---|
| **Accounts** | `POST /auth/register`, `POST /auth/login`, `POST /auth/logout`, `GET /auth/me` | `logout` and `me` only |
| **Home page** | `GET /home` (recommended, bestsellers, new launches, categories), `GET /recommendations` | Optional* |
| **Browse and search** | `GET /categories`, `GET /brands`, `GET /books` | No |
| **Book page** | `GET /books/{id}` (details, related reads, reviews) | No |
| **Reviews** | `POST /books/{id}/reviews` | Yes |
| **Cart** | `GET /cart`, `POST /cart/items`, `PUT /cart/items/{itemId}`, `DELETE /cart/items/{itemId}` | Yes |
| **Wishlist** | `GET /wishlist`, `POST /wishlist/{bookId}`, `DELETE /wishlist/{bookId}` | Yes |
| **Addresses** | `GET /addresses`, `POST /addresses`, `DELETE /addresses/{id}` | Yes |
| **Checkout** | `GET /checkout/preview` (price check), `POST /orders` (place order) | Yes |
| **Orders** | `GET /orders`, `GET /orders/{id}`, `POST /orders/{id}/cancel`, `POST /orders/{id}/buy-again` | Yes |
| **Admin catalogue** | `POST /admin/books`, `PUT /admin/books/{id}`, `DELETE /admin/books/{id}` | Admin only |

\* Recommendations are based on the user's order history when logged in. Anonymous visitors see popular books.

**Search filters** for `GET /books`: `q` (title or author), `category`, `brand` (publisher), `language`,
`format`, `minPrice`, `maxPrice`, and `sort` (`price_asc`, `price_desc`, `rating`; the default is most sold).

Every book includes an `estimatedDelivery` date.

The full contract is in [`docs/openapi.yaml`](docs/openapi.yaml), and Swagger UI shows the live version.

## Business rules

| Rule | Default |
|---|---|
| Tax | 12% of the subtotal |
| Delivery charge | Rs 40, free when the subtotal is Rs 500 or more |
| Gift points | 1 point = Rs 1 off. You earn 1 point per Rs 10 paid. New accounts get 100 points. |
| Coupons | A fixed amount off, applied before gift points |
| Cancellation | Allowed within 48 hours of placing the order. This refunds the payment and reverses points. |
| Cart limit | At most 20 of the same book |
| Total | Never goes below zero |

Tax, delivery, and cancellation settings can be changed in `application.properties` (see
[Configuration](#configuration)). The earn and redeem rates for gift points are fixed in the code.

**Payment is simulated.** It always succeeds and no real payment gateway is called.

## Authentication

- Log in or register to get a **bearer token**, then send it as `Authorization: Bearer <token>`.
- Tokens expire after **30 minutes of inactivity**. Each request that carries a valid token restarts
  the timer. After that the API returns `401 Login required` and the user must log in again.
- Logging out ends the token straight away.
- Tokens are stored in memory, so **restarting the app logs everyone out**.
- Passwords are stored as BCrypt hashes.

To change the timeout, set `SESSION_TTL_MINUTES` (whole minutes) and restart the app.

### Login brute-force protection

`POST /api/auth/login` limits failed attempts. Failures are counted in two ways:

| Counter | Default limit | What gets locked |
|---|---|---|
| Per email **and** client IP | 5 failures | That email from that IP only |
| Per client IP (any emails) | 20 failures | That IP, for every account |

When a limit is reached, login returns `429 Too many failed login attempts. Try again in N minute(s).`
for `15` minutes, even if the password is then correct. A successful login clears the email and IP counter.

- Including the IP means someone else cannot lock you out of your own account by guessing your email from elsewhere.
- Counters are kept in memory, so they reset on restart and are not shared between several instances.
- The IP is the one the server sees (`getRemoteAddr`). Behind a reverse proxy or load balancer, every user would share
  the proxy's IP. Configure the proxy to pass the real client address (`server.forward-headers-strategy`) before deploying.

## Configuration

Everything is in [`application.properties`](src/main/resources/application.properties).
Values written like `${NAME:default}` can be overridden with the environment variable `NAME`.

| Setting | Default | Meaning |
|---|---|---|
| `server.port` | `8080` | Port the API listens on |
| `spring.datasource.url` | `jdbc:postgresql://localhost:5432/bookworm` | Env var `DB_URL` |
| `spring.datasource.username` | `postgres` | Env var `DB_USER` |
| `spring.datasource.password` | `postgres` | Env var `DB_PASSWORD` |
| `bookworm.tax-rate` | `0.12` | Tax as a fraction |
| `bookworm.free-delivery-threshold` | `500` | Subtotal that gets free delivery |
| `bookworm.delivery-charge` | `40` | Delivery fee below the threshold |
| `bookworm.cancel-window-hours` | `48` | How long an order can be cancelled |
| `bookworm.session-ttl-minutes` | `30` | Idle time before a token expires. Env var `SESSION_TTL_MINUTES` |
| `bookworm.login.max-attempts` | `5` | Failures per email and IP before lockout. Env var `LOGIN_MAX_ATTEMPTS` |
| `bookworm.login.max-attempts-per-ip` | `20` | Failures per IP before lockout. Env var `LOGIN_MAX_ATTEMPTS_PER_IP` |
| `bookworm.login.lockout-minutes` | `15` | Lockout length. Env var `LOGIN_LOCKOUT_MINUTES` |
| `bookworm.seed-data` | `true` | Load demo books, coupons and users when the database is empty |

Web pages running on `http://localhost:3000` and `http://localhost:5173` are allowed to call the API
(CORS). To allow other addresses, change [`WebConfig`](src/main/java/com/bookworm/config/WebConfig.java).

## Data model

```
User 1-* Address
User 1-* CartItem     *-1 Book
User 1-* WishlistItem *-1 Book
User 1-* Order 1-* OrderItem *-1 Book
Order 1-1 Payment
Category 1-* Book
Book 1-* Review *-1 User
Coupon (standalone)
```

## Project structure

```
src/main/java/com/bookworm/
  controller/   REST endpoints (Auth, Catalog, Cart, Order)
  service/      Business logic (pricing, orders, cart, catalogue, auth)
  repository/   Database access (Spring Data JPA)
  model/        Database entities
  dto/          Request and response objects
  config/       Web, CORS, Swagger, login-token check, demo data
  exception/    Error handling (all errors share one JSON shape)
docs/openapi.yaml   API contract
```

Errors are returned as JSON, for example:

```json
{ "timestamp": "2026-01-01T10:00:00Z", "status": 401, "error": "Login required" }
```

## Deployability

A short assessment of how ready the application is to be deployed, and what to do first.

**What already works in its favour**
- **Single runnable artifact.** `mvn clean package` builds one executable jar (about 50 MB) in `target/`, which runs with
  `java -jar target/bookworm-backend-1.0.0.jar`. The only requirements are Java 25 and a reachable PostgreSQL database.
- **Configuration outside the code.** The database URL, user and password, token timeout and login limits come from
  environment variables (see [Configuration](#configuration)), so the same jar can run in different environments.
  Other settings can be overridden the same way using Spring's naming rule, for example
  `SERVER_PORT` for `server.port` or `BOOKWORM_SEED_DATA` for `bookworm.seed-data`.
- **Standard stack.** Spring Boot with PostgreSQL has no extra services to run, and tables are created on first start.
- **Documented API.** The OpenAPI file and Swagger UI make it easier for a frontend or test team to connect to it.

**What to do before deploying** (the first three are required)
1. **Turn off demo data.** Set `BOOKWORM_SEED_DATA=false`. Otherwise a fresh database gets the known admin login
   `admin@bookworm.com / admin123`.
2. **Use real database credentials.** Set `DB_URL`, `DB_USER` and `DB_PASSWORD` from a secrets store. Do not rely on
   the `postgres / postgres` defaults, and never commit `.env`.
3. **Put it behind HTTPS.** The app serves plain HTTP on port 8080 and has no TLS of its own. Run it behind a reverse
   proxy or load balancer that handles TLS, and set `server.forward-headers-strategy` so the login limiter sees real client
   IPs instead of the proxy's address.
4. **Set the allowed web origins.** CORS currently allows only `localhost:3000` and `localhost:5173`, and these are fixed in
   [`WebConfig`](src/main/java/com/bookworm/config/WebConfig.java). A deployed frontend would be blocked until you change them.
5. **Decide about Swagger UI.** It is on by default. Disable it in production if the API should not be publicly documented.

**Limits on how it can be run**
- **One instance only.** Login tokens and login-attempt counters are in memory. With two instances, a user logged in on one
  would be rejected by the other, and lockouts would not be shared. A restart also logs everyone out. To scale out, move
  both to a shared store such as Redis or the database.
- **Database changes.** The schema is updated automatically (`ddl-auto=update`) and there are no migration scripts, so
  changes between versions are not controlled or reversible. Use Flyway or Liquibase before running against important data.

**Not provided yet**
- A Dockerfile or container setup, and a CI/CD pipeline. Until these exist, builds and releases are manual.
- Health and metrics endpoints (such as Spring Boot Actuator) for load balancers and monitoring.
- Structured logs. Logs go to the console in plain text, and there is no audit trail of logins or admin actions.
- Separate dev, test and production profiles, so nothing yet stops dev settings reaching production.
- `run-local.ps1` is a Windows helper with machine-specific paths. It is not a deployment tool.

## Running the tests

```
mvn test
```

There are currently unit tests for pricing (tax, delivery, coupons, gift points) and the login rate limiter.

## Known limitations

This project is suited to learning and demos. Before using it for real customers, fix the following:

- **Demo data and credentials.** The demo admin account and the default database password are fine locally but must not be used in production. Set `bookworm.seed-data=false` and use your own database credentials.
- **Simulated payment.** There is no real payment gateway.
- **In-memory tokens.** They are lost on restart, and the app cannot run as several instances.
- **No stock tracking, and no limits on coupon use.**
- **No pagination.** Search and order history return every result.
- **Schema is auto-updated** (`ddl-auto=update`) rather than managed with migrations.
- **Test coverage is low.** Only pricing and the login limiter are covered.
- **Rate limiting covers login only.** Registration and other endpoints are not limited.
