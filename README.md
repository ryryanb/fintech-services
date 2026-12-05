### AI-009 — Financial AI is read-only

AI Platform can answer questions using authorized financial context, but it **cannot create, import, modify, or delete financial records** through its FinTech service connection. Customer-initiated write endpoints remain available to the normal authenticated application.

Docker Compose provides defense in depth:

1. `ai-platform` and `ai-db` run solely on `ai-private-network` and cannot resolve/reach `transaction-service`, `account-service`, `payment-service` or their databases through the application network.
2. `ai-financial-read-gateway` is the only bridge between `ai-private-network` and `fintech-network`. Nginx permits **GET /transactions/ai-context** only, forwards the authenticated customer's bearer token for normal ownership checks, and blocks all other routes and HTTP methods. The gateway has no published port.
3. Account, transaction and payment service and database ports publish to `127.0.0.1` only. This preserves local developer access without exposing these ports via the Docker host gateway.
4. AI Platform additionally enforces an outbound client allowlist for the exact financial-context route and GET method. The model receives no tool that issues arbitrary financial-service commands.

This safeguard is **not configurable off** via AI-007 strict grounding or AI-010 privacy flags. Those flags affect answer verification and information disclosure, not authorization to modify authoritative data. AI Platform can still write to its **own conversation database**; AI-009 prohibits writes to the separate authoritative financial services/databases.

**Deployment:** Pull the AI-009 branches of both `fintech-services` and `ai-platform`, then recreate the Compose stack so network changes take effect:

```bash
docker compose up -d --build
```

Do **not** use `--no-deps` for this upgrade: `ai-financial-read-gateway` is a new dependency and the AI container must be recreated on its new network. To test, send a normal spending question through the chat interface; the AI should still be able to fetch the customer's context. Financial write operations through the read gateway must return 403/405, while normal authenticated transaction creation through Transaction Service continues to work.

**Threat-model limits:** The gateway prevents model/tool mistakes and confines an ordinary AI container on this Compose topology. It is not a substitute for host security, Docker daemon isolation, production network policies, separate least-privilege database users, or a dedicated short-lived read-only service token. The AI backend still forwards an authenticated customer JWT for the allowed read operation. Do not grant AI Platform credentials to authoritative financial databases. In a non-Compose deployment, provide equivalent network/API gateway enforcement.

# FinTech Services

FinTech Services is a production-oriented financial services platform under active development. The project is being built as a collection of Spring Boot microservices using Java 21, PostgreSQL, Docker, and REST APIs.

The project focuses on building a realistic financial-services backend with clear service boundaries, domain ownership, security, persistence, validation, testing, and incremental architectural evolution.

> **Project status:** Active development

## Related repository: AI Platform

The AI assistant backend is maintained in a separate repository:

- **AI Platform:** [https://github.com/ryryanb/ai-platform](https://github.com/ryryanb/ai-platform)

FinTech Services is the main financial application and owns the active customer-facing React frontend in `frontend/`. The AI Platform repository supplies the Spring Boot AI API, Spring AI/Ollama integration, and persistent conversation services. The AI Platform's own React frontend is a standalone/reference interface; it is **not** the frontend served by FinTech Services.

For the default local Docker Compose build, clone both repositories as sibling directories:

```text
workspace/
├── fintech-services/
└── ai-platform/
```

The `fintech-services/docker-compose.yml` builds the AI Platform service from `../ai-platform` by default. If you keep the repositories elsewhere, set `AI_PLATFORM_BUILD_CONTEXT` in the untracked root `.env` file to the AI Platform repository path. The Compose setup also mounts the AI Platform's JWT verification public key from `../ai-platform/keys/jwt-public.pem`; that key must match the public key corresponding to the Auth Service's private signing key.

## AI Assistant

![AI Assistant](docs/images/ai-assistant.png)

## Connect Your Bank

![Connect Your Bank](docs/images/externalprovider.png)

## Make a Payment

![Make a Payment](docs/images/makeapayment.png)

## Registration

![Registration page](docs/images/register.png)

## Login

![Login page](docs/images/login.png)

## User Profile

![User profile page](docs/images/profile.png)

## Accounts

![Accounts](docs/images/accounts.png)

## Account Details

![Account Details](docs/images/account_details.png)

## Transactions

![Transactions](docs/images/transactions_ui.png)

## Record Transaction

![Record Transaction](docs/images/record_transaction.png)

## View Spending by Category

![View Spending](docs/images/transaction_by_category.png)

## Auth Service Swagger UI

![Auth Service](docs/images/auth_service.png)

## Customer Service Swagger UI

![Customer Service](docs/images/customer_swagger.png)

## Accounts Service Swagger UI

![Account Service](docs/images/accounts_swagger.png)

## Transaction Service Swagger UI

![Transaction Service](docs/images/transaction_service.png)


# 🚀 Local Development: Build and Run the Platform

This section is the starting point for anyone cloning the repository. The commands below assume you are running them from the **repository root**.

## Prerequisites

For the Docker-based setup, install:

- [Git](https://git-scm.com/)
- [Docker Desktop](https://www.docker.com/products/docker-desktop/) (or Docker Engine with the Compose plugin)

Start Docker and confirm it is available:

```bash
docker --version
docker compose version
docker info
```

For running services directly on your machine instead of in Docker, install **JDK 21**. The frontend is maintained separately; see [Starting the frontend](#starting-the-frontend).

## 1. Clone the repository

```bash
git clone https://github.com/ryryanb/fintech-services.git
cd fintech-services
```

If you already have a checkout, change into the repository root before running the following commands.

## 2. Check the local configuration

The root `docker-compose.yml` defines the PostgreSQL databases and backend services. Before starting, validate the Compose file:

```bash
docker compose config
```

The Auth Service is configured to read its RSA private key from `auth-service/keys/jwt-private.pem`, mounted read-only into the container. Make sure that file exists locally and contains the key expected by your local Auth Service configuration. **Do not commit or publish private keys, passwords, or production secrets.**

The Compose file publishes these ports on your machine:

| Component | Local address / port |
| --- | --- |
| Auth Service | `http://localhost:8086` |
| Customer Service | `http://localhost:8082` |
| Account Service | `http://localhost:8083` |
| Transaction Service | `http://localhost:8087` |
| Payment Service | `http://localhost:8088` |
| Auth PostgreSQL | `localhost:5436` |
| Customer PostgreSQL | `localhost:5433` |
| Account PostgreSQL | `localhost:5434` |
| Transaction PostgreSQL | `localhost:5437` |
| Payment PostgreSQL | `localhost:5438` |

The database credentials in the Compose file are **development-only defaults**. Do not reuse them in a production environment.

## Protecting local secrets (SEC-002)

Credentials are supplied through an untracked root `.env` file; the committed `.env.example` contains variable names and safe local-only sample values, never real credentials. Create your local file before running Compose:

```bash
cp .env.example .env
```

Replace every sample password with a unique local development password. Compose intentionally fails fast if a required database username or password is missing. Do not use these local values in shared, staging, or production environments. For deployment, inject credentials from the deployment platform's secret manager rather than committing an environment file.

Set `STRIPE_SECRET_KEY` to a Stripe **test-mode** secret key (starts with `sk_test_`) to enable Checkout Session creation. Keep it in the untracked `.env` file; never commit a live or test secret. The Payment Service is available at `http://localhost:8088` and uses its own PostgreSQL database on port `5438`.

### Completing secure payments (PAY-003)

### Independent payment status tracking (PAY-005)

Payment lifecycle is tracked by the Payment Service using its own `PaymentStatus` (`PENDING`, `SUCCEEDED`, `FAILED`, `CANCELLED`), independently of transaction status. The authenticated `GET /api/payments/{paymentId}` endpoint returns this payment status together with the provider, amount, currency, and checkout details. A payment remains `PENDING` until the provider confirms its outcome; checkout creation alone is not treated as a successful payment.

Stripe status changes are accepted only from signature-verified webhooks and only when the event's payment ID metadata and Checkout Session ID match the stored payment. Paid completion and asynchronous success mark the payment `SUCCEEDED`; asynchronous payment failure marks it `FAILED`; an expired Checkout Session marks it `CANCELLED`. Duplicate and out-of-order events cannot overwrite an already-terminal status. PayPal payments become `SUCCEEDED` only after the server captures the approved order and validates its order ID, amount, currency, and capture ID. Transaction status is not modified by these payment lifecycle updates.

### Idempotent checkout requests (PAY-006)

Every `POST /api/payments/checkout` request must include an `Idempotency-Key` header (1–128 characters). The frontend generates a UUID and retains it across transient retries/reloads for the same checkout attempt. Keys are scoped to the authenticated customer. Repeating a request with the same key and identical amount, currency, description, and provider returns the original payment and checkout URL; reusing the key with different details returns HTTP 409 Conflict. Use a new key when intentionally starting a different payment.

The payment service reserves the key with a PostgreSQL unique index before contacting a provider. The stable payment UUID is also sent as the provider idempotency identifier (Stripe `Idempotency-Key` and PayPal `PayPal-Request-Id`) so a retry after an ambiguous network failure can recover the same provider checkout rather than create a second one. A reservation remains pending when provider creation fails, allowing a retry with the same key to safely attempt recovery.

The Payment Service never receives or stores card numbers, CVVs, or PayPal passwords. Card and wallet credentials are entered on the provider-hosted checkout pages.

**Stripe:** set `STRIPE_SECRET_KEY` to a test-mode key and configure the webhook signing secret. For local development, install the Stripe CLI, then run:

```bash
stripe listen --forward-to localhost:8088/api/payments/webhooks/stripe
```

Copy the displayed `whsec_...` value to `STRIPE_WEBHOOK_SECRET` in your untracked `.env` file, then rebuild the Payment Service. Configure the Stripe webhook to deliver `checkout.session.completed` and `checkout.session.async_payment_succeeded`. The service verifies the `Stripe-Signature` header and only marks a payment successful when the signed Checkout Session reports `payment_status=paid`.

**PayPal:** after the payer approves the sandbox order, sign in again when returned to the app. The Payment Service captures the order server-side and compares the returned order ID, capture ID, amount, currency, and completed statuses with the original payment before marking it successful.

Payment status can be retrieved through the authenticated `GET /api/payments/{paymentId}` endpoint. Only the owning customer can read or complete their payment. Never mark a payment successful based only on a browser redirect or query parameter.

The Auth Service signing key is also local-only: keep `auth-service/keys/jwt-private.pem` out of Git (it is ignored by `.gitignore`). Generate/provision a key locally and never paste a real private key into source control. Public verification keys may be committed when needed; private signing keys must not be.

## 3. Build and start the backend with Docker Compose

From the repository root, run:

```bash
docker compose up --build -d
```

This builds the service images and starts the configured containers in the background. The first build may take several minutes while Docker downloads base images and Maven dependencies.

Check container status:

```bash
docker compose ps
```

Follow logs for the full stack:

```bash
docker compose logs -f
```

Or follow one service at a time:

```bash
docker compose logs -f auth-service
docker compose logs -f customer-service
docker compose logs -f account-service
docker compose logs -f transaction-service
docker compose logs -f payment-service
```

Press `Ctrl+C` to stop following logs; this does **not** stop the containers.

Allow the services time to initialize their databases and apply migrations. Confirm the service logs show successful startup before testing API requests. The Auth Service exposes its health endpoint at:

```bash
curl -i http://localhost:8086/actuator/health
```

The Compose network allows containers to reach each other by Compose service name (for example, `auth-service` connects to `customer-service:8082`). From your host machine, use `localhost` and the published ports shown above.

## 4. Rebuild or restart one service

After changing code in a service, rebuild and recreate just that service:

```bash
docker compose up -d --build --no-deps customer-service
```

Replace `customer-service` with `auth-service`, `account-service`, `transaction-service`, or `payment-service` as needed. Use `--no-deps` when you deliberately want to leave dependencies untouched; make sure the required database and other services are already running.

To inspect the result:

```bash
docker compose ps customer-service
docker compose logs --tail=100 -f customer-service
```

## 5. Stop the platform

Stop and remove the containers and Compose network while retaining named database volumes:

```bash
docker compose down
```

To start the platform again without rebuilding:

```bash
docker compose up -d
```

**Database warning:** Do not use `docker compose down -v` unless you intentionally want to delete the Compose-managed database volumes and their data.

## Troubleshooting Docker

### A container name is already in use

The Compose file assigns fixed container names. If Docker reports that a name such as `/fintech-customer-db` is already in use, inspect the existing container before removing anything:

```bash
docker ps -a --filter "name=fintech-customer-db"
docker inspect fintech-customer-db \
  --format 'Status={{.State.Status}} Project={{index .Config.Labels "com.docker.compose.project"}}'
docker compose ps -a
docker compose ls
```

The existing container may belong to another checkout or Compose project. Do not remove a database container or volume until you have confirmed it is no longer needed. If it is the database you intend to use, verify that it is connected to the expected network and configured with the expected database.

### A service fails to start

Inspect its logs and validate the Compose configuration:

```bash
docker compose logs --tail=200 <service-name>
docker compose config
```

Check for missing local configuration files, port conflicts, database startup/migration errors, and unavailable dependencies before rebuilding.

## Running a backend service directly with Maven

For service-level development, you can run an individual Spring Boot service on your machine. Install JDK 21 first, start the required PostgreSQL database, and use that service's configured local datasource settings.

For example:

```bash
cd customer-service
./mvnw test
./mvnw spring-boot:run
```

The Customer Service listens on `http://localhost:8082`. Review the service's `application.yml` and its README before running outside Docker; database hostnames used inside Docker (such as `customer-db`) are not the same as host-side connection addresses (usually `localhost`).

## Starting the frontend

The React frontend is located in the `frontend/` directory of this repository. It uses React, TypeScript, and Vite.

### Prerequisites

Install the following:

* **Node.js 20.19+ or 22.12+**
* **npm**, which is included with Node.js
* Docker Engine with the Docker Compose plugin, if you also want to run the backend using Docker

### 1. Install frontend dependencies

From the repository root, run:

```bash
cd frontend
npm ci
```

`npm ci` installs the dependencies specified in `package-lock.json`. Use `npm install` instead if you intentionally need to update the dependency lockfile.

### 2. Start the frontend development server

Run:

```bash
npm run dev
```

Vite starts the development server at:

**http://localhost:5173**

Open this URL in your browser. Keep the terminal running while using the application. Press `Ctrl+C` to stop the development server.


The frontend can start without the backend, but registration, login, and profile features that make API requests require the relevant backend services and databases to be running.

### 3. Run frontend checks

From the `frontend/` directory, run the TypeScript checks:

```bash
npm run typecheck
```

Create a production build:

```bash
npm run build
```

The production-ready static files are generated in `frontend/dist/`.

To preview the production build locally, run:

```bash
npm run preview
```

Vite prints the local preview URL in the terminal. This preview server is intended for local verification, not production hosting.

### Available npm scripts

| Command             | Purpose                                      |
| ------------------- | -------------------------------------------- |
| `npm run dev`       | Start the Vite development server            |
| `npm run typecheck` | Check TypeScript types                       |
| `npm run build`     | Type-check and build the production frontend |
| `npm run preview`   | Preview the production build locally         |

### Important deployment note

The Vite proxy configuration is for local development only. For production deployment, serve the built frontend through a production web server or reverse proxy and configure `/api/auth/*` requests to reach the Auth Service and `/api/customers/*` requests to reach Customer Service. The production routing must preserve the expected backend paths and must not expose internal database ports publicly.

## What is and is not started by Docker Compose

The root `docker-compose.yml` starts the configured backend services and PostgreSQL databases. It does **not** start the React frontend. Start the frontend separately using the instructions above.

---

## 🎯 Project Goals

The project is designed to demonstrate practical backend engineering and distributed-system design through a realistic financial-services domain.

The primary goals are to demonstrate:

* Java 21 backend development
* Spring Boot microservices
* REST API design
* PostgreSQL persistence
* Database migrations with Flyway
* Authentication and authorization
* Domain-driven service boundaries
* Input validation and business rules
* Automated testing
* Docker-based development
* Incremental architecture evolution

Future development will extend the platform with transaction processing, payment services, and AI-assisted financial capabilities.

---

# 🏗 Current Architecture

The current repository contains five Spring Boot service modules:

```text
                           FinTech Services
                                  |
       +--------------+--------------+--------------+--------------+--------------+
       |              |              |              |              |
       v              v              v              v              v
  Auth Service  Customer Service Account Service Transaction Service Payment Service
       |              |              |              |              |
       v              v              v              v              v
   Auth Data     Customer Data   Account Data  Transaction Data  Payment Data
       +--------------+--------------+--------------+--------------+--------------+
                                  |
                              PostgreSQL
```

Each service owns its own application logic and persistence model, with a separate PostgreSQL database.

---

# 📦 Implemented Services

## Auth Service

`auth-service`

Spring Boot service responsible for authentication and access control.

Current implementation includes:

* User registration
* User authentication
* Login
* JWT-based access tokens
* RSA-based JWT signing
* Spring Security integration
* Authentication-related persistence
* Request/response DTOs
* Validation and exception handling
* Security configuration
* Service-layer separation
* Automated tests

The service is organized into dedicated packages for controllers, DTOs, entities, repositories, services, security, configuration, and exceptions.

---

## Account ownership and isolation

Account Service endpoints derive the effective customer scope from the validated JWT `customerId` claim. Account-list requests are checked against that identity, while single-account and balance reads use customer-scoped database lookups (`accountId` plus `customerId`). An account that does not belong to the authenticated customer is treated as not found to avoid disclosing another customer's account existence. Do not use a customer ID supplied by the client as proof of ownership.

## Account Service

`account-service`

Spring Boot service responsible for financial account management.

Current implementation includes:

* Financial account creation
* Account persistence
* System-generated UUID identifiers
* Account-related DTOs
* Account domain entities
* Repository layer
* Service layer
* REST controller
* PostgreSQL persistence
* Docker-based development

The Account Service establishes the foundation for future financial-account functionality such as balances, account types, and account lifecycle management.

---

## Customer Service

`customer-service`

Spring Boot service responsible for customer information and customer-related business rules.

Current implementation includes:

* Customer registration
* Customer retrieval
* Customer information validation
* UUID-based customer identification
* Optional business customer numbers
* Customer status
* KYC status
* PostgreSQL persistence
* Jakarta Bean Validation
* JPA/Hibernate
* Unit testing with JUnit and Mockito
* Docker-based development

The service maintains ownership of customer information and does not own authentication or payment processing.

---

# 🧪 Testing

Testing is implemented at the individual service level.

Current services contain automated tests covering areas such as:

* Service-layer behavior
* Request validation
* Business rules
* Customer registration
* Error conditions

Tests can be executed using the Maven wrapper within each service:

```bash
cd customer-service
./mvnw test
```

The test strategy will expand as the platform evolves to include broader integration and end-to-end testing.

---

# 🗄 Technology Stack

## Backend

* Java 21
* Spring Boot
* Spring Web
* Spring Data JPA
* Hibernate
* Jakarta Bean Validation
* Spring Security
* Maven

## Database

* PostgreSQL
* Flyway

## Testing

* JUnit
* Mockito
* Spring testing support

## Infrastructure

* Docker
* Docker Compose

## API

* REST
* JSON
* JWT

---

# 🔐 Security

Security is a core architectural concern of the platform.

Current security work includes:

* JWT-based authentication
* RSA-based token signing
* Spring Security
* Authentication and authorization boundaries
* Request validation
* Separation of authentication responsibilities from business services

Security will continue to evolve as additional services are introduced.

Planned security improvements include:

* Service-to-service authorization
* More granular authorization policies
* Improved secret management
* Security-focused integration testing
* Additional production-hardening measures

---

# 🚧 Planned Services

The following capabilities are planned or still under development. A service module may exist before its full business functionality is complete.

## Transaction Service

`transaction-service` is present as a Spring Boot module and is included in the root Maven build and Docker Compose configuration. It is intended to own transaction-related functionality separately from payment-provider integration. The exact implemented API scope should be verified against the service source and tests.

Further development may include:

* Transaction creation
* Transaction retrieval
* Transaction lifecycle management
* Transaction validation
* Transaction history
* Transaction categorization
* Transaction-related business rules

The transaction domain will remain separate from payment-provider integration.

---

## Payment Service

`payment-service` is now implemented as a dedicated Spring Boot module to isolate payment-provider integration from transaction management.

Initial Stripe Checkout functionality includes:
* Authenticated checkout initiation at `POST /api/payments/checkout`
* Customer identity taken from the JWT `customerId` claim
* Payment record persisted before contacting Stripe
* Stripe-hosted Checkout Session creation and hosted checkout URL response
* Stripe session ID and Checkout URL stored with the payment
* Stripe test-mode secret supplied through `STRIPE_SECRET_KEY`

Example request (requires a valid bearer token):

```http
POST http://localhost:8088/api/payments/checkout
Authorization: Bearer <access-token>
Idempotency-Key: 8d0d8e5a-55ad-4b38-9e2f-3f30a5f5b6d1
Content-Type: application/json

{
  "amount": 25.00,
  "currency": "USD",
  "description": "Demo purchase"
}
```

The API responds with HTTP 201 and a payment ID, pending status, and Stripe Checkout URL. Redirect the browser to that URL. The amount is accepted from the request for this demonstration; a production purchase flow must derive the payable amount from trusted server-side order/pricing data, not the client. This initial integration uses currencies with two minor-unit decimal places (USD, PHP, EUR, GBP, SGD, AUD, CAD). The return URLs are `/payment/success` and `/payment/cancel` on the configured frontend base URL.

This initial slice only initiates Checkout. A Stripe webhook, signature verification, reconciliation, and authoritative transition to succeeded/cancelled are follow-up work; a browser redirect is not proof of payment.

Planned responsibilities include:

* Payment initiation
* Payment status management
* Payment-provider integration
* Payment lifecycle handling
* Provider-specific adapters
* Payment failure handling
* Idempotent payment operations

Potential payment-provider integrations include Stripe and PayPal.

---

# 🤖 AI-Assisted Financial Services

FinTech Services integrates with the separately maintained [AI Platform](https://github.com/ryryanb/ai-platform) to provide a conversational financial assistant.

> **Architectural principle:** AI assists with financial analysis and interaction; authoritative backend services remain the source of truth for financial state.

### Financial Assistant

The active FinTech Services frontend provides the customer-facing chat experience. It communicates with the AI Platform's authenticated Spring Boot API for conversation management and AI responses.

Implemented capabilities include:

* Authenticated conversation creation, listing, and history
* Customer-scoped conversation access
* Synchronous and progressively streamed AI responses
* Markdown-formatted assistant messages in the FinTech Services frontend
* Automatic scrolling and distinct user/assistant message presentation
* Persistent conversation and message storage in the AI Platform PostgreSQL database
* Local LLM inference through Ollama (currently configured for `qwen3:4b`)

### Financial transaction context

For financial questions, the AI Platform retrieves bounded transaction context from the Transaction Service through its authenticated `GET /transactions/ai-context` endpoint. It forwards the verified customer's bearer token, and the Transaction Service limits the returned data to accounts belonging to that customer. The AI Platform uses this structured context when constructing the prompt sent to Ollama.

This is API-based retrieval and LLM context augmentation. It is **not conventional vector-based RAG**: the current implementation does not use embeddings or a vector database for semantic document retrieval.

### Service boundaries and data ownership

* FinTech Services owns authentication, customer/account/transaction/payment domains, and the active application frontend.
* The AI Platform owns AI conversations, messages, prompt construction, and model integration.
* The Transaction Service remains authoritative for transaction data; the AI Platform does not connect directly to the financial services databases.
* The AI Platform validates FinTech-issued JWTs using the matching RSA public key. Customer identity is derived from the token, not from a customer ID supplied in a chat request.
* Ollama performs model inference; AI-generated responses should be treated as assistance and verified before making important financial decisions.

The AI Platform README contains its standalone setup instructions, API details, and technology overview: [AI Platform README](https://github.com/ryryanb/ai-platform#readme).

Vector-based RAG, anomaly detection, and agent workflows remain possible future enhancements; they are not claimed as implemented features.

---

# 🗺 Development Roadmap

## Phase 1 — Core Services

**Current**

* [x] Authentication Service
* [x] Customer Service
* [x] Account Service
* [x] PostgreSQL persistence
* [x] REST APIs
* [x] JWT authentication
* [x] Service-level testing
* [x] Docker-based development

## Phase 2 — Financial Operations

**Planned**

* [x] Transaction Service module
* [ ] Transaction lifecycle
* [ ] Transaction history
* [ ] Transaction categorization
* [x] Payment Service foundation
* [x] Stripe Checkout initiation
* [x] Payment idempotency
* [ ] Failure handling

## Phase 3 — Platform Hardening

**Planned**

* [ ] Integration testing
* [ ] End-to-end testing
* [ ] Service-to-service authorization
* [ ] Centralized configuration
* [ ] Structured logging
* [ ] Observability
* [ ] CI/CD
* [ ] Improved security hardening
* [ ] Production-oriented deployment

## Phase 4 — AI-Assisted Financial Services

**In progress**

* [x] AI Platform service integration
* [x] Authenticated customer conversations
* [x] Streaming AI responses
* [x] Transaction context retrieval through the Transaction Service
* [x] Ollama-based inference
* [ ] Expanded financial analysis and evaluation
* [ ] Vector-based RAG
* [ ] Anomaly detection
* [ ] Selected agent workflows

* [ ] AI financial assistant
* [ ] Financial data analysis
* [ ] Spending analysis
* [ ] Financial summaries
* [ ] Anomaly detection
* [ ] RAG
* [ ] Selected agent workflows

## Phase 5 — Distributed Platform Evolution

**Planned**

* [ ] API Gateway
* [ ] Event-driven communication where justified
* [ ] Asynchronous processing
* [ ] Improved resilience
* [ ] Expanded observability
* [ ] Production-oriented infrastructure

---

# 📁 Repository Structure

```text
fintech-services/
│
├── account-service/
│   ├── src/
│   ├── Dockerfile
│   ├── compose.yaml
│   └── pom.xml
│
├── auth-service/
│   ├── src/
│   ├── Dockerfile
│   ├── compose.yml
│   └── pom.xml
│
├── customer-service/
│   ├── src/
│   ├── README.md
│   ├── Dockerfile
│   ├── compose.yaml
│   └── pom.xml
│
├── transaction-service/
│   ├── src/
│   ├── Dockerfile
│   └── pom.xml
│
├── docs/
│   └── images/
│
├── docker-compose.yml
├── .gitignore
└── README.md
```

Each service is developed as an independently deployable Spring Boot application with its own source code, configuration, build configuration, and persistence responsibilities.

---

# 🔄 Architecture Evolution

FinTech Services is intentionally being developed through incremental architectural evolution.

The previous FinTech Core implementation contained legacy services and combined multiple responsibilities, including authentication and transaction/payment functionality.

The current repository represents a cleaner architecture centered on Spring Boot services with explicit domain boundaries.

The legacy FastAPI authentication service and previous transaction service are no longer part of the current repository structure.

Their historical implementation remains available in the project's Git history, preserving the evolution of the architecture without making legacy services part of the current system.

The next architectural step is to introduce dedicated transaction and payment services rather than recreating the previous combined transaction/payment boundary.

---

# 🧭 Engineering Principles

The project follows several architectural principles:

### 1. Clear Service Ownership

Each service should have a well-defined domain responsibility.

### 2. Authoritative Financial State

Financial state must be maintained by deterministic backend services rather than AI systems.

### 3. Incremental Complexity

Infrastructure and distributed-system patterns should be introduced when they solve a real architectural problem.

### 4. Testable Business Logic

Business rules should be isolated from infrastructure concerns and covered by automated tests.

### 5. Secure by Design

Authentication, authorization, secret management, and service boundaries are treated as architectural concerns rather than features added at the end.

### 6. Evolution Over Perfection

The platform is developed incrementally, with architectural decisions evolving as the domain and requirements become clearer.

---

# 🎓 Purpose

* Java backend engineering
* Spring Boot
* REST API design
* Microservice architecture
* PostgreSQL
* Security and authentication
* Domain modeling
* Automated testing
* Docker
* Distributed-system concepts
* Architecture evolution
* AI-assisted application design

The goal is not to simulate a complete banking system. The goal is to demonstrate how a backend engineer designs, implements, tests, secures, and evolves a multi-service application around realistic business requirements.

## 📄 License

This project is licensed under the MIT License.

See the `LICENSE` file for details.


## Connecting external financial accounts (ACC-008)

The Account Service supports external-account linking through **Plaid Sandbox**. This is a real Plaid Link/API integration using simulated institutions and test financial data; it does not connect Philippine bank accounts or real customer bank credentials.

### Configure Plaid Sandbox

1. Create a developer account at [Plaid Dashboard](https://dashboard.plaid.com/) and copy the Sandbox client ID and secret.
2. Add these values to the untracked root `.env` file:

```dotenv
PLAID_ENV=sandbox
PLAID_BASE_URL=https://sandbox.plaid.com
PLAID_CLIENT_ID=your-sandbox-client-id
PLAID_SECRET=your-sandbox-secret
PLAID_TOKEN_ENCRYPTION_KEY=your-base64-encoded-32-byte-key
```

Generate the AES-256-GCM encryption key locally:

```bash
openssl rand -base64 32
```

Keep both Plaid credentials and the encryption key out of source control. The Account Service encrypts Plaid access tokens before persisting them. Do not rotate the encryption key without first migrating/re-encrypting stored tokens.

Rebuild the Account Service and start the frontend. Open **Financial accounts** while signed in and choose **Connect with Plaid**. Plaid Link opens with Sandbox institutions. Complete the test institution flow, then the frontend sends the one-time public token to the backend for exchange. The backend stores the encrypted access token and imports the linked account metadata and balances.

### Sandbox test credentials

Plaid Sandbox commonly supports the following test login:

| Field | Value |
| --- | --- |
| Username | `user_good` |
| Password | `pass_good` |
| MFA code, if prompted | `1234` |

Use the institution and account options shown by Plaid Link. Sandbox data is simulated and may be reset or changed by Plaid.

### Account connection API

All endpoints require the Fintech bearer token:

| Method | Endpoint | Purpose |
| --- | --- | --- |
| POST | `/accounts/connections/plaid/link-token` | Create a short-lived Plaid Link token for the authenticated customer |
| POST | `/accounts/connections/plaid` | Exchange the Plaid public token and import linked accounts |
| GET | `/accounts/connections` | List the authenticated customer's Plaid connections |
| DELETE | `/accounts/connections/{connectionId}` | Remove the Plaid Item and mark its imported accounts inactive |

Customer identity is always derived from the validated JWT. The client cannot choose the customer ID for a connection. The Plaid access token is never returned to the browser or included in API responses.

**Scope note:** ACC-008 implements the Plaid Link connection lifecycle and initial linked-account import. Fetching/synchronizing transaction records from Plaid into the Transaction Service is a separate transaction-import capability and is not claimed as complete by this story. Plaid Sandbox uses US test institutions; it is not a Philippine-bank integration.

### ACC-009 — Protect external account credentials

Plaid credentials are handled only by the Account Service. The one-time public token is accepted only by the exchange endpoint and is explicitly redacted from the request object's diagnostic string representation. Plaid access tokens are encrypted before persistence using AES-256-GCM with a fresh 96-bit nonce per encryption and authenticated 128-bit tags. The nonce and ciphertext are stored together; authentication failures are rejected rather than returning corrupted plaintext. Access tokens are decrypted only inside the Account Service immediately before the corresponding Plaid API operation. Connection/list and exchange responses expose connection metadata and linked account metadata only; they never include access tokens or the Plaid API secret.

Configure `PLAID_CLIENT_ID`, `PLAID_SECRET`, and `PLAID_TOKEN_ENCRYPTION_KEY` together, or leave all three unset to keep Plaid disabled locally. Partial configuration fails application startup. Generate a 256-bit key with:

```bash
openssl rand -base64 32
```

Keep the key and provider credentials in an untracked local `.env` file for development and a deployment secret manager for hosted environments. Never commit them, print them, or include them in exception messages. Use TLS for all service and provider traffic. Restrict database access and backups because ciphertext remains sensitive data.

**Key lifecycle:** losing the encryption key makes existing Plaid access tokens unrecoverable. Do not replace the key directly on a running environment. A production key rotation must decrypt each existing token with the old key and re-encrypt it with the new key in a controlled migration, with rollback and backup procedures. This story does not introduce a key-rotation endpoint or claim automatic rotation.


### SPEND-006 — Automatically categorize transactions

The Transaction Service assigns a built-in spending category when a transaction is recorded without an explicit category. Categorization is deterministic and runs locally from the merchant and description; it does not send transaction details to an external AI service.

For imported Plaid transactions, the service first maps Plaid's `personal_finance_category.primary` value to the application's built-in categories, then falls back to merchant/description rules when Plaid has no supported category. Unknown or ambiguous transactions are assigned **Other** rather than guessed. Rule matching uses normalized whole phrases to reduce accidental matches.

A category explicitly selected by the customer is stored as a manual override. Later Plaid updates refresh transaction details but do not replace that manual category. Categories generated automatically remain eligible for re-categorization when the provider sends an updated transaction. The `category_manually_set` column is introduced by Flyway migration V8.

To verify, record a transaction with the category selector left on **Auto-categorize from merchant and description** (for example, merchant `SM Supermarket` and description `Weekly groceries`); the saved response should contain `GROCERIES`. Try a known merchant/description from another category and an unknown merchant (which should become `OTHER`). Import a Plaid transaction with `FOOD_AND_DRINK` and confirm it becomes `DINING`; then manually categorize a transaction and verify a later provider update preserves the chosen category.

Run Transaction Service tests from the repository root:

```bash
./mvnw -pl transaction-service -am test
```

The categorizer and service tests cover built-in rules, provider-category mapping, unknown provider categories, conservative fallbacks, and preservation of manual overrides.
